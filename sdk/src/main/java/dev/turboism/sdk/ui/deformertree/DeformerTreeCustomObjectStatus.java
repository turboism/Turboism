package dev.turboism.sdk.ui.deformertree;

/**
 * Visual health state displayed for a custom object inside the Cubism Deformer tree.
 */
public enum DeformerTreeCustomObjectStatus {

    /** Indicates normal active operation. */
    ACTIVE,

    /** Indicates user-paused or muted behavior. */
    PAUSED,

    /** Indicates a recoverable mismatch or partial binding warning. */
    WARNING,

    /** Indicates a broken reference or error state requiring attention. */
    ERROR
}
