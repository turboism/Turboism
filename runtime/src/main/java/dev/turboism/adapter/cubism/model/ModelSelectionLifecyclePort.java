package dev.turboism.adapter.cubism.model;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Port used by {@link RuntimeModelSelectionService} to wrap model selection writes in the semantic
 * operation lifecycle without coupling {@code adapter.cubism.model} to
 * {@code adapter.cubism.lifecycle}.
 */
@FunctionalInterface
public interface ModelSelectionLifecyclePort {

    /**
     * Executes a selection mutation action within a semantic operation lifecycle envelope.
     *
     * @param <T> result type returned by {@code action}
     * @param operation semantic operation kind
     * @param origin semantic operation origin
     * @param subjectId optional identifier of the targeted object or parameter
     * @param action selection mutation action to execute
     * @param confirmedPredicate predicate deciding whether the returned result confirms a real write
     * @return the result returned by {@code action}
     */
    <T> T runWithOutcome(
            CubismOperation operation,
            CubismOperationOrigin origin,
            Optional<String> subjectId,
            Supplier<T> action,
            Predicate<T> confirmedPredicate);
}
