package dev.turboism.sdk.ui.partstree;

/**
 * Visual health state displayed for a custom object inside the Cubism Parts tree.
 */
public enum PartsTreeCustomObjectStatus {

    /** Indicates normal active operation. */
    ACTIVE,

    /** Indicates user-paused or muted behavior. */
    PAUSED,

    /** Indicates a recoverable mismatch or partial binding warning. */
    WARNING,

    /** Indicates a broken reference or error state requiring attention. */
    ERROR
}
