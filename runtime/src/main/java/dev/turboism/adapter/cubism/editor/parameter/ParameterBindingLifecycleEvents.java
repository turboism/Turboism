package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.modeling.ParameterBindingLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Publishes {@link ParameterBindingLifecycleEvent} states for {@link EditorParameterBindingAccess}
 * and {@link EditorParameterBindingBatchAccess}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ParameterBindingLifecycleEvents {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Parameter-binding lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned parameter-binding observations and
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
     * Consults the synchronous {@link ParameterBindingLifecycleEvent.BeforeVeto} state.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(parameterIds, "parameterIds");
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(targetParameterId, "targetParameterId");
        Objects.requireNonNull(pointId, "pointId");
        Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer");
        return publisher.veto(ParameterBindingLifecycleEvent.BeforeVeto.class, () -> {
            final ParameterBindingLifecycleEvent.BeforeVeto.Callback callback =
                    ParameterBindingLifecycleEvent.BeforeVeto.openCallback(
                            operation,
                            modelIdentity,
                            parameterIds,
                            targets,
                            targetParameterId,
                            pointId,
                            invertAfterTransfer);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ParameterBindingLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted parameter-binding mutation is starting.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     */
    public void before(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer) {
        publisher.publishSync(new ParameterBindingLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(targets, "targets"),
                Objects.requireNonNull(targetParameterId, "targetParameterId"),
                Objects.requireNonNull(pointId, "pointId"),
                Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer")));
    }

    /**
     * Announces asynchronously that a parameter-binding mutation took effect.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     */
    public void on(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer) {
        publisher.publish(new ParameterBindingLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(targets, "targets"),
                Objects.requireNonNull(targetParameterId, "targetParameterId"),
                Objects.requireNonNull(pointId, "pointId"),
                Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer")));
    }

    /**
     * Announces asynchronously that a parameter-binding operation settled.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer,
            final boolean succeeded) {
        publisher.publish(new ParameterBindingLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(targets, "targets"),
                Objects.requireNonNull(targetParameterId, "targetParameterId"),
                Objects.requireNonNull(pointId, "pointId"),
                Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer"),
                succeeded));
    }

    /**
     * Consults {@link ParameterBindingLifecycleEvent.BeforeVeto} synchronously and throws
     * {@link ParameterBindingVetoedException} if a subscriber cancels the operation.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @param operationLabel human-readable operation label for the exception message
     */
    public void vetoOrThrow(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer,
            final String operationLabel) {
        Objects.requireNonNull(operationLabel, "operationLabel");
        final Optional<String> vetoReason =
                veto(operation, modelIdentity, parameterIds, targets, targetParameterId, pointId, invertAfterTransfer);
        if (vetoReason.isPresent()) {
            throw new ParameterBindingVetoedException(operationLabel, vetoReason.get());
        }
    }

    /**
     * Executes a void parameter-binding mutation under the full {@code BeforeVeto -> Before -> On
     * -> After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope} only after
     * synchronous veto admission.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @param operationLabel human-readable operation label for veto exceptions
     * @param action mutating action to execute once admitted
     */
    public void runVetoedVoidLifecycle(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer,
            final String operationLabel,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        runVetoedLifecycle(
                operation,
                modelIdentity,
                parameterIds,
                targets,
                targetParameterId,
                pointId,
                invertAfterTransfer,
                operationLabel,
                () -> {
                    action.run();
                    return null;
                });
    }

    /**
     * Executes a value-returning parameter-binding mutation under the full {@code BeforeVeto ->
     * Before -> On -> After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope}
     * only after synchronous veto admission.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @param operationLabel human-readable operation label for veto exceptions
     * @param action mutating action to execute once admitted
     * @param <T> result type
     * @return action result
     */
    public <T> T runVetoedLifecycle(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer,
            final String operationLabel,
            final Supplier<T> action) {
        return runVetoedLifecycle(
                operation,
                modelIdentity,
                parameterIds,
                targets,
                targetParameterId,
                pointId,
                invertAfterTransfer,
                operationLabel,
                action,
                ignored -> true);
    }

    /**
     * Executes a value-returning parameter-binding mutation under the full {@code BeforeVeto ->
     * Before -> On -> After} lifecycle.
     *
     * @param operation parameter-binding operation kind
     * @param modelIdentity target model identity
     * @param parameterIds affected parameter IDs in operation order
     * @param targets affected binding targets in operation order
     * @param targetParameterId destination parameter ID for transfer operations
     * @param pointId binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @param operationLabel human-readable operation label for veto exceptions
     * @param action mutating action to execute once admitted
     * @param confirmedPredicate predicate determining whether the result confirms the operation
     * @param <T> result type
     * @return action result
     */
    public <T> T runVetoedLifecycle(
            final ParameterBindingLifecycleEvent.Operation operation,
            final String modelIdentity,
            final List<ParameterId> parameterIds,
            final List<ParameterBindingTarget> targets,
            final Optional<ParameterId> targetParameterId,
            final Optional<ParameterBindingPointId> pointId,
            final Optional<Boolean> invertAfterTransfer,
            final String operationLabel,
            final Supplier<T> action,
            final Predicate<T> confirmedPredicate) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        vetoOrThrow(
                operation,
                modelIdentity,
                parameterIds,
                targets,
                targetParameterId,
                pointId,
                invertAfterTransfer,
                operationLabel);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(
                            operation,
                            modelIdentity,
                            parameterIds,
                            targets,
                            targetParameterId,
                            pointId,
                            invertAfterTransfer);
                    boolean succeeded = false;
                    try {
                        final T result = action.get();
                        if (confirmedPredicate.test(result)) {
                            on(
                                    operation,
                                    modelIdentity,
                                    parameterIds,
                                    targets,
                                    targetParameterId,
                                    pointId,
                                    invertAfterTransfer);
                            succeeded = true;
                        }
                        return result;
                    } finally {
                        after(
                                operation,
                                modelIdentity,
                                parameterIds,
                                targets,
                                targetParameterId,
                                pointId,
                                invertAfterTransfer,
                                succeeded);
                    }
                },
                confirmedPredicate);
    }
}
