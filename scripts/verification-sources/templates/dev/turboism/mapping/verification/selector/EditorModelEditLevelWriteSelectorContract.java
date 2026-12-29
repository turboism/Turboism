package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for switching Cubism Editor's model edit level. */
public final class EditorModelEditLevelWriteSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.edit-level.write";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES =
            Set.of("cubism.editor-model.app-controller.instance", "cubism.editor-model.app-controller.set-edit-level");

    private EditorModelEditLevelWriteSelectorContract() {}
}
