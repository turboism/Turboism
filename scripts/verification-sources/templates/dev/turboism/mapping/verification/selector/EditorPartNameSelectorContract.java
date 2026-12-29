package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for Editor Part display-name reads. */
public final class EditorPartNameSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.part-name.read";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.model.parts",
            "cubism.editor-model.part.class",
            "cubism.editor-model.part.source",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.local-name",
            "cubism.editor-model.part-id.value");

    /** Capability identifier constant {@code WRITE_CAPABILITY_ID}. */
    public static final String WRITE_CAPABILITY_ID = "cubism.editor-model.part-name.write";
    /** Required selector aliases for {@code WRITE_REQUIRED_ALIASES}. */
    public static final Set<String> WRITE_REQUIRED_ALIASES = Set.of(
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
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.model-source.update-visible-lock-hierarchy",
            "cubism.editor-model.model.parts",
            "cubism.editor-model.part.class",
            "cubism.editor-model.part.source",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.local-name",
            "cubism.editor-model.part-source.set-local-name",
            "cubism.editor-model.part-source.create-undo-for-basic-settings",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.complete-pack.update-part-palette",
            "cubism.editor-model.complete-pack.repaint-canvas");

    private EditorPartNameSelectorContract() {}
}
