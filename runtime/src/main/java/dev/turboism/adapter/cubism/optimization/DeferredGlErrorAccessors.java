package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Extra host handles needed by the deferred GL error-check path: real {@code GL.glGetError},
 * the host error logger, and the host {@code GLException(String)} constructor.
 *
 * <p>{@code null} keeps deferred checkpoints inert so emitted checkpoints fall back to the real
 * inline {@code glGetError()}.</p>
 *
 * @param glGetError the gl get error
 * @param logger the logger
 * @param log the log
 * @param exceptionNew the exception new
 */
public record DeferredGlErrorAccessors(
        MethodHandle glGetError, Object logger, MethodHandle log, MethodHandle exceptionNew) {

    /**
     * Resolves the deferred-report host handles without initializing the Editor; returns
     * {@code null} when any required shape is absent.
     *
     * @param loader the host loader attested by the verified installer
     * @return the bound accessors, or {@code null} when the host shape is absent
     */
    public static DeferredGlErrorAccessors resolve(final ClassLoader loader) {
        try {
            final Class<?> gl = HostClassCache.load(loader, "com.jogamp.opengl.GL", false);
            final Class<?> logClass = HostClassCache.load(loader, OptimizationCommonHostNames.LOG_CLASS, false);
            final Class<?> exception = HostClassCache.load(loader, "com.jogamp.opengl.GLException", false);
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            return new DeferredGlErrorAccessors(
                    lookup.findVirtual(gl, "glGetError", MethodType.methodType(int.class))
                            .asType(MethodType.methodType(int.class, Object.class)),
                    lookup.findStaticGetter(logClass, OptimizationCommonHostNames.LOG_FIELD_A2, logClass)
                            .invoke(),
                    lookup.findStatic(
                                    logClass,
                                    OptimizationCommonHostNames.LOOKUP_MEMBER_B,
                                    MethodType.methodType(
                                            void.class,
                                            logClass,
                                            Object.class,
                                            boolean.class,
                                            String.class,
                                            int.class,
                                            Object.class))
                            .asType(MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    Object.class,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)),
                    lookup.findConstructor(exception, MethodType.methodType(void.class, String.class)));
        } catch (Throwable absent) {
            FatalErrors.rethrowIfFatal(absent);
            return null;
        }
    }
}
