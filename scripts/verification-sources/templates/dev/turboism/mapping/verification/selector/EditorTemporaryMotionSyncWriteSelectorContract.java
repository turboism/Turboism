package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for undoable track-level temporary MotionSync writes
 * ({@code CTemporaryMotionSyncSettingMap}) inside {@code ACEditMode} transactions on
 * Cubism Editor 5.0.00+.
 */
public final class EditorTemporaryMotionSyncWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize writing track-level temporary MotionSync state. */
    public static final String CAPABILITY_ID = "cubism.editor-model.temp-motion-sync.write";

    /** Verified selector aliases newly contributed by this contract for temporary MotionSync writes. */
    public static final Set<String> RECORD_ALIASES = Set.of(
            "cubism.editor-model.temp-motion-sync-map.load-sources",
            "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id",
            "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources",
            "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo");

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.scene-source.temporary-motion-sync-setting-map",
            "cubism.editor-model.temp-motion-sync-map.class",
            "cubism.editor-model.temp-motion-sync-map.accessible-source",
            "cubism.editor-model.temp-motion-sync-map.referred-sources",
            "cubism.editor-model.temp-motion-sync-map.current-temporary-setting",
            "cubism.editor-model.temp-motion-sync-map.is-temporary",
            "cubism.editor-model.temp-motion-sync-map.load-sources",
            "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id",
            "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources",
            "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.animation-file-content.class",
            "cubism.editor-model.animation-file-content.scene-docs",
            "cubism.editor-model.scene-document.class",
            "cubism.editor-model.scene-document.scene-source",
            "cubism.editor-model.scene-document.current-edit-mode",
            "cubism.editor-model.scene-document.complete-pack",
            "cubism.editor-model.scene-document.update-modified",
            "cubism.editor-model.edit-mode-base.begin",
            "cubism.editor-model.edit-mode-base.end",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo.group-undo",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.complete-pack.update-project",
            "cubism.editor-model.complete-pack.repaint-canvas",
            "cubism.editor-model.id.value",
            "cubism.editor-model.motion-sync-set.class",
            "cubism.editor-model.motion-sync-set.sources",
            "cubism.editor-model.motion-sync-source.class",
            "cubism.editor-model.motion-sync-source.create",
            "cubism.editor-model.motion-sync-source.id",
            "cubism.editor-model.motion-sync-source.set-name",
            "cubism.editor-model.motion-sync-id.create",
            "cubism.editor-model.motion-sync-post-proc.create",
            "cubism.editor-model.motion-sync-post-proc.set-blend-percentage",
            "cubism.editor-model.motion-sync-post-proc.set-smooth-amount",
            "cubism.editor-model.motion-sync-post-proc.set-sample-rate",
            "cubism.editor-model.motion-sync-mapping.create",
            "cubism.editor-model.motion-sync-mapping.set-use-case",
            "cubism.editor-model.motion-sync-mapping.cubism-parameters",
            "cubism.editor-model.motion-sync-mapping.audio-parameters",
            "cubism.editor-model.motion-sync-mapping.mapping-map",
            "cubism.editor-model.motion-sync-sync-type.cri",
            "cubism.editor-model.motion-sync-use-case.mouth",
            "cubism.editor-model.motion-sync-use-case.common",
            "cubism.editor-model.motion-sync-setting-type.shape",
            "cubism.editor-model.motion-sync-setting-type.influency",
            "cubism.editor-model.motion-sync-cubism-param.create",
            "cubism.editor-model.motion-sync-audio-param.create",
            "cubism.editor-model.motion-sync-mapping-item.create",
            "cubism.editor-model.motion-sync-mapping-item.set-type",
            "cubism.editor-model.motion-sync-mapping-item.details",
            "cubism.editor-model.motion-sync-shape-detail.create",
            "cubism.editor-model.motion-sync-influency-detail.create");

    private EditorTemporaryMotionSyncWriteSelectorContract() {}
}
