package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for Editor parameter-binding snapshots. */
public final class EditorParameterBindingReadSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-bindings.read";

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.class",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.class",
            "cubism.editor-model.keyform-binding.parameter-id",
            "cubism.editor-model.keyform-binding.keys",
            "cubism.editor-model.id.value");

    private EditorParameterBindingReadSelectorContract() {}
}
