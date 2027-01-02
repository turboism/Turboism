package dev.turboism.adapter.cubism.optimization.modelopen.glstate;

import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongPredicate;

/**
 * GL-thread-local cache of pixel unpack baselines and event-driven deferred GL error checkpoints
 * scoped to active model-open load sessions.
 */
public final class DirectTextureGlStateCache {

    private static final int GL_TEXTURE_2D = 0x0DE1;
    private static final int GL_UNPACK_ROW_LENGTH = 0x0CF2;
    private static final int GL_UNPACK_SKIP_ROWS = 0x0CF3;
    private static final int GL_UNPACK_SKIP_PIXELS = 0x0CF4;
    private static final int GL_UNPACK_ALIGNMENT = 0x0CF5;
    private static final int UNPACK_ZERO = 0;
    private static final int UNPACK_ALIGNMENT_ONE = 1;

    private static final AtomicLong GL_STATE_EPOCH = new AtomicLong();
    private static final ThreadLocal<UnpackStateCache> UNPACK_STATE_CACHE = new ThreadLocal<>();
    private static final ThreadLocal<PendingGlErrorCheck> PENDING_GL_ERROR_CHECK = new ThreadLocal<>();

    private DirectTextureGlStateCache() {}

    /**
     * Increments the global GL state epoch so any cached unpack baselines and deferred error
     * checkpoints on other threads are discarded without invoking OpenGL off the GL thread.
     */
    public static void incrementGlStateEpoch() {
        GL_STATE_EPOCH.incrementAndGet();
    }

    /** Invalidates the cached pixel unpack baseline on the current GL thread. */
    public static void invalidateCurrentThreadUnpackStateCache() {
        UNPACK_STATE_CACHE.remove();
    }

    /**
     * Re-evaluates {@link OptimizationProperties#DEFERRED_GL_ERROR_ENABLE_PROPERTY} into the cached
     * hot-path flag read during texture uploads.
     *
     * @return updated deferred GL error check activation state
     */
    public static boolean refreshDeferredGlErrorCheckEnabled() {
        return OptimizationProperties.refreshDeferredGlErrorCheckEnabled();
    }

    /**
     * Returns whether deferred texture GL error checking is enabled (default {@code true}), reading
     * the cached volatile flag without querying {@link System#getProperty(String)}.
     *
     * @return {@code true} when deferred texture GL error checking is enabled
     */
    public static boolean isDeferredGlErrorCheckEnabled() {
        return OptimizationProperties.isDeferredGlErrorCheckEnabledCached();
    }

    /**
     * Populates {@code scratch} with the current pixel unpack baseline, reusing the thread-local
     * cache during an active load session when {@code gl3}, session generation, epoch, and GL2GL3
     * mode match.
     *
     * @param glGetIntegerv method handle for {@code glGetIntegerv(int, int[], int)}
     * @param gl3 active JOGL {@code GL3} instance
     * @param isGl2Gl3 whether row-length and skip parameters are supported
     * @param scratch thread-local int scratch buffer
     * @param alignIdx scratch index for {@code GL_UNPACK_ALIGNMENT}
     * @param rowLenIdx scratch index for {@code GL_UNPACK_ROW_LENGTH}
     * @param skipRowsIdx scratch index for {@code GL_UNPACK_SKIP_ROWS}
     * @param skipPixelsIdx scratch index for {@code GL_UNPACK_SKIP_PIXELS}
     * @param sessionActive whether a model-open load session is currently active
     * @param sessionGeneration current load session generation
     * @param sessionStillActive predicate verifying {@code sessionGeneration} remains active
     * @throws Throwable if the OpenGL query fails
     */
    public static void readUnpackState(
            final MethodHandle glGetIntegerv,
            final Object gl3,
            final boolean isGl2Gl3,
            final int[] scratch,
            final int alignIdx,
            final int rowLenIdx,
            final int skipRowsIdx,
            final int skipPixelsIdx,
            final boolean sessionActive,
            final long sessionGeneration,
            final LongPredicate sessionStillActive)
            throws Throwable {
        if (sessionActive) {
            final long epoch = GL_STATE_EPOCH.get();
            final UnpackStateCache cached = UNPACK_STATE_CACHE.get();
            if (cached != null && cached.matches(gl3, sessionGeneration, epoch, isGl2Gl3)) {
                scratch[alignIdx] = cached.alignment;
                if (isGl2Gl3) {
                    scratch[rowLenIdx] = cached.rowLength;
                    scratch[skipRowsIdx] = cached.skipRows;
                    scratch[skipPixelsIdx] = cached.skipPixels;
                }
                return;
            }
            invalidateCurrentThreadUnpackStateCache();
            queryUnpackState(glGetIntegerv, gl3, isGl2Gl3, scratch, alignIdx, rowLenIdx, skipRowsIdx, skipPixelsIdx);
            if (sessionStillActive.test(sessionGeneration) && GL_STATE_EPOCH.get() == epoch) {
                UNPACK_STATE_CACHE.set(new UnpackStateCache(
                        gl3,
                        sessionGeneration,
                        epoch,
                        isGl2Gl3,
                        scratch[alignIdx],
                        isGl2Gl3 ? scratch[rowLenIdx] : UNPACK_ZERO,
                        isGl2Gl3 ? scratch[skipRowsIdx] : UNPACK_ZERO,
                        isGl2Gl3 ? scratch[skipPixelsIdx] : UNPACK_ZERO));
            }
            return;
        }
        invalidateCurrentThreadUnpackStateCache();
        queryUnpackState(glGetIntegerv, gl3, isGl2Gl3, scratch, alignIdx, rowLenIdx, skipRowsIdx, skipPixelsIdx);
    }

