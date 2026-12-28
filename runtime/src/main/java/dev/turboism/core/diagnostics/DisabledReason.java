package dev.turboism.core.diagnostics;

/**
 * Why the runtime refused to keep a plugin active.
 *
 * <p>Ordered roughly along the lifecycle: descriptor and dependency resolution
 * problems, then permission refusal, then classloading, loading, and enable
 * failures. {@code UNKNOWN} is the fallback when no more specific cause was
 * determined.</p>
 */
public enum DisabledReason {
    /** Invalid descriptor. */
    INVALID_DESCRIPTOR,
    /** Missing dependency. */
    MISSING_DEPENDENCY,
    /** Version mismatch. */
    VERSION_MISMATCH,
    /** Cyclic dependency. */
    CYCLIC_DEPENDENCY,
    /** Permission denied. */
    PERMISSION_DENIED,
    /** Classloader failed. */
    CLASSLOADER_FAILED,
    /** Load failed. */
    LOAD_FAILED,
    /** Enable failed. */
    ENABLE_FAILED,
    /** Unknown. */
    UNKNOWN
}
