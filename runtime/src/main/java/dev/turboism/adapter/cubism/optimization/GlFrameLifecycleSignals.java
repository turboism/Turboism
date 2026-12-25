package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.function.BiConsumer;

/**
 * Low-overhead event-driven bridge coordinating GL frame boundaries, shader uniform cache
 * invalidation, and upload-elision error observations across isolated optimization sub-packages.
 */
public final class GlFrameLifecycleSignals {

    /** Observer receiving validated render-frame boundary and invalidation notifications. */
    public interface ShaderUniformFrameObserver {
        /**
         * Opens a validated render-thread frame scope.
         *
         * @param gl host GL instance for the active render frame
         * @param context host GL context object
         * @param handle native GL context handle
         */
        void beginFrame(Object gl, Object context, long handle);

        /** Closes the active render-thread frame scope. */
        void endFrame();

        /** Invalidates cached shader uniform state across contexts. */
        void invalidateAll();
    }

    private static volatile ShaderUniformFrameObserver shaderUniformObserver;

    private GlFrameLifecycleSignals() {}

    /**
     * Registers the stateless shader-uniform observer owned by {@code NativeShaderUniformBridge}.
     *
     * @param observer observer to receive frame lifecycle notifications, or {@code null} to clear
     */
    public static void registerShaderUniformObserver(final ShaderUniformFrameObserver observer) {
        shaderUniformObserver = observer;
    }

    /**
     * Notifies the shader-uniform cache that a validated render frame has begun.
     *
     * @param gl host GL instance for the active render frame
     * @param context host GL context object
     * @param handle native GL context handle
     */
    public static void beginShaderFrame(final Object gl, final Object context, final long handle) {
        final ShaderUniformFrameObserver observer = shaderUniformObserver;
        if (observer != null) {
            observer.beginFrame(gl, context, handle);
        }
    }

    /** Notifies the shader-uniform cache that the current render frame has ended. */
    public static void endShaderFrame() {
        final ShaderUniformFrameObserver observer = shaderUniformObserver;
        if (observer != null) {
            observer.endFrame();
        }
    }

    /** Notifies the shader-uniform cache to invalidate all cached uniform state. */
    public static void invalidateAllShaders() {
        final ShaderUniformFrameObserver observer = shaderUniformObserver;
        if (observer != null) {
            observer.invalidateAll();
        }
    }

    /** Invalidates upload-elision state at render boundaries via the published lifecycle slot. */
    public static void invalidateUploads() {
        try {
            final Object slot = System.getProperties().get(OptimizationPropertyKeys.UPLOAD_ELISION_LIFECYCLE_PROPERTY);
            if (slot instanceof Runnable callback) {
                callback.run();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Feeds a real host GL error result to the published upload-elision error observer slot.
     *
     * @param gl host GL instance reporting the error
     * @param error OpenGL error code returned by the host
     */
    @SuppressWarnings("unchecked")
    public static void observeUploadError(final Object gl, final int error) {
        try {
            final Object slot = System.getProperties().get(OptimizationPropertyKeys.UPLOAD_ELISION_ERROR_PROPERTY);
            if (slot instanceof BiConsumer<?, ?> callback) {
                ((BiConsumer<Object, Integer>) callback).accept(gl, error);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            invalidateUploads();
        }
    }
}
