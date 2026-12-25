package dev.turboism.adapter.cubism.optimization;

/**
 * Shared system-property slot keys and sentinel constants exchanged across isolated Cubism
 * optimization sub-packages.
 */
public final class OptimizationPropertyKeys {

    /** Shared preference property gating edit-mode acceleration features. */
    public static final String EDIT_DRAG_ENABLE_PROPERTY = "turboism.optimization.warpDeformEditAcceleration";

    /** Slot for the {@link java.util.concurrent.atomic.AtomicBoolean} skipped-frame signal. */
    public static final String MODEL_UPDATE_SKIPPED_FRAME_PROPERTY = "turboism.model-update-skip.frame-skipped";

    /** Slot for the monotonic {@link java.util.concurrent.atomic.AtomicLong} skipped-frame epoch. */
    public static final String MODEL_UPDATE_SKIPPED_FRAME_EPOCH_PROPERTY =
            "turboism.model-update-skip.frame-skipped-epoch";

    /** Typed {@code (Object)long} render-scope entry callback. */
    public static final String GL_FRAME_BEGIN_PROPERTY = "turboism.uniform-location.begin";

    /** Typed {@code (long)void} render-scope completion callback. */
    public static final String GL_FRAME_END_PROPERTY = "turboism.uniform-location.end";

    /** Typed {@code (Object,String,boolean)int} deferred error-check checkpoint. */
    public static final String GL_DEFER_QUERY_PROPERTY = "turboism.deferred-error.query";

    /** Return value instructing the emitted checkpoint to run inline {@code glGetError}. */
    public static final int GL_DEFERRED_FALLBACK = Integer.MIN_VALUE;

    /** Typed {@code ()Object} frame-exit report consult returning any armed throwable. */
    public static final String GL_DEFER_REPORT_PROPERTY = "turboism.deferred-error.report";

    /** Published {@link java.util.concurrent.atomic.AtomicReference} guarding inline deferred fast paths. */
    public static final String GL_DEFER_ACTIVE_PROPERTY = "turboism.deferred-error.active";

    /** Loader-neutral supplier of uniform-location / deferred-error scalar diagnostics. */
    public static final String GL_UNIFORM_STATS_PROPERTY = "turboism.uniform-location.stats";

    /** Slot for the {@link Runnable} upload-elision buffer-lifecycle clear notification. */
    public static final String UPLOAD_ELISION_LIFECYCLE_PROPERTY = "turboism.upload-elision.lifecycle";

    /** Slot for the {@link java.util.function.BiConsumer} observing real host GL error results. */
    public static final String UPLOAD_ELISION_ERROR_PROPERTY = "turboism.upload-elision.error";

    private OptimizationPropertyKeys() {}
}
