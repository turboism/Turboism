package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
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

    private static final String TABLE = "deferred-gl-error";

    /**
     * Resolves the deferred-report host handles without initializing the Editor; returns
     * {@code null} when any required shape is absent.
     *
     * @param loader the host loader attested by the verified installer
     * @return the bound accessors, or {@code null} when the host shape is absent
     */
    public static DeferredGlErrorAccessors resolve(final ClassLoader loader) {
        try {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            final Class<?> exceptionClass = binder.loadClass("glException");
            return new DeferredGlErrorAccessors(
                    binder.virtual("gl.glGetError", MethodType.methodType(int.class, Object.class)),
                    binder.getter("log.instance", MethodType.methodType(Object.class))
                            .invoke(),
                    binder.staticCall(
                            "log.write",
                            MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    Object.class,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)),
                    binder.construct(
                            exceptionClass,
                            "glException.ctor",
                            MethodType.methodType(exceptionClass, String.class)));
        } catch (Throwable absent) {
            FatalErrors.rethrowIfFatal(absent);
            return null;
        }
    }
}
