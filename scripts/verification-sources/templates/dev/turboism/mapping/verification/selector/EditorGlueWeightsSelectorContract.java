package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism Glue vertex-binding and per-vertex
 * A/B weight reads and writes. Bytecode-verified across reviewed Cubism Editor
 * 5.0.00 through 5.3.05 host JARs on {@code CGlueSource}, {@code GEditableMesh2},
 * and {@code MPoint2}.
 */
public final class EditorGlueWeightsSelectorContract {

    /** Adapter slice ID shared with Glue inspector contracts. */
    public static final String ADAPTER_SLICE_ID = EditorGlueInspectorSelectorContract.ADAPTER_SLICE_ID;
    /** Capability ID for Glue vertex-binding and per-vertex weight writes. */
    public static final String CAPABILITY_ID = "cubism.editor-model.glue-weights.write";

    /** Exact read selectors required to decode Glue vertex bindings and per-vertex weights. */
    public static final Set<String> READ_ALIASES = Set.of(
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.glue-source.weights",
            "cubism.editor-model.glue-source.bind-vertex-uids",
            "cubism.editor-model.glue-source.cached-bind-vertex-indices",
            "cubism.editor-model.glue-source.target-art-mesh-a",
            "cubism.editor-model.glue-source.target-art-mesh-b",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.editable-mesh-extension.class",
            "cubism.editor-model.editable-mesh-extension.mesh",
            "cubism.editor-model.editable-mesh.points",
            "cubism.editor-model.editable-mesh-point.uid");

    /** Exact selectors required to write Glue vertex bindings and per-vertex weights inside Undo. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.mark-dirty",
            "cubism.editor-model.edit-mode.begin",
            "cubism.editor-model.edit-mode.end",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.all-glues",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.glue-source.weights",
            "cubism.editor-model.glue-source.set-weights",
            "cubism.editor-model.glue-source.bind-vertex-uids",
            "cubism.editor-model.glue-source.set-bind-vertex-uids",
            "cubism.editor-model.glue-source.cached-bind-vertex-indices",
            "cubism.editor-model.glue-source.set-updated",
            "cubism.editor-model.glue-source.target-art-mesh-a",
            "cubism.editor-model.glue-source.target-art-mesh-b",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.parameter-controllable-source.handler",
            "cubism.editor-model.parameter-controllable-handler.class",
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.editable-mesh-extension.class",
            "cubism.editor-model.editable-mesh-extension.mesh",
            "cubism.editor-model.editable-mesh.points",
            "cubism.editor-model.editable-mesh-point.uid",
            "cubism.editor-model.complete-pack.update-part-palette",
            "cubism.editor-model.complete-pack.update-deformer-palette",
            "cubism.editor-model.complete-pack.repaint-canvas");

    private EditorGlueWeightsSelectorContract() {}
}
