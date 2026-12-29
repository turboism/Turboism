package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for switching Cubism Editor's model target SDK version. */
public final class EditorModelTargetVersionWriteSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.target-version.write";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.app-controller.current-view",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.app-controller.main-frame",
            "cubism.editor-model.app-controller.art-path-enable-check",
            "cubism.editor-model.complete-pack.update-inspector",
            "cubism.editor-model.main-frame.view-context-changed",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.mark-dirty",
            "cubism.editor-model.model-source.target-version",
            "cubism.editor-model.model-source.set-target-version",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.target-version.number",
            "cubism.editor-model.target-version.values");

    private EditorModelTargetVersionWriteSelectorContract() {}
}
