package dev.turboism.adapter.cubism.editor.transaction;

/** Coalesced Editor refresh or persistence work requested by changed authoring contributions. */
public enum EditorRefreshRequirement {
    /** Run native {@code CModelSource.setup()} and {@code verify} before instance evaluation. */
    MODEL_SETUP_AND_VERIFY,
    /** Re-evaluate model instances once after all changed writes. */
    MODEL_INSTANCES,
    /**
     * Refresh the native parameter palette. The palette's operation view
     * ({@code cubism.editor-model.parameter-operation.refresh}) is not part of this requirement: many
     * verified fixtures bind the palette but not that view, so the families that need it refresh it
     * themselves after the write (design C2 §7 Q3).
     */
    PARAMETER_PALETTE,
    /** Rebuild the parameter tree after structural or folder changes. */
    PARAMETER_STRUCTURE,
    /** Rebuild the project palette after model images or atlases change. */
    PROJECT_PALETTE,
    /** Refresh the native part palette. */
    PART_PALETTE,
    /** Refresh the native deformer palette. */
    DEFORMER_PALETTE,
    /** Refresh the active Inspector projection. */
    INSPECTOR,
    /** Repaint the model canvas. */
    CANVAS,
    /** Mark the active modeling document dirty once. */
    MARK_DIRTY
}
