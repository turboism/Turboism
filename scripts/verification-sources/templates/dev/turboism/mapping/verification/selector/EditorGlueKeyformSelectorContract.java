package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact-version Cubism 5.0+ primitives for non-default stored Glue keyform intensity edits. */
public final class EditorGlueKeyformSelectorContract {
    /** Adapter slice identifier owning the Glue keyform write selectors. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;

    /** Capability identifier required for Glue keyform write admission. */
    public static final String CAPABILITY_ID = EditorGlueInspectorSelectorContract.CAPABILITY_ID;

    /** Selector aliases required for non-default stored Glue keyform intensity writes. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.glue-source.keyforms",
            "cubism.editor-model.glue-form.intensity",
            "cubism.editor-model.glue-form.set-intensity",
            "cubism.editor-model.parameter-controllable-source.handler",
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.complete-pack.update-part-palette",
            "cubism.editor-model.complete-pack.update-deformer-palette",
            "cubism.editor-model.complete-pack.repaint-canvas");

    private EditorGlueKeyformSelectorContract() {}
}
