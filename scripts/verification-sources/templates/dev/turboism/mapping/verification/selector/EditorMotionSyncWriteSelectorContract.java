package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for undoable replacement of MotionSync settings
 * ({@code CMotionSyncSettingSourceSet}) on Cubism Editor 5.1.00+.
 */
public final class EditorMotionSyncWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize writing MotionSync settings. */
    public static final String CAPABILITY_ID = "cubism.editor-model.motion-sync.write";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.last-active-view",
            "cubism.editor-model.view.complete-pack",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.motion-sync-setting-source-set",
            "cubism.editor-model.motion-sync-set.class",
            "cubism.editor-model.motion-sync-set.sources",
            "cubism.editor-model.motion-sync-set.add-or-update-item",
            "cubism.editor-model.motion-sync-set.remove-all",
            "cubism.editor-model.motion-sync-set.update-last-modified-state",
            "cubism.editor-model.motion-sync-source.class",
            "cubism.editor-model.motion-sync-source.create",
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

    private EditorMotionSyncWriteSelectorContract() {}
}
