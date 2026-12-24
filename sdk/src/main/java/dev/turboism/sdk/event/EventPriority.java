package dev.turboism.sdk.event;

/**
 * Stable subscriber ordering bands, from earliest to latest admission into each
 * subscriber owner's delivery lane. Priorities order callbacks deterministically
 * within one publication snapshot; they do not serialize asynchronous callbacks
 * owned by different plugins.
 */
public enum EventPriority {
    /** Highest option. */
    HIGHEST,
    /** High option. */
    HIGH,
    /** Normal option. */
    NORMAL,
    /** Low option. */
    LOW,
    /** Lowest option. */
    LOWEST
}
