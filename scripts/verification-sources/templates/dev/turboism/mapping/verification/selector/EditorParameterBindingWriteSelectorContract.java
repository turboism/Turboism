package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive contracts for Editor parameter-binding authoring operations. */
public final class EditorParameterBindingWriteSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifier constant {@code ART_MESH_CAPABILITY_ID}. */
    public static final String ART_MESH_CAPABILITY_ID = "cubism.editor-model.art-mesh.parameter-bindings.write";
    /** Capability identifier constant {@code WARP_CAPABILITY_ID}. */
    public static final String WARP_CAPABILITY_ID = "cubism.editor-model.warp-deformer.parameter-bindings.write";
    /** Capability identifier constant {@code ROTATION_CAPABILITY_ID}. */
    public static final String ROTATION_CAPABILITY_ID =
            "cubism.editor-model.rotation-deformer.parameter-bindings.write";
    /** Additive capability for Cubism 5.0+ ArtPath parameter-binding authoring operations. */
    public static final String ART_PATH_CAPABILITY_ID = "cubism.editor-model.art-path.parameter-bindings.write";
    /** Capability ID for Glue parameter-binding writes. */
    public static final String GLUE_CAPABILITY_ID = "cubism.editor-model.glue.parameter-bindings.write";

    /** Recovery primitive additionally required inside a root transaction. */
    public static final Set<String> TRANSACTION_REQUIRED_ALIASES = Set.of("cubism.editor-model.undo.execute-undo");

    /** Exact selectors shared by all ordinary parameter-binding writes. */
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
            "cubism.editor-model.parameter-controllable-source.handler",
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.add-key",
            "cubism.editor-model.keyform-grid.remove-key",
            "cubism.editor-model.keyform-grid.remove-all-key",
            "cubism.editor-model.keyform-grid.rearrange-keys",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.complete-pack.update-parameter",
            "cubism.editor-model.complete-pack.update-part-palette",
            "cubism.editor-model.complete-pack.update-deformer-palette",
            "cubism.editor-model.complete-pack.repaint-canvas");

    private EditorParameterBindingWriteSelectorContract() {}
}