    private static void queryUnpackState(
            final MethodHandle glGetIntegerv,
            final Object gl3,
            final boolean isGl2Gl3,
            final int[] scratch,
            final int alignIdx,
            final int rowLenIdx,
            final int skipRowsIdx,
            final int skipPixelsIdx)
            throws Throwable {
        glGetIntegerv.invokeExact(gl3, GL_UNPACK_ALIGNMENT, scratch, alignIdx);
        if (isGl2Gl3) {
            glGetIntegerv.invokeExact(gl3, GL_UNPACK_ROW_LENGTH, scratch, rowLenIdx);
            glGetIntegerv.invokeExact(gl3, GL_UNPACK_SKIP_ROWS, scratch, skipRowsIdx);
            glGetIntegerv.invokeExact(gl3, GL_UNPACK_SKIP_PIXELS, scratch, skipPixelsIdx);
        }
    }

    /**
     * Checks any pending deferred GL error checkpoint before starting a texture upload, discarding
     * epoch-stale checkpoints and flushing immediately when the GL context, shader instance,
     * session, or preference flag changed.
     *
     * @param shader shader utility owner for the upcoming upload
     * @param gl3 active JOGL {@code GL3} instance for the upcoming upload
     * @param sessionActive whether a model-open load session is currently active
     * @param sessionGeneration current load session generation
     */
    public static void preparePendingGlErrorCheck(
            final Object shader, final Object gl3, final boolean sessionActive, final long sessionGeneration) {
        final PendingGlErrorCheck pending = PENDING_GL_ERROR_CHECK.get();
        if (pending == null) {
            return;
        }
        final long currentEpoch = GL_STATE_EPOCH.get();
        if (pending.deferredCount <= 0 || pending.glStateEpoch != currentEpoch) {
            PENDING_GL_ERROR_CHECK.remove();
            return;
        }
        final Object pendingGl = pending.glRef == null ? null : pending.glRef.get();
        final Object pendingShader = pending.shaderRef == null ? null : pending.shaderRef.get();
        final boolean glChanged = pendingGl != gl3;
        final boolean shaderChanged = pendingShader != shader;
        final boolean sessionChanged = !sessionActive || pending.loadSessionGeneration != sessionGeneration;
        if (glChanged) {
            invalidateCurrentThreadUnpackStateCache();
        }
        if (glChanged || shaderChanged || sessionChanged || !isDeferredGlErrorCheckEnabled()) {
            flushPendingGlErrorCheck();
        }
    }

    /**
     * Defers a texture GL error check during an active load session when deferred mode is enabled,
     * or executes {@code checkGlError} synchronously otherwise.
     *
     * @param checkGlError optional shader GL error check method handle
     * @param shader shader utility owner
     * @param gl3 active JOGL {@code GL3} instance
     * @param label diagnostic error-check label
     * @param sessionActive whether a model-open load session is currently active
     * @param sessionGeneration current load session generation
     * @throws Throwable if synchronous error checking throws
     */
    public static void recordOrCheckGlError(
            final MethodHandle checkGlError,
            final Object shader,
            final Object gl3,
            final String label,
            final boolean sessionActive,
            final long sessionGeneration)
            throws Throwable {
        if (checkGlError == null) {
            return;
        }
        if (isDeferredGlErrorCheckEnabled() && sessionActive) {
            recordDeferredGlErrorCheck(checkGlError, shader, gl3, label, sessionGeneration);
            return;
        }
        checkGlError.invokeExact(shader, gl3, label, false);
    }

