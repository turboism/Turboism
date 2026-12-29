package dev.turboism.adapter.cubism.optimization.modelopen;

import java.lang.ref.WeakReference;

/**
 * Coordinates safe per-thread handoff between {@code CModelSource$a.a(File, boolean)} and
 * {@code com/live2d/cubism/doc/a/b/b.b(File)} so background PNG pre-decoding runs before setup and
 * an unmutated immediate duplicate {@code setup()} call is elided.
 */
public final class ModelOpenFlowBridge {

    static final long NO_LOAD_SESSION = 0L;

    private static final Object SESSION_LOCK = new Object();
    private static volatile long loadSessionGeneration;
    private static volatile boolean loadSessionActive;
    private static final ThreadLocal<WeakReference<Object>> COMPLETED_FACTORY_SETUP = new ThreadLocal<>();

    private ModelOpenFlowBridge() {}

    /**
     * Opens a new load session generation, cancels any stale queued pre-decode tasks from prior
     * sessions, and clears setup tokens, extended-interpolation markers, transient fallback buffer,
     * and stale pre-packed RGBA cache entries before opening a model.
     */
    public static void beginFactoryOpen() {
        final long previousGeneration;
        synchronized (SESSION_LOCK) {
            previousGeneration = loadSessionGeneration;
            loadSessionGeneration = previousGeneration + 1L;
            loadSessionActive = true;
        }
        COMPLETED_FACTORY_SETUP.remove();
        ImageDecodeBridge.cancelLoadSessionTasks(previousGeneration);
        ModelOpenMemoryBudget.shared().signalAll();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        DirectTextureUploadBridge.clearTransientFallbackBuffer();
        DirectTextureUploadBridge.clearPrepackedCache();
    }

    /**
     * Marks the active load session closed, advances the session generation so late background
     * tasks cannot write to off-heap caches, purges queued pre-decode tasks belonging to the closed
     * session, wakes blocked budget waiters, and releases all retained off-heap texture buffers.
     */
    public static void endDocumentLoad() {
        final long closedGeneration;
        synchronized (SESSION_LOCK) {
            closedGeneration = loadSessionGeneration;
            loadSessionActive = false;
            loadSessionGeneration = closedGeneration + 1L;
        }
        COMPLETED_FACTORY_SETUP.remove();
        ImageDecodeBridge.cancelLoadSessionTasks(closedGeneration);
        ModelOpenMemoryBudget.shared().signalAll();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        DirectTextureUploadBridge.releaseRetainedState();
    }

    /**
     * Schedules mode-aware background PNG pre-decoding for active texture resources before factory
     * {@code CModelSource.setup()} runs, avoiding lazy filter evaluation before setup.
     *
     * @param modelSource deserialized {@code CModelSource} instance about to initialize
     */
    public static void beforeFactorySetup(final Object modelSource) {
        if (modelSource != null) {
            final long sessionId = activeOrStartLoadSession();
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, false, sessionId);
        }
    }

    /**
     * Clears any unconsumed precomputed extended-interpolation markers, records that factory
     * deserialization finished invoking {@code CModelSource.setup()} cleanly on {@code modelSource},
     * and schedules mode-aware background pre-decoding and RGBA pre-packing for active render
     * textures bound to the current load session.
     *
     * @param modelSource initialized {@code CModelSource} instance
     */
    public static void markFactorySetupCompleted(final Object modelSource) {
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        if (modelSource != null) {
            COMPLETED_FACTORY_SETUP.set(new WeakReference<>(modelSource));
            final long sessionId = activeOrStartLoadSession();
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, true, sessionId);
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

    static long loadSessionGeneration() {
        return loadSessionGeneration;
    }

    static boolean isLoadSessionActive() {
        return loadSessionActive;
    }

    static boolean isLoadSessionActive(final long sessionId) {
        if (sessionId <= NO_LOAD_SESSION) {
            return true;
        }
        return loadSessionActive && loadSessionGeneration == sessionId;
    }

    static long activeOrStartLoadSession() {
        synchronized (SESSION_LOCK) {
            if (!loadSessionActive || loadSessionGeneration <= NO_LOAD_SESSION) {
                loadSessionGeneration++;
                loadSessionActive = true;
            }
            return loadSessionGeneration;
        }
    }
}
