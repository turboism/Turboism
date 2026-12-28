package dev.turboism.core.runtime.work;

/**
 * How a unit of plugin work ended, or why it was never admitted.
 *
 * <p>{@code REJECTED_BACKPRESSURE}, {@code REJECTED_CIRCUIT_OPEN}, {@code POLICY_REJECTED} and
 * {@code RUNTIME_UNAVAILABLE} are admission refusals: the work never ran. {@code FAILED} and
 * {@code TIMED_OUT} mean it ran and did not finish cleanly. {@code CANCELED} means it was
 * admitted but settled without running — a queued item dropped by cancellation or shutdown.
 */
public enum PluginWorkStatus {
    /** Succeeded. */
    SUCCEEDED,
    /** Failed. */
    FAILED,
    /** Timed out. */
    TIMED_OUT,
    /** Canceled. */
    CANCELED,
    /** Rejected backpressure. */
    REJECTED_BACKPRESSURE,
    /** Rejected circuit open. */
    REJECTED_CIRCUIT_OPEN,
    /** Policy rejected. */
    POLICY_REJECTED,
    /** Runtime unavailable. */
    RUNTIME_UNAVAILABLE
}
