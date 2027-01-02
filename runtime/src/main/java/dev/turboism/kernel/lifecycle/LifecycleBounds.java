package dev.turboism.kernel.lifecycle;

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable deadlines and worker bounds consumed by {@link PluginLifecycleLane},
 * {@link AdmittedGeneration}, and {@link RetainedPluginGenerations} without depending on
 * {@code dev.turboism.kernel.PluginLifecyclePolicy}.
 *
 * @param workerCount lane worker threads
 * @param queueCapacity bounded pending-task admission capacity
 * @param loadTimeout deadline for one plugin's load sequence
 * @param shellLoadTimeout deadline for runtime-owned shell admission
 * @param cleanupTimeout deadline for rollback cleanup of a failed load
 * @param closeTimeout deadline for one plugin's close sequence
 * @param eventQuiescenceTimeout bounded wait for admitted event callbacks to quiesce
 * @param retentionRetryInterval minimum delay between retained-generation cleanup retries
 */
public record LifecycleBounds(
        int workerCount,
        int queueCapacity,
        Duration loadTimeout,
        Duration shellLoadTimeout,
        Duration cleanupTimeout,
        Duration closeTimeout,
        Duration eventQuiescenceTimeout,
        Duration retentionRetryInterval) {

    /**
     * Validates that worker counts and timeouts are within legal bounds.
     *
     * @param workerCount lane worker threads
     * @param queueCapacity bounded pending-task admission capacity
     * @param loadTimeout deadline for one plugin's load sequence
     * @param shellLoadTimeout deadline for runtime-owned shell admission
     * @param cleanupTimeout deadline for rollback cleanup of a failed load
     * @param closeTimeout deadline for one plugin's close sequence
     * @param eventQuiescenceTimeout bounded wait for admitted event callbacks to quiesce
     * @param retentionRetryInterval minimum delay between retained-generation cleanup retries
     */
    public LifecycleBounds {
        if (workerCount < 1) {
            throw new IllegalArgumentException("workerCount must be positive");
        }
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be positive");
        }
        Objects.requireNonNull(loadTimeout, "loadTimeout");
        Objects.requireNonNull(shellLoadTimeout, "shellLoadTimeout");
        Objects.requireNonNull(cleanupTimeout, "cleanupTimeout");
        Objects.requireNonNull(closeTimeout, "closeTimeout");
        Objects.requireNonNull(eventQuiescenceTimeout, "eventQuiescenceTimeout");
        Objects.requireNonNull(retentionRetryInterval, "retentionRetryInterval");
    }
}
