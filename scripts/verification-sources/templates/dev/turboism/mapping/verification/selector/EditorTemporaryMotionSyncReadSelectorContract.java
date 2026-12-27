package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for reading scene/track-level temporary MotionSync settings
 * ({@code CSceneSource#getTemporaryMotionSyncSettingMap} and {@code CTemporaryMotionSyncSettingMap})
 * on Cubism Editor 5.0.00+.
 */
public final class EditorTemporaryMotionSyncReadSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize reading track-level temporary MotionSync state. */
    public static final String CAPABILITY_ID = "cubism.editor-model.temp-motion-sync.read";

    /** Verified selector aliases newly contributed by this contract for temporary MotionSync reads. */
    public static final Set<String> RECORD_ALIASES = Set.of(
            "cubism.editor-model.scene-source.temporary-motion-sync-setting-map",
            "cubism.editor-model.temp-motion-sync-map.class",
            "cubism.editor-model.temp-motion-sync-map.accessible-source",
            "cubism.editor-model.temp-motion-sync-map.referred-sources",
            "cubism.editor-model.temp-motion-sync-map.current-temporary-setting",
            "cubism.editor-model.temp-motion-sync-map.is-temporary");

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.scene-source.temporary-motion-sync-setting-map",
            "cubism.editor-model.temp-motion-sync-map.class",
            "cubism.editor-model.temp-motion-sync-map.accessible-source",
            "cubism.editor-model.temp-motion-sync-map.referred-sources",
            "cubism.editor-model.temp-motion-sync-map.current-temporary-setting",
            "cubism.editor-model.temp-motion-sync-map.is-temporary",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.motion-sync-set.class",
            "cubism.editor-model.motion-sync-set.sources",
            "cubism.editor-model.motion-sync-source.class",
            "cubism.editor-model.motion-sync-source.id",
            "cubism.editor-model.motion-sync-source.name",
            "cubism.editor-model.motion-sync-source.post-proc-setting",
            "cubism.editor-model.motion-sync-source.mapping",
            "cubism.editor-model.motion-sync-source.check-ready-for-analyze",
            "cubism.editor-model.id.value",
            "cubism.editor-model.motion-sync-post-proc.blend-percentage",
            "cubism.editor-model.motion-sync-post-proc.smooth-amount",
            "cubism.editor-model.motion-sync-post-proc.sample-rate",
            "cubism.editor-model.motion-sync-mapping.sync-type",
            "cubism.editor-model.motion-sync-mapping.use-case",
            "cubism.editor-model.motion-sync-mapping.cubism-parameters",
            "cubism.editor-model.motion-sync-mapping.audio-parameters",
            "cubism.editor-model.motion-sync-mapping.mapping-map",
            "cubism.editor-model.motion-sync-sync-type.cri",
            "cubism.editor-model.motion-sync-use-case.mouth",
            "cubism.editor-model.motion-sync-use-case.common",
            "cubism.editor-model.motion-sync-setting-type.shape",
            "cubism.editor-model.motion-sync-setting-type.influency",
            "cubism.editor-model.motion-sync-cubism-param.parameter-id",
            "cubism.editor-model.motion-sync-cubism-param.name",
            "cubism.editor-model.motion-sync-cubism-param.min",
            "cubism.editor-model.motion-sync-cubism-param.max",
            "cubism.editor-model.motion-sync-cubism-param.damper",
            "cubism.editor-model.motion-sync-cubism-param.smooth",
            "cubism.editor-model.motion-sync-audio-param.audio-id",
            "cubism.editor-model.motion-sync-audio-param.name",
            "cubism.editor-model.motion-sync-audio-param.min",
            "cubism.editor-model.motion-sync-audio-param.max",
            "cubism.editor-model.motion-sync-audio-param.scale",
            "cubism.editor-model.motion-sync-audio-param.enabled",
            "cubism.editor-model.motion-sync-mapping-item.audio-id",
            "cubism.editor-model.motion-sync-mapping-item.type",
            "cubism.editor-model.motion-sync-mapping-item.details",
            "cubism.editor-model.motion-sync-detail.audio-id",
            "cubism.editor-model.motion-sync-shape-detail.class",
            "cubism.editor-model.motion-sync-shape-detail.target",
            "cubism.editor-model.motion-sync-influency-detail.class",
            "cubism.editor-model.motion-sync-influency-detail.influence",
            "cubism.editor-model.motion-sync-influency-detail.scale",
            "cubism.editor-model.motion-sync-influency-detail.reverse");

    private EditorTemporaryMotionSyncReadSelectorContract() {}
}
