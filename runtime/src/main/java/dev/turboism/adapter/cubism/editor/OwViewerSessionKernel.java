package dev.turboism.adapter.cubism.editor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;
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
 */
public final class OwViewerSessionKernel {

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

    static String activeHostVersion() {
        return ACTIVE_HOST_VERSION.get();
    }

    static ClassLoader hostClassLoader() {
        return HOST_CLASS_LOADER.get();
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

    static Object invokeZeroArgOrNull(final Object target, final String methodName) {
        return NativeOwWindowController.invokeZeroArgOrNull(target, methodName);
    }

    static Object invokeRequired(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object[] args) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        try {
            final Method method = findMethod(target.getClass(), methodName, paramTypes);
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException(
                    target.getClass().getName() + "#" + methodName + " is unavailable.", unavailable);
        }
    }

    static Object invokeOptional(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object[] args) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        try {
            final Method method = findMethod(target.getClass(), methodName, paramTypes);
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    static Object invokeSingleArgByName(final Object target, final String methodName, final Object arg) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        try {
            final Method method = findSingleArgMethod(target.getClass(), methodName, arg);
            method.setAccessible(true);
            return method.invoke(target, arg);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException(
                    target.getClass().getName() + "#" + methodName + "(1 arg) is unavailable.", unavailable);
        }
    }

    static Object invokeTwoArgByName(
            final Object target, final String methodName, final Object arg0, final Object arg1) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(methodName, "methodName");
        try {
            final Method method = findTwoArgMethod(target.getClass(), methodName, arg0, arg1);
            method.setAccessible(true);
            return method.invoke(target, arg0, arg1);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException(
                    target.getClass().getName() + "#" + methodName + "(2 args) is unavailable.", unavailable);
        }
    }

    static Object invokeStaticSingleArg(final Class<?> owner, final String methodName, final Object arg) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(methodName, "methodName");
        try {
            final Method method = findSingleArgMethod(owner, methodName, arg);
            method.setAccessible(true);
            return method.invoke(null, arg);
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(methodName, failure);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException(owner.getName() + "#" + methodName + " is unavailable.", unavailable);
        }
    }

    static Object readFieldOrNull(final Object target, final String fieldName) {
        if (target == null || fieldName == null || fieldName.isBlank()) {
            return null;
        }
        Class<?> cursor = target.getClass();
        while (cursor != null) {
            try {
                final Field field = cursor.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException next) {
                cursor = cursor.getSuperclass();
            } catch (IllegalAccessException unavailable) {
                return null;
            }
        }
        return null;
    }

    static Object newInstanceSingleArg(final Class<?> type, final Object arg) {
        Objects.requireNonNull(type, "type");
        try {
            for (final Constructor<?> ctor : type.getDeclaredConstructors()) {
                if (ctor.getParameterCount() == 1
                        && (arg == null || isAssignable(ctor.getParameterTypes()[0], arg.getClass()))) {
                    ctor.setAccessible(true);
                    return ctor.newInstance(arg);
                }
            }
            throw new NoSuchMethodException(type.getName() + "(1 arg)");
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(type.getSimpleName() + ".<init>", failure);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Unable to instantiate " + type.getName(), unavailable);
        }
    }

    static Object newInstanceZeroArg(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        try {
            final Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (InvocationTargetException failure) {
            throw unwrapInvocationTarget(type.getSimpleName() + ".<init>", failure);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Unable to instantiate " + type.getName(), unavailable);
        }
    }

    static Class<?> loadHostClass(final ClassLoader hostLoader, final String className) {
        Objects.requireNonNull(className, "className");
        final ClassLoader loader = hostLoader != null ? hostLoader : OwViewerSessionKernel.class.getClassLoader();
        try {
            return Class.forName(className, false, loader);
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

    private static Method findMethod(final Class<?> type, final String name, final Class<?>[] paramTypes)
            throws NoSuchMethodException {
        try {
            return type.getMethod(name, paramTypes);
        } catch (NoSuchMethodException ignored) {
            Class<?> cursor = type;
            while (cursor != null) {
                try {
                    return cursor.getDeclaredMethod(name, paramTypes);
                } catch (NoSuchMethodException next) {
                    cursor = cursor.getSuperclass();
                }
            }
            throw new NoSuchMethodException(type.getName() + "#" + name);
        }
    }

    private static Method findSingleArgMethod(final Class<?> type, final String name, final Object arg)
            throws NoSuchMethodException {
        Class<?> cursor = type;
        while (cursor != null) {
            for (final Method method : cursor.getDeclaredMethods()) {
                if (method.getName().equals(name)
                        && method.getParameterCount() == 1
                        && (arg == null || isAssignable(method.getParameterTypes()[0], arg.getClass()))) {
                    return method;
                }
            }
            cursor = cursor.getSuperclass();
        }
        throw new NoSuchMethodException(type.getName() + "#" + name + "(1 arg)");
    }

    private static Method findTwoArgMethod(final Class<?> type, final String name, final Object arg0, final Object arg1)
            throws NoSuchMethodException {
        Class<?> cursor = type;
        while (cursor != null) {
            for (final Method method : cursor.getDeclaredMethods()) {
                if (method.getName().equals(name)
                        && method.getParameterCount() == 2
                        && (arg0 == null || isAssignable(method.getParameterTypes()[0], arg0.getClass()))
                        && (arg1 == null || isAssignable(method.getParameterTypes()[1], arg1.getClass()))) {
                    return method;
                }
            }
            cursor = cursor.getSuperclass();
        }
        throw new NoSuchMethodException(type.getName() + "#" + name + "(2 args)");
    }

    private static boolean isAssignable(final Class<?> paramType, final Class<?> argType) {
        if (paramType.isAssignableFrom(argType)) {
            return true;
        }
        if (paramType == boolean.class && argType == Boolean.class) {
            return true;
        }
        if (paramType == int.class && argType == Integer.class) {
            return true;
        }
        if (paramType == float.class && argType == Float.class) {
            return true;
        }
        if (paramType == long.class && argType == Long.class) {
            return true;
        }
        return paramType == double.class && argType == Double.class;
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
}
