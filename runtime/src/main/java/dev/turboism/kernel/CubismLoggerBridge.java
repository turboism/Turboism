package dev.turboism.kernel;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Objects;

/** Routes Turboism notices through Cubism's existing Log4j2 context. */
final class CubismLoggerBridge {

    private static final String LOGGER_NAME = "dev.turboism";
    private static final MethodType PLAIN_SHAPE = MethodType.methodType(void.class, Object.class, String.class);
    private static final MethodType FAILURE_SHAPE =
            MethodType.methodType(void.class, Object.class, String.class, Throwable.class);

    private final MethodHandle[] plainHandles;
    private final MethodHandle[] failureHandles;
    private final Runnable cleanup;

    CubismLoggerBridge(final Object logger) {
        this(Objects.requireNonNull(logger, "logger"), resolveUnchecked(logger.getClass()), () -> {});
    }

    private CubismLoggerBridge(final Object logger, final Handles handles, final Runnable cleanup) {
        Objects.requireNonNull(logger, "logger");
        plainHandles = bindAll(handles.plain(), logger);
        failureHandles = bindAll(handles.failure(), logger);
        this.cleanup = Objects.requireNonNull(cleanup, "cleanup");
    }

    static CubismLoggerBridge connect(final ClassLoader hostClassLoader) throws ReflectiveOperationException {
        final ClassLoader loader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final Class<?> loggerApi = HostClassCache.load(loader, "org.apache.logging.log4j.Logger", true);
        final Class<?> logManager = HostClassCache.load(loader, "org.apache.logging.log4j.LogManager", true);
        final Object logger = HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(logManager, "getLogger", String.class), null, LOGGER_NAME);
        final Handles handles = resolve(loggerApi);

        final Class<?> levelType = HostClassCache.load(loader, "org.apache.logging.log4j.Level", true);
        final Class<?> configurator =
                HostClassCache.load(loader, "org.apache.logging.log4j.core.config.Configurator", true);
        final Method setLevel = HostHandleBinder.publicMethod(configurator, "setLevel", String.class, levelType);
        final Object previousLevel =
                HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(loggerApi, "getLevel"), logger);
        final Runnable cleanup = () -> invokeLevel(setLevel, previousLevel);

        HostHandleBinder.invokeMethod(
                setLevel,
                null,
                LOGGER_NAME,
                HostHandleBinder.publicField(levelType, "ALL").get(null));
        return new CubismLoggerBridge(logger, handles, cleanup);
    }

    void write(final KernelLog.Level level, final String component, final String message, final Throwable failure) {
        final String hostMessage = "[" + component + "] " + message;
        try {
            if (failure == null) {
                plainHandles[level.ordinal()].invokeExact(hostMessage);
            } else {
                failureHandles[level.ordinal()].invokeExact(hostMessage, failure);
            }
        } catch (Error error) {
            throw error;
        } catch (Throwable thrown) {
            FatalErrors.rethrowIfFatal(thrown);
            throw new IllegalStateException("Cubism logger rejected a Turboism record", thrown);
        }
    }

    void close() {
        cleanup.run();
    }

    private static Handles resolveUnchecked(final Class<?> loggerType) {
        try {
            return resolve(loggerType);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException("logger does not expose every supported level", exception);
        }
    }

    private static Handles resolve(final Class<?> loggerType) throws ReflectiveOperationException {
        final KernelLog.Level[] levels = KernelLog.Level.values();
        final MethodHandle[] plain = new MethodHandle[levels.length];
        final MethodHandle[] failure = new MethodHandle[levels.length];
        for (KernelLog.Level level : levels) {
            final String name = level.name().toLowerCase(Locale.ROOT);
            plain[level.ordinal()] =
                    HostHandles.virtual(HostHandleBinder.publicMethod(loggerType, name, String.class), PLAIN_SHAPE);
            failure[level.ordinal()] = HostHandles.virtual(
                    HostHandleBinder.publicMethod(loggerType, name, String.class, Throwable.class), FAILURE_SHAPE);
        }
        return new Handles(plain, failure);
    }

    private static MethodHandle[] bindAll(final MethodHandle[] unbound, final Object logger) {
        final MethodHandle[] bound = new MethodHandle[unbound.length];
        for (int i = 0; i < unbound.length; i++) {
            bound[i] = unbound[i].bindTo(logger);
        }
        return bound;
    }

    private static void invokeLevel(final Method setLevel, final Object level) {
        try {
            HostHandleBinder.invokeMethod(setLevel, null, LOGGER_NAME, level);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    "native-notice", "Cubism logger level restoration was unavailable");
        }
    }

    private record Handles(MethodHandle[] plain, MethodHandle[] failure) {}
}
