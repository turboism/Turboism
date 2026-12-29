package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact public selector required to move the active document's native Undo cursor. */
public final class EditorHistoryMoveSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-history.move";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of("cubism.editor-history.manager.move-to");

    private EditorHistoryMoveSelectorContract() {}
}
