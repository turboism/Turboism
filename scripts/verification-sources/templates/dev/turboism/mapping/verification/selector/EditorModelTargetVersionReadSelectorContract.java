package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for reading Cubism Editor's model target SDK version. */
public final class EditorModelTargetVersionReadSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.target-version.read";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.target-version",
            "cubism.editor-model.target-version.number",
            "cubism.editor-model.target-version.values");

    private EditorModelTargetVersionReadSelectorContract() {}
}