    private static void recordDeferredGlErrorCheck(
            final MethodHandle checkGlError,
            final Object shader,
            final Object gl3,
            final String label,
            final long sessionGeneration) {
        if (checkGlError == null) {
            return;
        }
        final long epoch = GL_STATE_EPOCH.get();
        final PendingGlErrorCheck pending = PENDING_GL_ERROR_CHECK.get();
        if (pending != null
                && pending.deferredCount > 0
                && pending.glStateEpoch == epoch
                && pending.loadSessionGeneration == sessionGeneration
                && pending.glRef != null
                && pending.glRef.get() == gl3
                && pending.shaderRef != null
                && pending.shaderRef.get() == shader) {
            pending.lastLabel = label;
            pending.deferredCount++;
            return;
        }
        if (pending != null) {
            if (pending.glStateEpoch == epoch && pending.deferredCount > 0) {
                flushPendingGlErrorCheck();
            } else {
                PENDING_GL_ERROR_CHECK.remove();
            }
        }
        PENDING_GL_ERROR_CHECK.set(new PendingGlErrorCheck(checkGlError, shader, gl3, sessionGeneration, epoch, label));
    }

    /**
     * Runs mipmap generation and texture GL error checking for direct GL3 uploads, deferring during
     * active load sessions, coalescing mipmap checks outside sessions when enabled, or running both
     * synchronous checks when disabled.
     *
     * @param checkGlError optional shader GL error check method handle
     * @param glGenerateMipmap method handle for {@code glGenerateMipmap(int)}
     * @param shader shader utility owner
     * @param gl3 active JOGL {@code GL3} instance
     * @param mipmap whether mipmaps must be generated
     * @param createLabel diagnostic label for texture creation
     * @param mipmapLabel diagnostic label for mipmap generation
     * @param sessionActive whether a model-open load session is currently active
     * @param sessionGeneration current load session generation
     * @throws Throwable if mipmap generation or error checking throws
     */
    public static void finalizeDirectGl3ErrorChecks(
            final MethodHandle checkGlError,
            final MethodHandle glGenerateMipmap,
            final Object shader,
            final Object gl3,
            final boolean mipmap,
            final String createLabel,
            final String mipmapLabel,
            final boolean sessionActive,
            final long sessionGeneration)
            throws Throwable {
        final boolean deferEnabled = isDeferredGlErrorCheckEnabled();
        if (deferEnabled && sessionActive) {
            recordDeferredGlErrorCheck(checkGlError, shader, gl3, createLabel, sessionGeneration);
            if (mipmap) {
                glGenerateMipmap.invokeExact(gl3, GL_TEXTURE_2D);
                recordDeferredGlErrorCheck(checkGlError, shader, gl3, mipmapLabel, sessionGeneration);
            }
        } else if (deferEnabled && mipmap) {
            glGenerateMipmap.invokeExact(gl3, GL_TEXTURE_2D);
            if (checkGlError != null) {
                checkGlError.invokeExact(shader, gl3, mipmapLabel, false);
            }
        } else {
            if (checkGlError != null) {
                checkGlError.invokeExact(shader, gl3, createLabel, false);
            }
            if (mipmap) {
                glGenerateMipmap.invokeExact(gl3, GL_TEXTURE_2D);
                if (checkGlError != null) {
                    checkGlError.invokeExact(shader, gl3, mipmapLabel, false);
                }
            }
        }
    }

