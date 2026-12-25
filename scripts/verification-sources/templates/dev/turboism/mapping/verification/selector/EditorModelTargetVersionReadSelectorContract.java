package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for reading Cubism Editor's model target SDK version. */
public final class EditorModelTargetVersionReadSelectorContract {

    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    public static final String CAPABILITY_ID = "cubism.editor-model.target-version.read";
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.target-version",
            "cubism.editor-model.target-version.number",
            "cubism.editor-model.target-version.values");

    private EditorModelTargetVersionReadSelectorContract() {}
}
