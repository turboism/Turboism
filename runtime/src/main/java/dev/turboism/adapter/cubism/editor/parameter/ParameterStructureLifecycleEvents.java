package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Publishes {@link ParameterStructureLifecycleEvent} states for {@link EditorParameterStructureAccess}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ParameterStructureLifecycleEvents implements DeferredSemanticLifecycleScope.VetoGuarded {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Parameter-structure lifecycle events");

    /**
     * Returns whether the current thread is already inside an outer parameter-structure lifecycle
     * scope.
     *
     * @return {@code true} when an outer lifecycle publication scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link ParameterStructureLifecycleEvent} phases.
     *
     * @param action the work to execute
     * @param <T> the return type
     * @return the value returned by {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    /**
     * Attaches the session broker used for runtime-owned parameter-structure observations and
     * vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Consults the synchronous {@link ParameterStructureLifecycleEvent.BeforeVeto} state.
     *
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName requested group name when applicable
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(parameterIds, "parameterIds");
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(groupName, "groupName");
        return publisher.veto(ParameterStructureLifecycleEvent.BeforeVeto.class, () -> {
            final ParameterStructureLifecycleEvent.BeforeVeto.Callback callback =
                    ParameterStructureLifecycleEvent.BeforeVeto.openCallback(
                            operation, modelIdentity, parameterIds, groupId, groupName);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ParameterStructureLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Announces synchronously that an admitted parameter-structure mutation is starting.
     *
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName requested group name when applicable
     */
    public void before(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName) {
        publisher.publishSync(new ParameterStructureLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(groupId, "groupId"),
                Objects.requireNonNull(groupName, "groupName")));
    }

    /**
     * Announces asynchronously that a parameter-structure mutation took effect.
     *
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName group name when applicable
     */
    public void on(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName) {
        publisher.publish(new ParameterStructureLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(groupId, "groupId"),
                Objects.requireNonNull(groupName, "groupName")));
    }

    /**
     * Announces asynchronously that a parameter-structure operation settled.
     *
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName group name when applicable
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName,
            final boolean succeeded) {
        publisher.publish(new ParameterStructureLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(groupId, "groupId"),
                Objects.requireNonNull(groupName, "groupName"),
                succeeded));
    }

    /**
     * Consults {@link ParameterStructureLifecycleEvent.BeforeVeto} synchronously and throws
     * {@link ParameterStructureVetoedException} if a subscriber cancels the operation.
     *
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName requested group name when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @throws ParameterStructureVetoedException if a subscriber vetoes the operation
     */
    public void vetoOrThrow(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName,
            final String operationLabel) {
        Objects.requireNonNull(operationLabel, "operationLabel");
        final Optional<String> vetoReason = veto(operation, modelIdentity, parameterIds, groupId, groupName);
        if (vetoReason.isPresent()) {
            throw new ParameterStructureVetoedException(operationLabel, vetoReason.get());
        }
    }

    /**
     * Executes a void parameter-structure mutation under the full {@code BeforeVeto -> Before -> On
     * -> After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope} only after
     * synchronous veto admission.
     *
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName requested group name when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @param action the mutation action to execute once admitted
     * @throws ParameterStructureVetoedException if a subscriber vetoes the operation
     */
    public void runVetoedVoidLifecycle(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName,
            final String operationLabel,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        runVetoedLifecycle(operation, modelIdentity, parameterIds, groupId, groupName, operationLabel, () -> {
            action.run();
            return null;
        });
    }

    /**
     * Executes a value-returning parameter-structure mutation under the full {@code BeforeVeto ->
     * Before -> On -> After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope}
     * only after synchronous veto admission.
     *
     * @param <T> result type of {@code action}
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param groupId target or affected parameter-group ID when applicable
     * @param groupName requested group name when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @param action the mutation action to execute once admitted
     * @return the value returned by {@code action}
     * @throws ParameterStructureVetoedException if a subscriber vetoes the operation
     */
    public <T> T runVetoedLifecycle(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> groupId,
            final Optional<String> groupName,
            final String operationLabel,
            final Supplier<T> action) {
        return runVetoedLifecycle(
                operation,
                modelIdentity,
                parameterIds,
                groupId,
                groupId,
                groupName,
                operationLabel,
                action,
                ignored -> true);
    }

    /**
     * Executes a value-returning parameter-structure mutation under the full {@code BeforeVeto ->
     * Before -> On -> After} lifecycle, reporting {@code beforeGroupId} for {@code BeforeVeto} and
     * {@code Before}, and {@code afterGroupId} for {@code On} and successful {@code After}.
     *
     * @param <T> result type of {@code action}
     * @param operation parameter-structure operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs
     * @param beforeGroupId group ID reported before the mutation (and on failed {@code After})
     * @param afterGroupId group ID reported for {@code On} and successful {@code After}
     * @param groupName requested group name when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @param action the mutation action to execute once admitted
     * @param confirmedPredicate predicate deciding whether the returned value confirms the mutation
     * @return the value returned by {@code action}
     * @throws ParameterStructureVetoedException if a subscriber vetoes the operation
     */
    public <T> T runVetoedLifecycle(
            final ParameterStructureLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final Optional<ParameterGroupId> beforeGroupId,
            final Optional<ParameterGroupId> afterGroupId,
            final Optional<String> groupName,
            final String operationLabel,
            final Supplier<T> action,
            final Predicate<T> confirmedPredicate) {
        Objects.requireNonNull(afterGroupId, "afterGroupId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        if (isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, confirmedPredicate);
        }
        vetoOrThrow(operation, modelIdentity, parameterIds, beforeGroupId, groupName, operationLabel);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(operation, modelIdentity, parameterIds, beforeGroupId, groupName);
                    boolean succeeded = false;
                    Optional<ParameterGroupId> settledGroupId = beforeGroupId;
                    try {
                        final T result = runWithinActiveScope(action);
                        if (confirmedPredicate.test(result)) {
                            settledGroupId = afterGroupId;
                            on(operation, modelIdentity, parameterIds, settledGroupId, groupName);
                            succeeded = true;
                        }
                        return result;
                    } finally {
                        after(operation, modelIdentity, parameterIds, settledGroupId, groupName, succeeded);
                    }
                },
                confirmedPredicate);
    }
}
