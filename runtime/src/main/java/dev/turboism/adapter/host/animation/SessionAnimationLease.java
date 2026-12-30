package dev.turboism.adapter.host.animation;

import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.function.Supplier;

/**
 * Generation-scoped lease bridging {@code dev.turboism.adapter.host} session guards to animation
 * timeline wrappers without exposing host internals across sub-packages.
 */
public interface SessionAnimationLease {

    /**
     * Executes a guarded read or value-returning operation under this lease's generation.
     *
     * @param <T> result type
     * @param action delegated operation
     * @return result produced by {@code action}
     */
    <T> T guarded(Supplier<T> action);

    /**
     * Executes a guarded void operation under this lease's generation.
     *
     * @param action delegated operation
     */
    void guardedVoid(Runnable action);

    /**
     * Returns whether {@code other} belongs to the same host access instance and generation.
     *
     * @param other candidate lease to compare
     * @return {@code true} if both leases belong to the same host and generation
     */
    boolean matches(SessionAnimationLease other);

    /**
     * Creates the standard stale-reference exception for expired or foreign session handles.
     *
     * @return stale-session {@link IllegalStateException}
     */
    IllegalStateException staleFailure();

    /**
     * Wraps a track-scoped {@link ParameterControllers} handle under this lease.
     *
     * @param controllers underlying controllers delegate
     * @return session-guarded controllers wrapper
     */
    ParameterControllers wrapParameterControllers(ParameterControllers controllers);
}
