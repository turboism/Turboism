package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for non-dialog Auto Generation of Facial Motion
 * ({@code autoface}) authoring writes across Cubism 5.0.00 through 5.3.05.
 */
public final class EditorAutoFaceWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the Auto Facial Motion write verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize native Auto Facial Motion writes. */
    public static final String CAPABILITY_ID = "cubism.editor-model.auto-face.write";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.last-active-view",
            "cubism.editor-model.view.complete-pack",
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.model.all-deformers",
            "cubism.editor-model.deformer.source",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.deformer-source.guid",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.id.value",
            "cubism.editor-model.auto-face-deformer-slot.class",
            "cubism.editor-model.auto-face-deformer-slot.value-of",
            "cubism.editor-model.auto-face-deformer-creator.create",
            "cubism.editor-model.auto-face-deformer-creator.run",
            "cubism.editor-model.auto-face-motion-slot.class",
            "cubism.editor-model.auto-face-motion-slot.value-of",
            "cubism.editor-model.auto-face-motion-context.create",
            "cubism.editor-model.auto-face-motion-generator.create",
            "cubism.editor-model.auto-face-motion-generator.apply",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.parameter-id",
            "cubism.editor-model.keyform-binding.keys");

    private EditorAutoFaceWriteSelectorContract() {}
}
