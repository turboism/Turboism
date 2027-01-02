package dev.turboism.adapter.cubism.editor.ow;

import java.lang.reflect.InvocationTargetException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Shared internal collaborator over {@link NativeOwWindowController} for event-driven
 * {@code OWViewer} session resolution, {@code OWData_Project} / v2 {@code owProject} unwrapping,
 * host-thread dispatch, and fail-closed lifecycle checks.
 *
 * <p>Reused by {@link NativeExpressionPoseBridge}, {@link NativeMotionSyncServiceBridge}, and the
 * four Original Workflow asset bridges ({@link NativeOwHitAreaBridge}, {@link NativeOwMotionBridge},
 * {@link NativeOwUserDataBridge}, and {@link NativeOwModelSettingsBridge}). Zero polling, zero
 * timers, and zero hardcoded obfuscated Cubism symbols.</p>
 *
 * <p>Reviewed Cubism {@code 5.2.00} through {@code 5.3.05} report the outcome of every
 * {@code OWAppProject} asset import and create method through a returned status enum instead of a
 * thrown business exception, so those call sites go through
 * {@link #invokeRequiredStatus(Object, String, Class[], Object[], String)} and fail closed with
 * {@link HostStatusFailure}.</p>
 */
public final class OwViewerSessionKernel {

    /**
     * Success constant name of the reviewed {@code OWAppProject} asset status enums. All ten
     * reviewed v2 host versions declare it as the first enum constant, and the failure constants
     * differ per operation and per version, so only the success name is a stable contract.
     */
    private static final String HOST_STATUS_SUCCEED = "SUCCEED";

    private static final Object[] NO_ARGS = new Object[0];

    private static final AtomicReference<String> ACTIVE_HOST_VERSION = new AtomicReference<>();
    private static final AtomicReference<ClassLoader> HOST_CLASS_LOADER = new AtomicReference<>();

    private OwViewerSessionKernel() {}

    /**
     * Registers the admitted Cubism Editor version and host class loader shared by OWViewer bridges.
     *
     * @param cubismVersion admitted reviewed Cubism Editor version string, or {@code null} to leave unchanged
     * @param hostClassLoader host Cubism class loader, or {@code null} to leave unchanged
     */
    public static void configureHost(final String cubismVersion, final ClassLoader hostClassLoader) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            ACTIVE_HOST_VERSION.set(cubismVersion);
        }
        if (hostClassLoader != null) {
            HOST_CLASS_LOADER.set(hostClassLoader);
        }
    }

    /**
     * Returns the configured Cubism Editor host version string, or {@code null} when unset.
     *
     * @return configured host version, or {@code null}
     */
    public static String activeHostVersion() {
        return ACTIVE_HOST_VERSION.get();
    }

    /**
     * Returns the configured Cubism Editor host class loader, or {@code null} when unset.
     *
     * @return configured host class loader, or {@code null}
     */
    public static ClassLoader hostClassLoader() {
        return HOST_CLASS_LOADER.get();
    }

    /** Clears the configured Cubism Editor host version and class loader (test helper). */
    public static void clearHostForTest() {
        ACTIVE_HOST_VERSION.set(null);
        HOST_CLASS_LOADER.set(null);
    }

    /**
     * Dispatches an OWViewer operation onto the Cubism host thread.
     *
     * @param operation diagnostic operation name
     * @param action host-thread action
     * @param <T> result type
     * @return action result
     */
    static <T> T onHostThread(final String operation, final Supplier<T> action) {
        return NativeOwWindowController.onHostThread(operation, action);
    }

    /** Notifies registered event-driven lifecycle waiters after OWViewer state changes. */
    static void notifyLifecycleWaiters() {
        NativeOwWindowController.notifyLifecycleWaiters();
    }

    /**
     * Resolves the active OWViewer session or returns {@code null} when closed.
     *
     * @param sessionSupplier live session supplier
     * @return live OW session or {@code null}
     */
    static NativeOwWindowController.LiveOwSession findLiveSession(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier) {
        Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        return sessionSupplier.get();
    }

    /**
     * Resolves an active OWViewer session with a loaded {@code OWData_Project}, failing closed
     * with {@link IllegalStateException} when {@code OWViewer} is closed or no project is loaded.
     *
     * @param sessionSupplier live session supplier
     * @param serviceName diagnostic service name
     * @return live OW session guaranteed to have a non-null {@code project()}
     */
    static NativeOwWindowController.LiveOwSession requireLoadedProjectSession(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier, final String serviceName) {
        return requireLoadedProjectSession(
                sessionSupplier,
                "OWViewer is not open (" + serviceName + "). Open OWViewer and load a .model3.json project first.",
                "No OWViewer project is loaded (" + serviceName + "). Open a .model3.json project first.");
    }

    /**
     * Resolves an active OWViewer session with a loaded {@code OWData_Project}, failing closed
     * with caller-specified diagnostic messages when {@code OWViewer} is closed or no project is loaded.
     *
     * @param sessionSupplier live session supplier
     * @param viewerClosedMessage error message when OWViewer is closed
     * @param noProjectMessage error message when no project is loaded
     * @return live OW session guaranteed to have a non-null {@code project()}
     */
    static NativeOwWindowController.LiveOwSession requireLoadedProjectSession(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final String viewerClosedMessage,
            final String noProjectMessage) {
        final NativeOwWindowController.LiveOwSession session = findLiveSession(sessionSupplier);
        if (session == null || !session.isOpenWindow()) {
            throw new IllegalStateException(viewerClosedMessage);
        }
        if (session.project() == null) {
            throw new IllegalStateException(noProjectMessage);
        }
        return session;
    }

    /**
     * Resolves the v2 application project ({@code getOwProject()}) from an {@code OWData_Project}
     * instance, returning {@code null} on v1 or when the getter is unavailable.
     *
     * @param project live {@code OWData_Project} instance
     * @param appProjectGetter externalized getter name from host profile (nullable on v1)
     * @return v2 application project instance, or {@code null}
     */
    static Object resolveAppProject(final Object project, final String appProjectGetter) {
        if (project == null || appProjectGetter == null || appProjectGetter.isBlank()) {
            return null;
        }
        return invokeZeroArgOrNull(project, appProjectGetter);
    }

    /**
     * Resolves the loaded OW model from {@code OWData_Project}, failing closed with
     * {@link IllegalStateException} when no model is loaded.
     *
     * @param project live {@code OWData_Project} instance
     * @param modelGetter externalized model getter name
     * @param serviceName diagnostic service name
     * @return live OW model instance
     */
    static Object requireLoadedModel(final Object project, final String modelGetter, final String serviceName) {
        final Object model = invokeZeroArgOrNull(project, modelGetter);
        if (model == null) {
            throw new IllegalStateException("No OWViewer model is loaded (" + serviceName + ").");
        }
        return model;
    }

    /**
     * Marks an {@code OWData_Project} dirty when the externalized setter is present.
     *
     * @param project live {@code OWData_Project} instance
     * @param dirtySetter externalized dirty setter name
     */
    static void markProjectDirty(final Object project, final String dirtySetter) {
        if (project == null || dirtySetter == null || dirtySetter.isBlank()) {
            return;
        }
        invokeOptional(project, dirtySetter, new Class<?>[] {boolean.class}, new Object[] {Boolean.TRUE});
    }

    /**
     * Invokes a reviewed v2 {@code OWAppProject} asset method that reports its outcome through a
     * returned status enum instead of throwing, and fails closed unless the status is
     * {@code SUCCEED}.
     *
     * @param target host receiver
     * @param methodName externalized host method name
     * @param paramTypes exact host parameter types
     * @param args host arguments
     * @param operation diagnostic operation description including the asset identifier
     * @return the host status value on success
     */
    static Object invokeRequiredStatus(
            final Object target,
            final String methodName,
            final Class<?>[] paramTypes,
            final Object[] args,
            final String operation) {
        return requireSucceededStatus(invokeRequired(target, methodName, paramTypes, args), operation);
    }

    /**
     * Fails closed with {@link HostStatusFailure} unless a host asset status value is
     * {@code SUCCEED}.
     *
     * <p>A host enum value is matched by {@link Enum#name()} so the check works across host class
     * loaders without reflecting over the obfuscated status enum.</p>
     *
     * @param status value returned by the host asset method
     * @param operation diagnostic operation description including the asset identifier
     * @return the same status value when the host reports success
     */
    static Object requireSucceededStatus(final Object status, final String operation) {
        Objects.requireNonNull(operation, "operation");
        if (!(status instanceof Enum<?> hostStatus)) {
            throw new HostStatusFailure(
                    operation,
                    "",
                    status == null
                            ? "the host returned no status value"
                            : "the host returned " + status.getClass().getName() + " instead of a status enum");
        }
        if (!HOST_STATUS_SUCCEED.equals(hostStatus.name())) {
            throw new HostStatusFailure(operation, hostStatus.name(), "the host rejected the operation");
        }
        return status;
    }

    static Object invokeZeroArgOrNull(final Object target, final String methodName) {
        return NativeOwWindowController.invokeZeroArgOrNull(target, methodName);
    }

    static Object invokeRequired(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object[] args) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.exactMember(
                        target.getClass(), methodName, paramTypes)
                .orElseThrow(() -> unavailableMember(target.getClass(), methodName, ""));
        try {
            return member.invoke(target, args == null ? NO_ARGS : args);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        }
    }

    static Object invokeOptional(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object[] args) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        final Optional<OwViewerMemberCache.HostMember> member =
                OwViewerMemberCache.exactMember(target.getClass(), methodName, paramTypes);
        if (member.isEmpty()) {
            return null;
        }
        try {
            return member.get().invoke(target, args == null ? NO_ARGS : args);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        }
    }

    static Object invokeSingleArgByName(final Object target, final String methodName, final Object arg) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.singleArgMember(
                        target.getClass(), methodName, arg)
                .orElseThrow(() -> unavailableMember(target.getClass(), methodName, "(1 arg)"));
        try {
            return member.invoke(target, arg);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        }
    }

    static Object invokeTwoArgByName(
            final Object target, final String methodName, final Object arg0, final Object arg1) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.twoArgMember(
                        target.getClass(), methodName, arg0, arg1)
                .orElseThrow(() -> unavailableMember(target.getClass(), methodName, "(2 args)"));
        try {
            return member.invoke(target, arg0, arg1);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        }
    }

    static Object invokeStaticSingleArg(final Class<?> owner, final String methodName, final Object arg) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(methodName, "methodName");
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.singleArgMember(owner, methodName, arg)
                .orElseThrow(() -> unavailableMember(owner, methodName, ""));
        try {
            return member.invoke(null, arg);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        }
    }

    static Object invokeStaticMatching(final Class<?> owner, final String methodName, final Object... args) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(methodName, "methodName");
        final Object[] invocationArgs = args == null ? NO_ARGS : args;
        final OwViewerMemberCache.HostMember member = OwViewerMemberCache.matchingMember(
                        owner, methodName, OwViewerMemberCache.Match.PUBLIC, invocationArgs)
                .orElseThrow(() -> unavailableMember(owner, methodName, "(" + invocationArgs.length + " args)"));
        try {
            return member.invoke(null, invocationArgs);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        }
    }

    static Object readFieldOrNull(final Object target, final String fieldName) {
        if (target == null || fieldName == null || fieldName.isBlank()) {
            return null;
        }
        final Optional<OwViewerMemberCache.HostMember> reader =
                OwViewerMemberCache.fieldReader(target.getClass(), fieldName);
        if (reader.isEmpty()) {
            return null;
        }
        try {
            return reader.get().invoke(target);
        } catch (InvocationTargetException unavailable) {
            return null;
        }
    }

    static Object newInstanceSingleArg(final Class<?> type, final Object arg) {
        Objects.requireNonNull(type, "type");
        final OwViewerMemberCache.HostMember constructor =
                OwViewerMemberCache.singleArgConstructor(type, arg).orElseThrow(() -> unavailableType(type, "(1 arg)"));
        try {
            return constructor.invoke(null, arg);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(type.getSimpleName() + ".<init>", failure);
        }
    }

    static Object newInstanceZeroArg(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        final OwViewerMemberCache.HostMember constructor =
                OwViewerMemberCache.zeroArgConstructor(type).orElseThrow(() -> unavailableType(type, "()"));
        try {
            return constructor.invoke(null);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(type.getSimpleName() + ".<init>", failure);
        }
    }

    static Object readStaticField(final Class<?> owner, final String fieldName) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(fieldName, "fieldName");
        final OwViewerMemberCache.HostMember reader = OwViewerMemberCache.fieldReader(owner, fieldName)
                .orElseThrow(() ->
                        new IllegalStateException(owner.getName() + "#" + fieldName + " static field is unavailable."));
        try {
            return reader.invoke(null);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(owner.getSimpleName() + "#" + fieldName, failure);
        }
    }

    static Class<?> loadHostClass(final ClassLoader hostLoader, final String className) {
        Objects.requireNonNull(className, "className");
        final ClassLoader loader = hostLoader != null ? hostLoader : OwViewerSessionKernel.class.getClassLoader();
        try {
            return loader.loadClass(className);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("Cubism host class is unavailable: " + className, missing);
        }
    }

    static String asString(final Object value) {
        return value == null ? "" : value.toString();
    }

    static Integer asInteger(final Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    static float asFloat(final Object value, final float fallback) {
        return value instanceof Number n ? n.floatValue() : fallback;
    }

    static boolean asBoolean(final Object value) {
        return Boolean.TRUE.equals(value);
    }

    private static IllegalStateException unavailableMember(
            final Class<?> owner, final String methodName, final String arity) {
        return new IllegalStateException(
                owner.getName() + "#" + methodName + arity + " is unavailable.",
                new NoSuchMethodException(owner.getName() + "#" + methodName));
    }

    private static IllegalStateException unavailableType(final Class<?> type, final String arity) {
        return new IllegalStateException(
                "Unable to instantiate " + type.getName(), new NoSuchMethodException(type.getName() + arity));
    }

    private static RuntimeException unwrapInvocationTarget(
            final String operation, final InvocationTargetException failure) {
        final Throwable cause = failure.getCause();
        if (cause instanceof RuntimeException runtime) {
            return runtime;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Host invocation failed: " + operation, cause);
    }

    /**
     * Fail-closed failure for a reviewed host asset operation that reported a non-success status
     * enum, or no status at all, instead of throwing.
     *
     * <p>Carries the reported host status constant so plugin and MCP callers can tell a rejected
     * import from a missing snapshot.</p>
     */
    static final class HostStatusFailure extends IllegalStateException {

        private final String operation;
        private final String hostStatus;

        /**
         * Creates a new {@code HostStatusFailure} instance.
         *
         * @param operation diagnostic operation description including the asset identifier
         * @param hostStatus reported host status constant, or empty when the host returned none
         * @param detail short description of the contract violation
         */
        HostStatusFailure(final String operation, final String hostStatus, final String detail) {
            super(describe(operation, hostStatus, detail));
            this.operation = operation;
            this.hostStatus = hostStatus == null ? "" : hostStatus;
        }

        /**
         * Returns the failed operation description.
         *
         * @return operation description
         */
        String operation() {
            return operation;
        }

        /**
         * Returns the host status constant the Cubism host reported, or an empty string when the
         * host returned no status value.
         *
         * @return host status constant, or empty string
         */
        String hostStatus() {
            return hostStatus;
        }

        private static String describe(final String operation, final String hostStatus, final String detail) {
            final StringBuilder message = new StringBuilder(operation);
            if (hostStatus != null && !hostStatus.isBlank()) {
                message.append(" was rejected by Cubism with host status ")
                        .append(hostStatus)
                        .append("; no file was imported and the OW project was left unchanged");
            } else {
                message.append(" could not confirm host success because ").append(detail);
            }
            final String version = ACTIVE_HOST_VERSION.get();
            if (version != null && !version.isBlank()) {
                message.append(" (Cubism ").append(version).append(')');
            }
            return message.append('.').toString();
        }
    }
}
