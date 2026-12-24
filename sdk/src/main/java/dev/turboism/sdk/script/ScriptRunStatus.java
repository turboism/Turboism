package dev.turboism.sdk.script;

/** Terminal state of a submitted script execution. */
public enum ScriptRunStatus {
    /** Succeeded option. */
    SUCCEEDED,
    /** Failed option. */
    FAILED,
    /** Cancelled option. */
    CANCELLED,
    /** Rejected option. */
    REJECTED,
    /** Timed out option. */
    TIMED_OUT
}
