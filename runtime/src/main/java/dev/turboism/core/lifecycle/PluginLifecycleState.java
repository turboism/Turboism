package dev.turboism.core.lifecycle;

/**
 * Where a plugin currently sits in the runtime lifecycle.
 *
 * <p>The first group is the normal progression from discovery through
 * {@code ENABLED} and back out via disable, shutdown, and unload. The second
 * group are terminal failure states, each naming the step that failed; a plugin
 * in one of them is not active.</p>
 */
public enum PluginLifecycleState {
    /** Discovered. */
    DISCOVERED,
    /** Resolved. */
    RESOLVED,
    /** Classloader created. */
    CLASSLOADER_CREATED,
    /** Constructed. */
    CONSTRUCTED,
    /** Loaded. */
    LOADED,
    /** Enabled. */
    ENABLED,
    /** Disabled. */
    DISABLED,
    /** Shutdown. */
    SHUTDOWN,
    /** Unloaded. */
    UNLOADED,

    /** Invalid descriptor. */
    INVALID_DESCRIPTOR,
    /** Dependency failed. */
    DEPENDENCY_FAILED,
    /** Permission denied. */
    PERMISSION_DENIED,
    /** Classloader failed. */
    CLASSLOADER_FAILED,
    /** Load failed. */
    LOAD_FAILED,
    /** Enable failed. */
    ENABLE_FAILED,
    /** Disable failed. */
    DISABLE_FAILED,
    /** Shutdown failed. */
    SHUTDOWN_FAILED
}
