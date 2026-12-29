package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for reading the Editor parameter-group hierarchy. */
public final class EditorParameterGroupsReadSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-groups.read";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.root-parameter-group",
            "cubism.editor-model.parameter-group.class",
            "cubism.editor-model.parameter-group.id",
            "cubism.editor-model.parameter-group.name",
            "cubism.editor-model.parameter-group.parent",
            "cubism.editor-model.parameter-group.children",
            "cubism.editor-model.parameter-source.class",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.id.value");

    /** Optional verified host selector for parameter-group description reads. */
    public static final Set<String> OPTIONAL_ALIASES = Set.of("cubism.editor-model.parameter-group.description");

    private EditorParameterGroupsReadSelectorContract() {}
}
