package dev.turboism.mapping.verification;

import dev.turboism.core.reflect.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * Pre-resolved public method guarded by one verified selector.
 *
 * <p>The call site exposes no reflection object and can be closed to release its defining-class
 * reference. Invocation failures remain sanitized and fail closed.</p>
 */
public final class VerifiedMethodCallSite implements AutoCloseable {

    private static final String INVOCATION_FAILURE_MESSAGE = "Verified host method execution failed safely.";
    private static final Object[] NO_ARGUMENTS = new Object[0];
    static final int SPECIALIZED_MAX_ARITY = 4;
    private static final int ARITY_ZERO = 0;
    private static final int ARITY_ONE = 1;
    private static final int ARITY_TWO = 2;
    private static final int ARITY_THREE = 3;
    private static final int ARITY_FOUR = 4;
    private static final MethodHandle HOST_FAILURE_WRAPPER = hostFailureWrapper();

    private final String alias;
    private final String resolutionFailureMessage;
    private final String targetMismatchMessage;
    private final String inaccessibleMessage;
    private final boolean staticMethod;
    private final boolean privateMethodVerified;
    private final boolean protectedMethodVerified;
    private final int parameterCount;
    private volatile Method method;
    private volatile MethodHandle methodHandle;
    private volatile MethodHandle intDoubleVoidHandle;
    private volatile MethodHandle doubleToDoubleHandle;

    VerifiedMethodCallSite(final StaticSelector selector, final Method method) {
        this(
                selector,
                method,
                "Verified call-site invocation could not be resolved safely.",
                "Verified call-site target type does not match.",
                "Verified call-site invocation could not be resolved safely.");
    }

    private VerifiedMethodCallSite(
            final StaticSelector selector,
            final Method method,
            final String resolutionFailureMessage,
            final String targetMismatchMessage,
            final String inaccessibleMessage) {
        this.alias = Objects.requireNonNull(selector, "selector").alias();
        this.method = Objects.requireNonNull(method, "method");
        this.staticMethod = Modifier.isStatic(method.getModifiers());
        this.privateMethodVerified = (selector.requiredAccessFlags() & StaticSelector.ACCESS_PRIVATE) != 0;
        this.protectedMethodVerified = (selector.requiredAccessFlags() & StaticSelector.ACCESS_PROTECTED) != 0;
        this.parameterCount = method.getParameterCount();
        this.resolutionFailureMessage = Objects.requireNonNull(resolutionFailureMessage, "resolutionFailureMessage");
        this.targetMismatchMessage = Objects.requireNonNull(targetMismatchMessage, "targetMismatchMessage");
        this.inaccessibleMessage = Objects.requireNonNull(inaccessibleMessage, "inaccessibleMessage");
    }

    /**
     * Binds a call site that keeps the resolver's established diagnostic messages.
     *
     * @param selector the verified method selector
     * @param method the exactly resolved host method
     * @return a call site using resolver-facing failure messages
     */
    static VerifiedMethodCallSite forResolver(final StaticSelector selector, final Method method) {
        return new VerifiedMethodCallSite(
                selector,
                method,
                "Verified host selector resolution failed safely.",
                "Verified host selector target type does not match.",
                "Verified host method is not accessible.");
    }

    /**
     * Adapts the shared host-failure wrapper to the requested return type.
     *
     * @param returnType the return type of the guarded method or constructor handle
     * @return a {@code (Throwable)returnType} handle that throws {@link InvocationTargetException}
     */
    static MethodHandle hostFailureWrapperFor(final Class<?> returnType) {
        return HOST_FAILURE_WRAPPER.asType(MethodType.methodType(returnType, Throwable.class));
    }

