package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import java.lang.ref.WeakReference;

/**
 * Coordinates safe per-thread handoff between {@code CModelSource$a.a(File, boolean)} and
 * {@code com/live2d/cubism/doc/a/b/b.b(File)} so background PNG pre-decoding runs before setup,
 * an unmutated immediate duplicate {@code setup()} call is elided, and pre-packed RGBA textures
 * remain available through the first JOGL render frame before event-driven release.
 */
public final class ModelOpenFlowBridge {

    static final long NO_LOAD_SESSION = 0L;

    private static final Object SESSION_LOCK = new Object();
    private static volatile long loadSessionGeneration;
    private static volatile boolean loadSessionActive;
    private static volatile boolean awaitingFirstFrame;
    private static volatile boolean firstFrameUploadObserved;
    private static int scheduledPrepackCount;
    private static int consumedPrepackCount;
    private static final ThreadLocal<WeakReference<Object>> COMPLETED_FACTORY_SETUP = new ThreadLocal<>();

    static {
        GlFrameLifecycleHooks.registerRenderFrameEndListener(ModelOpenFlowBridge::onGlFrameCompleted);
    }

    private ModelOpenFlowBridge() {}

    /**
     * Opens a new load session generation, cancels any stale queued pre-decode tasks from prior
     * sessions, and clears setup tokens, extended-interpolation markers, transient fallback buffer,
     * and stale pre-packed RGBA cache entries (recycling evicted direct buffers into the bounded
     * direct buffer pool) before opening a model.
     */
    public static void beginFactoryOpen() {
        final long previousGeneration;
        synchronized (SESSION_LOCK) {
            previousGeneration = loadSessionGeneration;
            loadSessionGeneration = previousGeneration + 1L;
            loadSessionActive = true;
            awaitingFirstFrame = false;
            firstFrameUploadObserved = false;
            scheduledPrepackCount = 0;
            consumedPrepackCount = 0;
        }
        COMPLETED_FACTORY_SETUP.remove();
        ImageDecodeBridge.cancelLoadSessionTasks(previousGeneration);
        ModelOpenMemoryBudget.shared().signalAll();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        DirectTextureUploadBridge.clearTransientFallbackBuffer();
        DirectTextureUploadBridge.clearPrepackedCache();
    }

    /**
     * Marks normal completion of {@code DOCUMENT_LOADER.b(File)}, clears per-load setup and
     * extended-interpolation markers, and transitions the active load session into the
     * awaiting-first-frame phase so pre-packed RGBA buffers survive until the first JOGL render
     * frame consumes them.
     */
    public static void endDocumentLoad() {
        COMPLETED_FACTORY_SETUP.remove();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        final long closedGeneration;
        synchronized (SESSION_LOCK) {
            if (!loadSessionActive) {
                return;
            }
            awaitingFirstFrame = true;
            if (scheduledPrepackCount > 0 && consumedPrepackCount >= scheduledPrepackCount) {
                closedGeneration = closeSessionLocked();
            } else {
                return;
            }
        }
        releaseSessionResources(closedGeneration);
    }

    /**
     * Immediately aborts the active load session on an exceptional exit from
     * {@code DOCUMENT_LOADER.b(File)}, advancing the session generation, cancelling queued
     * pre-decode tasks, waking blocked budget waiters, and releasing all retained off-heap texture
     * state.
     */
    public static void abortDocumentLoad() {
        closeActiveSessionAndRelease();
    }

    /**
     * Completes an awaiting-first-frame load session after the first JOGL render frame finishes
     * uploading textures, advancing the session generation, cancelling stale queued pre-decode
     * tasks, waking blocked budget waiters, and releasing all retained off-heap texture state.
     */
    public static void onFirstFrameRenderCompleted() {
        closeActiveSessionAndRelease();
    }

    /**
     * Event-driven cleanup triggered when a modeling document closes, ensuring any active or
     * awaiting-first-frame load session is closed, stale background pre-decode tasks are cancelled,
     * and retained off-heap texture state is released.
     */
    public static void onDocumentClosed() {
        closeActiveSessionAndRelease();
    }

    private static void closeActiveSessionAndRelease() {
        final long closedGeneration;
        synchronized (SESSION_LOCK) {
            closedGeneration = closeSessionLocked();
        }
        releaseSessionResources(closedGeneration);
    }

    private static long closeSessionLocked() {
        final long closedGeneration = loadSessionGeneration;
        loadSessionActive = false;
        awaitingFirstFrame = false;
        firstFrameUploadObserved = false;
        scheduledPrepackCount = 0;
        consumedPrepackCount = 0;
        loadSessionGeneration = closedGeneration + 1L;
        return closedGeneration;
    }

    private static void releaseSessionResources(final long closedGeneration) {
        COMPLETED_FACTORY_SETUP.remove();
        ImageDecodeBridge.cancelLoadSessionTasks(closedGeneration);
        ModelOpenMemoryBudget.shared().signalAll();
        ExtendedInterpolationParallelBridge.clearPrecomputed();
        DirectTextureUploadBridge.releaseRetainedState();
    }

    static void recordScheduledPrepackCount(final long sessionId, final int count) {
        if (count <= 0) {
            return;
        }
        synchronized (SESSION_LOCK) {
            if (loadSessionActive && loadSessionGeneration == sessionId) {
                scheduledPrepackCount += count;
            }
        }
    }

    static void onTextureUploadCompleted(final boolean consumedPrepacked) {
        if (!loadSessionActive) {
            return;
        }
        final long closedGeneration;
        synchronized (SESSION_LOCK) {
            if (!loadSessionActive) {
                return;
            }
            firstFrameUploadObserved = true;
            if (consumedPrepacked) {
                consumedPrepackCount++;
            }
            if (awaitingFirstFrame && scheduledPrepackCount > 0 && consumedPrepackCount >= scheduledPrepackCount) {
                closedGeneration = closeSessionLocked();
            } else {
                return;
            }
        }
        DirectTextureUploadBridge.flushPendingGlErrorCheck();
        releaseSessionResources(closedGeneration);
    }

    static void onGlFrameCompleted() {
        if (!awaitingFirstFrame) {
            return;
        }
        final long closedGeneration;
        synchronized (SESSION_LOCK) {
            if (loadSessionActive && awaitingFirstFrame && (firstFrameUploadObserved || scheduledPrepackCount == 0)) {
                closedGeneration = closeSessionLocked();
            } else {
                return;
            }
        }
        DirectTextureUploadBridge.flushPendingGlErrorCheck();
        releaseSessionResources(closedGeneration);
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

    static boolean isAwaitingFirstFrame() {
        return loadSessionActive && awaitingFirstFrame;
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
                awaitingFirstFrame = false;
                firstFrameUploadObserved = false;
                scheduledPrepackCount = 0;
                consumedPrepackCount = 0;
            }
            return loadSessionGeneration;
        }
    }
}
