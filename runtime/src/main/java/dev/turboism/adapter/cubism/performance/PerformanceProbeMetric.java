package dev.turboism.adapter.cubism.performance;

/**
 * The Cubism render-path phases the probe times, each with its own sampling rate.
 *
 * <p>Hot inner phases are sampled rather than measured on every call - traversal every
 * 16th call and renderer dispatch every 64th - so the probe own cost stays small on
 * the render thread; the outer phases are timed on every call. Ordinals are the wire
 * ids the woven bytecode passes, so reordering constants changes instrumented code.</p>
 */
public enum PerformanceProbeMetric {
    RENDER_SCENE(1),
    MODELING_PRE_RENDER_UPDATE(1),
    RENDER_SYSTEM(1),
    SCENE_TRAVERSAL(16),
    RENDERER_DISPATCH(64),
    UPDATE_MODEL_INSTANCES(1),
    REINIT_MODEL_INSTANCE_EXE(1),
    IMAGE_DECODE(1),
    PNG_ENCODE(1),
    IMAGE_ARCHIVE(1),
    ATLAS_REBUILD(1),
    TEXTURE_REDRAW(1),
    /** Core workflow: opening a model project document. */
    WORKFLOW_OPEN_MODEL(1, "openModelProject"),
    /** Core workflow: exporting Cubism runtime files. */
    WORKFLOW_EXPORT_RUNTIME(1, "exportRuntimeFiles"),
    /** Core workflow: opening the texture atlas editor. */
    WORKFLOW_OPEN_TEXTURE_ATLAS(1, "openTextureAtlas"),
    /** Core workflow: baking animation keyframes/curves. */
    WORKFLOW_ANIMATION_BAKING(1, "animationBaking");

    private static final PerformanceProbeMetric[] ALL = values();

    private final int sampleEvery;
    private final String coreWorkflowKey;

    PerformanceProbeMetric(final int sampleEvery) {
        this(sampleEvery, null);
    }

    PerformanceProbeMetric(final int sampleEvery, final String coreWorkflowKey) {
        this.sampleEvery = sampleEvery;
        this.coreWorkflowKey = coreWorkflowKey;
    }

    int sampleEvery() {
        return sampleEvery;
    }

    int id() {
        return ordinal();
    }

    /**
     * @return {@code true} when this metric measures one of the four core Cubism Editor workflows
     */
    public boolean isCoreWorkflow() {
        return coreWorkflowKey != null;
    }

    /**
     * @return canonical JSON workflow key (e.g. {@code "openModelProject"}) for core workflow
     *     metrics, or {@code null} for non-workflow metrics
     */
    public String coreWorkflowKey() {
        return coreWorkflowKey;
    }

    /**
     * @return a single-bit mask identifying this metric ({@code 1L << ordinal}), for
     *     packing a set of metrics into one long
     */
    public long mask() {
        return 1L << id();
    }

    static PerformanceProbeMetric byId(final int id) {
        return ALL[id];
    }
}