    /**
     * Invokes the verified zero-argument static method without allocating an argument array.
     *
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is an instance method or has been closed,
     *     if the arity does not match, or if the host method threw
     */
    public Object invokeStatic() {
        requireStatic();
        final MethodHandle handle = prepareSpecialized(null, ARITY_ZERO);
        try {
            return handle.invokeExact();
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified single-argument static method without allocating an argument array.
     *
     * @param arg0 first argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is an instance method or has been closed,
     *     if the arity or argument type does not match, or if the host method threw
     */
    public Object invokeStatic(final Object arg0) {
        requireStatic();
        final MethodHandle handle = prepareSpecialized(null, ARITY_ONE);
        try {
            return handle.invokeExact(arg0);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified two-argument static method without allocating an argument array.
     *
     * @param arg0 first argument to pass
     * @param arg1 second argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is an instance method or has been closed,
     *     if the arity or argument types do not match, or if the host method threw
     */
    public Object invokeStatic(final Object arg0, final Object arg1) {
        requireStatic();
        final MethodHandle handle = prepareSpecialized(null, ARITY_TWO);
        try {
            return handle.invokeExact(arg0, arg1);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified three-argument static method without allocating an argument array.
     *
     * @param arg0 first argument to pass
     * @param arg1 second argument to pass
     * @param arg2 third argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is an instance method or has been closed,
     *     if the arity or argument types do not match, or if the host method threw
     */
    public Object invokeStatic(final Object arg0, final Object arg1, final Object arg2) {
        requireStatic();
        final MethodHandle handle = prepareSpecialized(null, ARITY_THREE);
        try {
            return handle.invokeExact(arg0, arg1, arg2);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified four-argument static method without allocating an argument array.
     *
     * @param arg0 first argument to pass
     * @param arg1 second argument to pass
     * @param arg2 third argument to pass
     * @param arg3 fourth argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is an instance method or has been closed,
     *     if the arity or argument types do not match, or if the host method threw
     */
    public Object invokeStatic(final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        requireStatic();
        final MethodHandle handle = prepareSpecialized(null, ARITY_FOUR);
        try {
            return handle.invokeExact(arg0, arg1, arg2, arg3);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified method as a static call.
     *
     * @param arguments arguments to pass; a {@code null} array is treated as no
     *     arguments
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is an instance method or
     *     has been closed ({@code RESOLUTION}), if the invocation cannot be
     *     resolved safely, or if the host method threw ({@code INVOCATION});
     *     the host throwable is deliberately not attached
     */
    public Object invokeStatic(final Object... arguments) {
        requireStatic();
        return invokeResolved(null, arguments);
    }

    /**
     * Invokes the verified zero-argument instance method on a receiver without allocating an
     * argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is static, the target is null or of the
     *     wrong type, the site is closed, the arity does not match, or the host method threw
     */
    public Object invoke(final Object target) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareSpecialized(target, ARITY_ZERO);
        try {
            return handle.invokeExact(target);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified single-argument instance method on a receiver without allocating an
     * argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param arg0 first argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is static, the target is null or of the
     *     wrong type, the site is closed, the arity or argument type does not match, or the host
     *     method threw
     */
    public Object invoke(final Object target, final Object arg0) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareSpecialized(target, ARITY_ONE);
        try {
            return handle.invokeExact(target, arg0);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified two-argument instance method on a receiver without allocating an
     * argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param arg0 first argument to pass
     * @param arg1 second argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is static, the target is null or of the
     *     wrong type, the site is closed, the arity or argument types do not match, or the host
     *     method threw
     */
    public Object invoke(final Object target, final Object arg0, final Object arg1) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareSpecialized(target, ARITY_TWO);
        try {
            return handle.invokeExact(target, arg0, arg1);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified three-argument instance method on a receiver without allocating an
     * argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param arg0 first argument to pass
     * @param arg1 second argument to pass
     * @param arg2 third argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is static, the target is null or of the
     *     wrong type, the site is closed, the arity or argument types do not match, or the host
     *     method threw
     */
    public Object invoke(final Object target, final Object arg0, final Object arg1, final Object arg2) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareSpecialized(target, ARITY_THREE);
        try {
            return handle.invokeExact(target, arg0, arg1, arg2);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified four-argument instance method on a receiver without allocating an
     * argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param arg0 first argument to pass
     * @param arg1 second argument to pass
     * @param arg2 third argument to pass
     * @param arg3 fourth argument to pass
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is static, the target is null or of the
     *     wrong type, the site is closed, the arity or argument types do not match, or the host
     *     method threw
     */
    public Object invoke(
            final Object target, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareSpecialized(target, ARITY_FOUR);
        try {
            return handle.invokeExact(target, arg0, arg1, arg2, arg3);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified method on a receiver, whose type is checked against
     * the declaring class before the call.
     *
     * @param target receiver; must be non-null and an instance of the verified
     *     declaring class
     * @param arguments arguments to pass; a {@code null} array is treated as no
     *     arguments
     * @return whatever the host method returned
     * @throws VerifiedAccessException if the call site is static, the target is
     *     null or of the wrong type, the site is closed, or the host method
     *     threw; failures stay sanitized either way
     */
    public Object invoke(final Object target, final Object... arguments) {
        requireInstanceTarget(target);
        return invokeResolved(target, arguments);
    }

    /**
     * Invokes a verified {@code (int, double) -> void} instance method on a receiver without
     * boxing primitive arguments or allocating an argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param arg0 primitive {@code int} first argument
     * @param arg1 primitive {@code double} second argument
     * @throws VerifiedAccessException if the call site is static, closed, does not have signature
     *     {@code (int, double) -> void}, the target is invalid, or the host method threw
     */
    public void invokeVoid(final Object target, final int arg0, final double arg1) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareIntDoubleVoidHandle(target);
        try {
            handle.invokeExact(target, arg0, arg1);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes a verified {@code (double) -> double} instance method on a receiver without boxing
     * the primitive argument or return value or allocating an argument array.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param arg0 primitive {@code double} argument
     * @return primitive {@code double} return value from the host method
     * @throws VerifiedAccessException if the call site is static, closed, does not have signature
     *     {@code (double) -> double}, the target is invalid, or the host method threw
     */
    public double invokeDouble(final Object target, final double arg0) {
        requireInstanceTarget(target);
        final MethodHandle handle = prepareDoubleToDoubleHandle(target);
        try {
            return (double) handle.invokeExact(target, arg0);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    private void requireStatic() {
        if (!staticMethod) {
            throw resolutionFailure("Verified call site is not static.");
        }
    }

    private void requireInstanceTarget(final Object target) {
        if (staticMethod) {
            throw resolutionFailure("Verified call site is not an instance method.");
        }
        if (target == null) {
            throw resolutionFailure("Verified call-site target is unavailable.");
        }
    }

    private MethodHandle prepareSpecialized(final Object target, final int expectedArity) {
        final Method resolved = method;
        if (resolved == null) {
            throw resolutionFailure("Verified call site is closed.");
        }
        if (target != null && !resolved.getDeclaringClass().isInstance(target)) {
            throw resolutionFailure(targetMismatchMessage);
        }
        if (parameterCount != expectedArity) {
            throw resolutionFailure(resolutionFailureMessage);
        }
        return invocationHandle(resolved, target);
    }

    private VerifiedAccessException handleInvocationTargetException(final InvocationTargetException exception) {
        final Throwable failure = exception.getCause();
        dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
        return VerifiedAccessException.invocationFailure(alias, INVOCATION_FAILURE_MESSAGE, failure);
    }

    /**
     * @return whether {@code target} could be passed to {@link #invoke(Object, Object...)}
     *     without a receiver-type resolution failure — the site is open, non-static, and
     *     {@code target} is a non-null instance of the verified declaring class
     * @param target the target
     */
    public boolean acceptsReceiver(final Object target) {
        final Method resolved = method;
        return resolved != null
                && !staticMethod
                && target != null
                && resolved.getDeclaringClass().isInstance(target);
    }

    /**
     * @return whether {@link #close()} has released the underlying reflection
     *     object; a closed site rejects every further invocation rather than
     *     re-resolving
     */
    public boolean isClosed() {
        return method == null;
    }

    @Override
    public synchronized void close() {
        method = null;
        methodHandle = null;
        intDoubleVoidHandle = null;
        doubleToDoubleHandle = null;
    }

    private Object invokeResolved(final Object target, final Object[] arguments) {
        final Method resolved = method;
        if (resolved == null) {
            throw resolutionFailure("Verified call site is closed.");
        }
        if (target != null && !resolved.getDeclaringClass().isInstance(target)) {
            throw resolutionFailure(targetMismatchMessage);
        }
        final Object[] invocationArguments = arguments == null ? NO_ARGUMENTS : arguments;
        if (invocationArguments.length != parameterCount) {
            throw resolutionFailure(resolutionFailureMessage);
        }
        final MethodHandle handle = invocationHandle(resolved, target);
        try {
            return invokeHandle(handle, target, invocationArguments);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            // The method-handle guard above wraps every host throwable, so a direct failure here
            // comes from receiver/argument conversion or handle setup, never from the host body.
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    private MethodHandle invocationHandle(final Method resolved, final Object target) {
        MethodHandle handle = methodHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (method == null) {
                throw resolutionFailure("Verified call site is closed.");
            }
            handle = methodHandle;
            if (handle == null) {
                handle = createInvocationHandle(resolved, target);
                methodHandle = handle;
            }
            return handle;
        }
    }

    private Object invokeHandle(final MethodHandle handle, final Object target, final Object[] args) throws Throwable {
        if (staticMethod) {
            return switch (parameterCount) {
                case ARITY_ZERO -> handle.invokeExact();
                case ARITY_ONE -> handle.invokeExact(args[0]);
                case ARITY_TWO -> handle.invokeExact(args[0], args[1]);
                case ARITY_THREE -> handle.invokeExact(args[0], args[1], args[2]);
                case ARITY_FOUR -> handle.invokeExact(args[0], args[1], args[2], args[3]);
                default -> handle.invokeExact(args);
            };
        }
        return switch (parameterCount) {
            case ARITY_ZERO -> handle.invokeExact(target);
            case ARITY_ONE -> handle.invokeExact(target, args[0]);
            case ARITY_TWO -> handle.invokeExact(target, args[0], args[1]);
            case ARITY_THREE -> handle.invokeExact(target, args[0], args[1], args[2]);
            case ARITY_FOUR -> handle.invokeExact(target, args[0], args[1], args[2], args[3]);
            default -> handle.invokeExact(target, args);
        };
    }

    private MethodHandle prepareIntDoubleVoidHandle(final Object target) {
        final Method resolved = method;
        if (resolved == null) {
            throw resolutionFailure("Verified call site is closed.");
        }
        if (!resolved.getDeclaringClass().isInstance(target)) {
            throw resolutionFailure(targetMismatchMessage);
        }
        MethodHandle handle = intDoubleVoidHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (method == null) {
                throw resolutionFailure("Verified call site is closed.");
            }
            handle = intDoubleVoidHandle;
            if (handle == null) {
                final Class<?>[] params = resolved.getParameterTypes();
                if (params.length != ARITY_TWO
                        || params[0] != int.class
                        || params[1] != double.class
                        || resolved.getReturnType() != void.class) {
                    throw resolutionFailure(resolutionFailureMessage);
                }
                final MethodHandle guarded = createGuardedUnreflectedHandle(resolved, target);
                handle = guarded.asType(MethodType.methodType(void.class, Object.class, int.class, double.class));
                intDoubleVoidHandle = handle;
            }
            return handle;
        }
    }

    private MethodHandle prepareDoubleToDoubleHandle(final Object target) {
        final Method resolved = method;
        if (resolved == null) {
            throw resolutionFailure("Verified call site is closed.");
        }
        if (!resolved.getDeclaringClass().isInstance(target)) {
            throw resolutionFailure(targetMismatchMessage);
        }
        MethodHandle handle = doubleToDoubleHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (method == null) {
                throw resolutionFailure("Verified call site is closed.");
            }
            handle = doubleToDoubleHandle;
            if (handle == null) {
                final Class<?>[] params = resolved.getParameterTypes();
                if (params.length != ARITY_ONE
                        || params[0] != double.class
                        || resolved.getReturnType() != double.class) {
                    throw resolutionFailure(resolutionFailureMessage);
                }
                final MethodHandle guarded = createGuardedUnreflectedHandle(resolved, target);
                handle = guarded.asType(MethodType.methodType(double.class, Object.class, double.class));
                doubleToDoubleHandle = handle;
            }
            return handle;
        }
    }

    private MethodHandle createInvocationHandle(final Method resolved, final Object target) {
        final MethodHandle guarded = createGuardedUnreflectedHandle(resolved, target);
        try {
            if (parameterCount <= SPECIALIZED_MAX_ARITY) {
                final int totalArgs = staticMethod ? parameterCount : parameterCount + 1;
                return guarded.asType(MethodType.genericMethodType(totalArgs));
            }
            final MethodHandle spreader = guarded.asSpreader(Object[].class, parameterCount);
            return spreader.asType(
                    staticMethod
                            ? MethodType.methodType(Object.class, Object[].class)
                            : MethodType.methodType(Object.class, Object.class, Object[].class));
        } catch (LinkageError | RuntimeException failure) {
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    private MethodHandle createGuardedUnreflectedHandle(final Method resolved, final Object target) {
        Method targetMethod = resolved;
        if (!resolved.canAccess(target)) {
            // Public methods on non-public owners and private/protected methods explicitly pinned with
            // StaticSelector.ACCESS_PRIVATE / ACCESS_PROTECTED in the verified record may be opened.
            // Other non-public methods keep failing closed even if reflection would allow setAccessible().
            final boolean publicMethodOnNonPublicOwner = Modifier.isPublic(resolved.getModifiers())
                    && !Modifier.isPublic(resolved.getDeclaringClass().getModifiers());
            final boolean verifiedPrivateMethod = privateMethodVerified && Modifier.isPrivate(resolved.getModifiers());
            final boolean verifiedProtectedMethod =
                    protectedMethodVerified && Modifier.isProtected(resolved.getModifiers());
            if (!publicMethodOnNonPublicOwner && !verifiedPrivateMethod && !verifiedProtectedMethod) {
                throw resolutionFailure(inaccessibleMessage);
            }
            // Open a fresh Method copy so cached Method instances in VerifiedMemberResolver never
            // have their accessibility state mutated across aliases with different access policies.
            targetMethod = freshDeclaredMethodCopy(resolved);
            if (targetMethod == null || !targetMethod.trySetAccessible()) {
                throw resolutionFailure(inaccessibleMessage);
            }
        }
        try {
            // The access check above has already succeeded, so lookup is allowed to unreflect the
            // member, including a public method whose declaring class is not public.
            final MethodHandle unreflected = MethodHandles.lookup().unreflect(targetMethod);
            // Wrap host-body failures in InvocationTargetException before argument conversion.
            // Receiver and argument conversions stay outside the catch boundary, so conversion
            // failures remain distinguishable from host throwables.
            return MethodHandles.catchException(
                    unreflected,
                    Throwable.class,
                    HOST_FAILURE_WRAPPER.asType(
                            MethodType.methodType(unreflected.type().returnType(), Throwable.class)));
        } catch (IllegalAccessException | LinkageError | RuntimeException failure) {
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    private static MethodHandle hostFailureWrapper() {
        try {
            return MethodHandles.lookup()
                    .findStatic(
                            VerifiedMethodCallSite.class,
                            "wrapHostFailure",
                            MethodType.methodType(Object.class, Throwable.class));
        } catch (NoSuchMethodException | IllegalAccessException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static Object wrapHostFailure(final Throwable failure) throws InvocationTargetException {
        throw new InvocationTargetException(failure);
    }

    static Method freshDeclaredMethodCopy(final Method resolved) {
        for (final Method candidate : HostHandleBinder.declaredMethods(resolved.getDeclaringClass())) {
            if (candidate.equals(resolved) && candidate.getReturnType().equals(resolved.getReturnType())) {
                return candidate;
            }
        }
        return null;
    }

    private VerifiedAccessException resolutionFailure(final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }
}
