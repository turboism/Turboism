package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.function.BiConsumer;

/**
 * Minimal event-driven frame lifecycle hook slots decoupling GL frame boundary owners
 * ({@code uniform}, {@code deferred}) from downstream observers ({@code shader},
 * {@code uploadelision}).
 */
public final class GlFrameLifecycleHooks {

    /** Frame lifecycle observer implemented by the native shader uniform cache bridge. */
    public interface ShaderUniformListener {
        /**
         * Signals the start of a GL render frame.
         *
         * @param gl active OpenGL interface instance
         * @param context active OpenGL context instance
         * @param handle native context handle
         */
        void beginFrame(Object gl, Object context, long handle);

        /** Signals the end of the active GL render frame. */
        void endFrame();

        /** Invalidates all cached shader uniform entries. */
        void invalidateAll();
    }

    private static volatile ShaderUniformListener shaderUniformListener;
    private static volatile Runnable renderFrameEndListener;

    private GlFrameLifecycleHooks() {}

    /**
     * Registers the shader uniform frame listener.
     *
     * @param listener frame lifecycle listener, or {@code null} to clear
     */
    public static void registerShaderUniformListener(final ShaderUniformListener listener) {
        shaderUniformListener = listener;
    }

    /**
     * Registers an event-driven listener notified after each completed GL render frame scope.
     *
     * @param listener frame-completion listener, or {@code null} to clear
     */
    public static void registerRenderFrameEndListener(final Runnable listener) {
        renderFrameEndListener = listener;
    }

    /** Notifies the registered render-frame completion listener that a GL frame scope finished. */
    public static void notifyRenderFrameCompleted() {
        final Runnable listener = renderFrameEndListener;
        if (listener == null) {
            return;
        }
        try {
            listener.run();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Notifies the shader uniform observer that a render frame has begun.
     *
     * @param gl active OpenGL interface instance
     * @param context active OpenGL context instance
     * @param handle native context handle
     */
    public static void beginShaderUniformFrame(final Object gl, final Object context, final long handle) {
        final ShaderUniformListener listener = shaderUniformListener;
        if (listener != null) {
            listener.beginFrame(gl, context, handle);
        }
    }

    /** Notifies the shader uniform observer that a render frame has ended. */
    public static void endShaderUniformFrame() {
        final ShaderUniformListener listener = shaderUniformListener;
        if (listener != null) {
            listener.endFrame();
        }
    }

    /** Notifies the shader uniform observer to invalidate all cached uniform state. */
    public static void invalidateAllShaderUniforms() {
        final ShaderUniformListener listener = shaderUniformListener;
        if (listener != null) {
            listener.invalidateAll();
        }
    }

    /** Invalidates at render boundaries: no content is carried across unproven context generations. */
    public static void invalidateUploads() {
        try {
            final Object slot = HostSlotRegistry.get(OptimizationProperties.UPLOAD_ELISION_LIFECYCLE_PROPERTY);
            if (slot instanceof Runnable callback) {
                callback.run();
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Called only for real host error results, including the real deferred frame-end query.
     *
     * @param gl the gl
     * @param error the error
     */
    // System property callback slot is registered as BiConsumer<Object, Integer>.
    @SuppressWarnings("unchecked")
    public static void observeUploadError(final Object gl, final int error) {
        try {
            final Object slot = HostSlotRegistry.get(OptimizationProperties.UPLOAD_ELISION_ERROR_PROPERTY);
            if (slot instanceof BiConsumer<?, ?> callback) {
                ((BiConsumer<Object, Integer>) callback).accept(gl, error);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            invalidateUploads();
        }
    }
}
