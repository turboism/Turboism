package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for undoable replacement of Eye Blink and Lip Sync parameter
 * groups ({@code CEffectParameterGroups}) on Cubism Editor 5.0.00+.
 */
public final class EditorEffectParameterGroupsWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize writing Eye Blink and Lip Sync parameter groups. */
    public static final String CAPABILITY_ID = "cubism.editor-model.effect-parameter-groups.write";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.last-active-view",
            "cubism.editor-model.view.complete-pack",
            "cubism.editor-model.model-source.model-info",
            "cubism.editor-model.model-info.class",
            "cubism.editor-model.model-info.effect-parameter-groups",
            "cubism.editor-model.effect-parameter-groups.class",
            "cubism.editor-model.effect-parameter-groups.get-group",
            "cubism.editor-model.effect-parameter-groups.add-all",
            "cubism.editor-model.effect-parameter-groups.clear",
            "cubism.editor-model.effect-parameter-groups.update",
            "cubism.editor-model.effect-parameter-type.class",
            "cubism.editor-model.effect-parameter-type.eye-blink",
            "cubism.editor-model.effect-parameter-type.lipsync",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class");

    private EditorEffectParameterGroupsWriteSelectorContract() {}
}
