package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact read selectors required for one detached stored Glue authoring snapshot. */
public final class EditorGlueAuthoringReadSelectorContract {

    /** Adapter slice ID shared with Editor object read contracts. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;
    /** Capability IDs required to read a detached stored Glue authoring snapshot. */
    public static final Set<String> CAPABILITY_IDS = Set.of(
            "cubism.editor-model.objects.read",
            "cubism.editor-model.parameter-bindings.read",
            "cubism.editor-model.read",
            "cubism.editor-history.semantic-read");
    /** Exact read selectors required for a detached stored Glue authoring snapshot. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.guid",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.glue-source.target-art-mesh-a",
            "cubism.editor-model.glue-source.target-art-mesh-b",
            "cubism.editor-model.glue-source.weights",
            "cubism.editor-model.glue-source.bind-vertex-uids",
            "cubism.editor-model.glue-source.keyforms",
            "cubism.editor-model.glue-form.intensity",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.keys",
            "cubism.editor-model.keyform-binding.parameter-guid",
            "cubism.editor-model.keyform-binding.parameter-id",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.default",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-history.semantic.keyform-binding.parameter",
            "cubism.editor-history.semantic.form.guid",
            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
            "cubism.editor-history.semantic.keyform-on-grid.access-key",
            "cubism.editor-history.semantic.keyform-access-key.coordinates",
            "cubism.editor-history.semantic.key-on-parameter.binding",
            "cubism.editor-history.semantic.key-on-parameter.value");

    private EditorGlueAuthoringReadSelectorContract() {}
}
