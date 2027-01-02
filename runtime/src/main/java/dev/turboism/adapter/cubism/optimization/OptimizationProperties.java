package dev.turboism.adapter.cubism.optimization;

/**
 * Shared system-property keys and sentinel values exchanged between isolated optimization
 * sub-packages without cross-sibling imports.
 */
public final class OptimizationProperties {

    /** Opt-in property gating warp-deform / edit-drag responsiveness optimizations. */
    public static final String EDIT_DRAG_RESPONSIVENESS_ENABLE = "turboism.optimization.warpDeformEditAcceleration";

    /** Production preference property controlling deferred GL error checks. */
    public static final String DEFERRED_GL_ERROR_ENABLE_PROPERTY = "turboism.optimization.mesaGlThread";

    /** Published {@link java.util.concurrent.atomic.AtomicBoolean} slot signaling a skipped model update frame. */
    public static final String MODEL_UPDATE_SKIPPED_FRAME = "turboism.model-update-skip.frame-skipped";

    /** Published {@link java.util.concurrent.atomic.AtomicLong} slot tracking skipped-frame epochs. */
    public static final String MODEL_UPDATE_SKIPPED_FRAME_EPOCH = "turboism.model-update-skip.frame-skipped-epoch";

    /** Typed {@code (Object)long} render-scope entry callback slot. */
    public static final String GL_FRAME_BEGIN_PROPERTY = "turboism.uniform-location.begin";

    /** Typed {@code (long)void} render-scope completion callback slot. */
    public static final String GL_FRAME_END_PROPERTY = "turboism.uniform-location.end";

    /** Typed {@code (Object,String,boolean)int} deferred GL error-check checkpoint slot. */
    public static final String DEFERRED_GL_ERROR_QUERY_PROPERTY = "turboism.deferred-error.query";

    /** Typed {@code ()Object} frame-exit deferred GL error report consult slot. */
    public static final String DEFERRED_GL_ERROR_REPORT_PROPERTY = "turboism.deferred-error.report";

    /** Published {@link java.util.concurrent.atomic.AtomicReference} slot guarding inline deferred checks. */
    public static final String DEFERRED_GL_ERROR_ACTIVE_PROPERTY = "turboism.deferred-error.active";

    /** Loader-neutral supplier of scalar uniform-location / deferred-error diagnostics. */
    public static final String UNIFORM_LOCATION_STATS_PROPERTY = "turboism.uniform-location.stats";

    /** Slot for the {@code Runnable} buffer-lifecycle clear notification in upload elision. */
    public static final String UPLOAD_ELISION_LIFECYCLE_PROPERTY = "turboism.upload-elision.lifecycle";

    /** Slot observing an existing real GL error result in upload elision. */
    public static final String UPLOAD_ELISION_ERROR_PROPERTY = "turboism.upload-elision.error";

    /** Published {@code Predicate<Object>} slot entering a render sort-batch camera scope. */
    public static final String SORT_BATCH_BEGIN_PROPERTY = "turboism.matrix-scratch.sort-batch-begin";

    /** Published {@code Runnable} slot exiting a render sort-batch camera scope. */
    public static final String SORT_BATCH_END_PROPERTY = "turboism.matrix-scratch.sort-batch-end";

    /**
     * Sentinel return value telling the emitted deferred GL error checkpoint to run the real
     * {@code glGetError} inline. {@code glGetError} never returns a negative value.
     */
    public static final int DEFERRED_GL_ERROR_FALLBACK = Integer.MIN_VALUE;

    private static volatile boolean deferredGlErrorCheckEnabled = readDeferredGlErrorCheckEnabled();

    private OptimizationProperties() {}

    /**
     * Returns the cached deferred GL error check preference flag without querying
     * {@link System#getProperty(String)}.
     *
     * @return {@code true} when deferred GL error checking is enabled
     */
    public static boolean isDeferredGlErrorCheckEnabledCached() {
        return deferredGlErrorCheckEnabled;
    }

    /**
     * Re-evaluates {@link #DEFERRED_GL_ERROR_ENABLE_PROPERTY} (default {@code true}) and updates
     * the cached hot-path flag.
     *
     * @return updated deferred GL error check activation state
     */
    public static boolean refreshDeferredGlErrorCheckEnabled() {
        final boolean enabled = readDeferredGlErrorCheckEnabled();
        deferredGlErrorCheckEnabled = enabled;
        return enabled;
    }

    /**
     * Synchronizes the cached deferred GL error check flag from an authoritative preference
     * refresh without cross-sibling package imports.
     *
     * @param enabled updated deferred GL error check activation state
     */
    public static void updateDeferredGlErrorCheckEnabled(final boolean enabled) {
        deferredGlErrorCheckEnabled = enabled;
    }

    private static boolean readDeferredGlErrorCheckEnabled() {
        final String explicit = System.getProperty(DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        return explicit == null || Boolean.parseBoolean(explicit);
    }
}
