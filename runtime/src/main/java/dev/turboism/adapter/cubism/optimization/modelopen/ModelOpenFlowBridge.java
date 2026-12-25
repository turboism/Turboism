package dev.turboism.adapter.cubism.optimization.modelopen;

import java.lang.ref.WeakReference;

/**
 * Coordinates safe per-thread handoff between {@code CModelSource$a.a(File, boolean)} and
 * {@code com/live2d/cubism/doc/a/b/b.b(File)} so background PNG pre-decoding runs before setup and
 * an unmutated immediate duplicate {@code setup()} call is elided.
 */
public final class ModelOpenFlowBridge {

    private static final ThreadLocal<WeakReference<Object>> COMPLETED_FACTORY_SETUP = new ThreadLocal<>();

    private ModelOpenFlowBridge() {}

    /**
     * Clears any prior setup token, unconsumed precomputed extended-interpolation markers,
     * transient >64 MiB fallback buffer, and stale pre-packed RGBA cache entries before opening a
     * model.
     */
    public static void beginFactoryOpen() {
        COMPLETED_FACTORY_SETUP.remove();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        DirectTextureUploadBridge.clearTransientFallbackBuffer();
        DirectTextureUploadBridge.clearPrepackedCache();
    }

    /**
     * Clears the setup token, any unconsumed precomputed extended-interpolation markers, idle
     * pooled direct buffers, and the transient >64 MiB texture fallback buffer after model open
     * finishes, retaining pre-packed RGBA entries for subsequent JOGL canvas frames.
     */
    public static void endDocumentLoad() {
        COMPLETED_FACTORY_SETUP.remove();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        DirectTextureUploadBridge.clearDirectBufferPool();
        DirectTextureUploadBridge.clearTransientFallbackBuffer();
    }

    /**
     * Schedules mode-aware background PNG pre-decoding for active texture resources before factory
     * {@code CModelSource.setup()} runs, avoiding lazy filter evaluation before setup.
     *
     * @param modelSource deserialized {@code CModelSource} instance about to initialize
     */
    public static void beforeFactorySetup(final Object modelSource) {
        if (modelSource != null) {
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, false);
        }
    }

    /**
     * Clears any unconsumed precomputed extended-interpolation markers, records that factory
     * deserialization finished invoking {@code CModelSource.setup()} cleanly on {@code modelSource},
     * and schedules mode-aware background pre-decoding and RGBA pre-packing for active render
     * textures.
     *
     * @param modelSource initialized {@code CModelSource} instance
     */
    public static void markFactorySetupCompleted(final Object modelSource) {
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        if (modelSource != null) {
            COMPLETED_FACTORY_SETUP.set(new WeakReference<>(modelSource));
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, true);
        }
    }

    /**
     * Consumes the pending factory-setup token and returns {@code true} only when {@code modelSource}
     * matches by object identity.
     *
     * @param modelSource target {@code CModelSource} about to undergo redundant {@code setup()}
     * @return {@code true} when an unmutated setup just completed on the same thread and instance
     */
    public static boolean consumeFactorySetupCompleted(final Object modelSource) {
        final WeakReference<Object> ref = COMPLETED_FACTORY_SETUP.get();
        COMPLETED_FACTORY_SETUP.remove();
        return ref != null && modelSource != null && ref.get() == modelSource;
    }
}