    /**
     * Applies tightly packed pixel unpack parameters before texture upload when the baseline
     * differs from upload requirements.
     *
     * @param glPixelStorei method handle for {@code glPixelStorei(int, int)}
     * @param gl3 active JOGL {@code GL3} instance
     * @param changeAlignment whether {@code GL_UNPACK_ALIGNMENT} must be reset to {@code 1}
     * @param isGl2Gl3 whether row-length and skip parameters are supported
     * @param prevRowLength saved {@code GL_UNPACK_ROW_LENGTH}
     * @param prevSkipRows saved {@code GL_UNPACK_SKIP_ROWS}
     * @param prevSkipPixels saved {@code GL_UNPACK_SKIP_PIXELS}
     * @throws Throwable if {@code glPixelStorei} throws
     */
    public static void applyUploadUnpackState(
            final MethodHandle glPixelStorei,
            final Object gl3,
            final boolean changeAlignment,
            final boolean isGl2Gl3,
            final int prevRowLength,
            final int prevSkipRows,
            final int prevSkipPixels)
            throws Throwable {
        if (changeAlignment) {
            glPixelStorei.invokeExact(gl3, GL_UNPACK_ALIGNMENT, UNPACK_ALIGNMENT_ONE);
        }
        if (isGl2Gl3) {
            if (prevRowLength != UNPACK_ZERO) {
                glPixelStorei.invokeExact(gl3, GL_UNPACK_ROW_LENGTH, UNPACK_ZERO);
            }
            if (prevSkipRows != UNPACK_ZERO) {
                glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_ROWS, UNPACK_ZERO);
            }
            if (prevSkipPixels != UNPACK_ZERO) {
                glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_PIXELS, UNPACK_ZERO);
            }
        }
    }

    /**
     * Restores previously saved pixel unpack parameters after texture upload completes or fails.
     *
     * @param glPixelStorei method handle for {@code glPixelStorei(int, int)}
     * @param gl3 active JOGL {@code GL3} instance
     * @param changeAlignment whether {@code GL_UNPACK_ALIGNMENT} was modified
     * @param prevAlignment saved {@code GL_UNPACK_ALIGNMENT}
     * @param isGl2Gl3 whether row-length and skip parameters are supported
     * @param prevRowLength saved {@code GL_UNPACK_ROW_LENGTH}
     * @param prevSkipRows saved {@code GL_UNPACK_SKIP_ROWS}
     * @param prevSkipPixels saved {@code GL_UNPACK_SKIP_PIXELS}
     */
    public static void restoreUnpackState(
            final MethodHandle glPixelStorei,
            final Object gl3,
            final boolean changeAlignment,
            final int prevAlignment,
            final boolean isGl2Gl3,
            final int prevRowLength,
            final int prevSkipRows,
            final int prevSkipPixels) {
        try {
            if (changeAlignment) {
                glPixelStorei.invokeExact(gl3, GL_UNPACK_ALIGNMENT, prevAlignment);
            }
            if (isGl2Gl3) {
                if (prevRowLength != UNPACK_ZERO) {
                    glPixelStorei.invokeExact(gl3, GL_UNPACK_ROW_LENGTH, prevRowLength);
                }
                if (prevSkipRows != UNPACK_ZERO) {
                    glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_ROWS, prevSkipRows);
                }
                if (prevSkipPixels != UNPACK_ZERO) {
                    glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_PIXELS, prevSkipPixels);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Flushes any pending deferred GL error checkpoint on the current GL thread if its epoch is
     * still current.
     */
    public static void flushPendingGlErrorCheck() {
        final PendingGlErrorCheck pending = PENDING_GL_ERROR_CHECK.get();
        if (pending == null) {
            return;
        }
        PENDING_GL_ERROR_CHECK.remove();
        if (pending.deferredCount <= 0 || pending.glStateEpoch != GL_STATE_EPOCH.get()) {
            return;
        }
        final MethodHandle checkGlError = pending.checkGlError;
        if (checkGlError == null) {
            return;
        }
        final Object shader = pending.shaderRef == null ? null : pending.shaderRef.get();
        final Object gl3 = pending.glRef == null ? null : pending.glRef.get();
        if (shader == null || gl3 == null) {
            return;
        }
        try {
            checkGlError.invokeExact(shader, gl3, pending.lastLabel, false);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static final class UnpackStateCache {
        private final WeakReference<Object> glRef;
        private final long loadSessionGeneration;
        private final long glStateEpoch;
        private final boolean isGl2Gl3;
        private final int alignment;
        private final int rowLength;
        private final int skipRows;
        private final int skipPixels;

        private UnpackStateCache(
                final Object gl3,
                final long loadSessionGeneration,
                final long glStateEpoch,
                final boolean isGl2Gl3,
                final int alignment,
                final int rowLength,
                final int skipRows,
                final int skipPixels) {
            this.glRef = new WeakReference<>(gl3);
            this.loadSessionGeneration = loadSessionGeneration;
            this.glStateEpoch = glStateEpoch;
            this.isGl2Gl3 = isGl2Gl3;
            this.alignment = alignment;
            this.rowLength = rowLength;
            this.skipRows = skipRows;
            this.skipPixels = skipPixels;
        }

        private boolean matches(
                final Object gl3, final long sessionGeneration, final long epoch, final boolean gl2Gl3) {
            return glRef.get() == gl3
                    && loadSessionGeneration == sessionGeneration
                    && glStateEpoch == epoch
                    && isGl2Gl3 == gl2Gl3;
        }
    }

    private static final class PendingGlErrorCheck {
        private final MethodHandle checkGlError;
        private final WeakReference<Object> shaderRef;
        private final WeakReference<Object> glRef;
        private final long loadSessionGeneration;
        private final long glStateEpoch;
        private String lastLabel;
        private int deferredCount;

        private PendingGlErrorCheck(
                final MethodHandle checkGlError,
                final Object shader,
                final Object gl3,
                final long loadSessionGeneration,
                final long glStateEpoch,
                final String lastLabel) {
            this.checkGlError = checkGlError;
            this.shaderRef = new WeakReference<>(shader);
            this.glRef = new WeakReference<>(gl3);
            this.loadSessionGeneration = loadSessionGeneration;
            this.glStateEpoch = glStateEpoch;
            this.lastLabel = lastLabel;
            this.deferredCount = 1;
        }
    }
}
