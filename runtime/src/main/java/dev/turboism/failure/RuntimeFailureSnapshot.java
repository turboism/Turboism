package dev.turboism.failure;

import java.util.List;
import java.util.Objects;

/**
 * Immutable runtime-session failure evidence snapshot.
 *
 * @param taskFailures the task failures
 * @param storageFailures the storage failures
 * @param configFailures the config failures
 * @param eventFailures the event failures
 */
public record RuntimeFailureSnapshot(
        List<RuntimeFailure> taskFailures,
        List<RuntimeFailure> storageFailures,
        List<RuntimeFailure> configFailures,
        List<RuntimeFailure> eventFailures) {
    private static final RuntimeFailureSnapshot EMPTY =
            new RuntimeFailureSnapshot(List.of(), List.of(), List.of(), List.of());

    /**
     * Creates a new {@code RuntimeFailureSnapshot} instance.
     *
     * @param taskFailures the task failures
     * @param storageFailures the storage failures
     * @param configFailures the config failures
     * @param eventFailures the event failures
     */
    public RuntimeFailureSnapshot {
        taskFailures = List.copyOf(Objects.requireNonNull(taskFailures, "taskFailures"));
        storageFailures = List.copyOf(Objects.requireNonNull(storageFailures, "storageFailures"));
        configFailures = List.copyOf(Objects.requireNonNull(configFailures, "configFailures"));
        eventFailures = List.copyOf(Objects.requireNonNull(eventFailures, "eventFailures"));
    }

    /**
     * @return the shared snapshot with no failures in any domain; safe to share because the record
     *     and all three lists are immutable
     */
    public static RuntimeFailureSnapshot empty() {
        return EMPTY;
    }
}
