package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for non-dialog programmatic MotionSync baking
 * on Cubism Editor 5.0.00+.
 */
public final class EditorMotionSyncBakeSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize non-dialog MotionSync baking. */
    public static final String CAPABILITY_ID = "cubism.editor-model.motion-sync.bake";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.motion-sync-setting-source-set",
            "cubism.editor-model.motion-sync-set.sources",
            "cubism.editor-model.motion-sync-source.id",
            "cubism.editor-model.motion-sync-source.post-proc-setting",
            "cubism.editor-model.motion-sync-source.mapping",
            "cubism.editor-model.motion-sync-source.check-ready-for-analyze",
            "cubism.editor-model.id.value",
            "cubism.editor-model.motion-sync-post-proc.sample-rate",
            "cubism.editor-model.motion-sync-mapping.cubism-parameters",
            "cubism.editor-model.motion-sync-cubism-param.parameter-id",
            "cubism.editor-model.motion-sync-bake-setting.create",
            "cubism.editor-model.motion-sync-bake-setting.set-making-curve",
            "cubism.editor-model.motion-sync-bake-setting.set-adjust-tracks-len",
            "cubism.editor-model.motion-sync-bake-setting.set-audio-level-limit",
            "cubism.editor-model.motion-sync-bake-setting.set-mic-input",
            "cubism.editor-model.motion-sync-bake-setting.set-audio-level-effect-ratio",
            "cubism.editor-model.motion-sync-cri-analyzer.create",
            "cubism.editor-model.motion-sync-cri-analyzer.analyze",
            "cubism.editor-model.motion-sync-cri-analyzer.initial-params",
            "cubism.editor-model.motion-sync-cri-analyzer.step-frame",
            "cubism.editor-model.motion-sync-resampler.instance",
            "cubism.editor-model.motion-sync-resampler.resample",
            "cubism.editor-model.attr-f.value-data",
            "cubism.editor-model.attr-f.set-value-data",
            "cubism.editor-model.mutable-sequence.class",
            "cubism.editor-model.mutable-sequence.companion",
            "cubism.editor-model.mutable-sequence.optimize-curve",
            "cubism.editor-model.mutable-sequence.simplify-curve",
            "cubism.editor-model.mutable-sequence.force-update",
            "cubism.editor-model.scene-source.movie-info",
            "cubism.editor-model.movie-info.duration",
            "cubism.editor-model.movie-info.set-duration",
            "cubism.editor-model.movie-info.workspace-start",
            "cubism.editor-model.movie-info.set-workspace-start",
            "cubism.editor-model.movie-info.workspace-end",
            "cubism.editor-model.movie-info.set-workspace-end");

    private EditorMotionSyncBakeSelectorContract() {}
}
