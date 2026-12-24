package dev.turboism.adapter.cubism.optimization.export;

/**
 * Event-driven mutation epoch contract implemented by instrumented list types.
 *
 * <p>Implementations increment an instance-local integer epoch on every mutating operation
 * (including index-preserving writes such as {@link java.util.List#set(int, Object)} and
 * {@link java.util.Collections#swap(java.util.List, int, int)}) so export caches can validate
 * unchanged source lists in {@code O(1)} time without scanning elements, timers, or polling.</p>
 */
public interface MutationEpochTracked {

    /**
     * Returns the current event-driven mutation epoch counter for this list.
     *
     * @return current mutation epoch value
     */
    int turboism$mutationEpoch();

    /**
     * Returns whether every mutation to this list is guaranteed to advance
     * {@link #turboism$mutationEpoch()}.
     *
     * <p>Returns {@code false} if an untracked mutable view (such as {@link java.util.List#subList})
     * has escaped, instructing callers to fail closed to full-list validation.</p>
     *
     * @return {@code true} when {@code O(1)} epoch validation is sound; {@code false} otherwise
     */
    default boolean turboism$isMutationEpochTracked() {
        return true;
    }
}
