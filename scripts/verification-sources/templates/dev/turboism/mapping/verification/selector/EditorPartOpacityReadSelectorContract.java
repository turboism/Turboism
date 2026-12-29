package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Part evaluation-opacity reads on the host whose
 * {@link #CUBISM_VERSION} declares the bound version; the newer reviewed artifact authorizes
 * authoring writes through {@link EditorPartOpacitySelectorContract} instead.
 */
public final class EditorPartOpacityReadSelectorContract {

    /** Verification contract constant {@code CUBISM_VERSION}. */
    public static final String CUBISM_VERSION = "${record:cubism-5.2.03-editor-model.json:cubismVersion}";
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.part-opacity.read";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.model.parts",
            "cubism.editor-model.part.class",
            "cubism.editor-model.part.parts-opacity",
            "cubism.editor-model.part.source",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.parent",
            "cubism.editor-model.part-id.class",
            "cubism.editor-model.part-id.value");

    private EditorPartOpacityReadSelectorContract() {}
}
