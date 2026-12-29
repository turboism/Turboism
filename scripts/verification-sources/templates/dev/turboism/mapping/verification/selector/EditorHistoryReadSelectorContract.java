package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact public selectors required for immutable native Undo-history snapshots. */
public final class EditorHistoryReadSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-history.read";
    /**
     * Verified {@code com.live2d.cubism.doc.IDocument} type alias used to admit non-Modeling
     * documents (Animation scene, GameData, Physics settings, LayeredImage) when present in the
     * active resolver.
     *
     * <p>Admitted by {@code EditorModelVerificationManifest} across all reviewed Cubism releases,
     * and deliberately kept outside {@link #REQUIRED_ALIASES} so synthetic test resolvers that only
     * bind {@code cubism.editor-model.modeling-document.class} continue to pass history read
     * authorization.</p>
     */
    public static final String DOCUMENT_CLASS_ALIAS = "cubism.editor-history.document.class";

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-history.document.undo-manager",
            "cubism.editor-history.manager.class",
            "cubism.editor-history.manager.entries",
            "cubism.editor-history.manager.position",
            "cubism.editor-history.manager.can-undo",
            "cubism.editor-history.manager.can-redo",
            "cubism.editor-history.entry.class",
            "cubism.editor-history.entry.presentation-name",
            "cubism.editor-history.entry.significant");

    private EditorHistoryReadSelectorContract() {}
}
