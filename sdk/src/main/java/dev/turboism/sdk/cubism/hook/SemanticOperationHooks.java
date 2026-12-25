package dev.turboism.sdk.cubism.hook;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;

/**
 * Override-based lifecycle hooks shared by typed Cubism model and Editor operations.
 *
 * <p>{@code before} observes synchronous intent and cannot cancel or replace generic
 * arguments. Typed hooks such as {@link ParameterHooks} remain the argument-rewriting
 * surface. {@code on} runs only when the runtime confirms the operation's semantic
 * fact; for state mutations, confirmation requires an actual change. {@code after}
 * runs after every normal completion.</p>
 *
 * @deprecated Subscribe to {@link dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent}
 *     via {@code EventBus} instead.
 */
@Deprecated(since = "0.70.20", forRemoval = false)
@CubismEditor
public interface SemanticOperationHooks {

    /**
     * Runs synchronously before the semantic operation is invoked.
     *
     * @param event the event
     */
    default void beforeCubismOperation(final CubismOperationEvent event) {}

    /**
     * Runs after normal completion when the runtime confirms the semantic fact.
     *
     * @param event the event
     */
    default void onCubismOperationConfirmed(final CubismOperationEvent event) {}

    /**
     * Runs after every normal completion, after {@code on} when confirmation occurred.
     *
     * @param event the event
     */
    default void afterCubismOperation(final CubismOperationEvent event) {}
}
