package dev.turboism.adapter.cubism.lifecycle.edit;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Publishes {@link ParameterStructureLifecycleEvent} states for {@code RotationDeformer.addRotationParameter}
 * writes without introducing a cross-package dependency from {@code adapter.cubism.lifecycle} to
 * {@code adapter.cubism.editor}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class RotationParameterLifecycleEvents implements DeferredSemanticLifecycleScope.VetoGuarded {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Rotation-parameter structure lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned parameter-structure observations and vetoes.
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
     * Runs {@code action} inside the four-phase {@link ParameterStructureLifecycleEvent} pipeline for
     * {@link ParameterStructureLifecycleEvent.Operation#ADD_ROTATION_PARAMETER}.
     *
     * @param deformerId target rotation deformer identifier
     * @param parameterIds requested parameter identifier list (empty when auto-generated)
     * @param parameterName optional requested parameter display name
     * @param action performs the actual host write and returns the created parameter identifier
     * @return created parameter identifier
     * @throws IllegalStateException when a synchronous {@code BeforeVeto} listener vetoes the edit
     */
    public ParameterId runAddRotationParameter(
            final String deformerId,
            final List<ParameterId> parameterIds,
            final Optional<String> parameterName,
            final Supplier<ParameterId> action) {
        Objects.requireNonNull(deformerId, "deformerId");
        final List<ParameterId> ids = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
        final Optional<String> name = Objects.requireNonNull(parameterName, "parameterName");
        Objects.requireNonNull(action, "action");

        final Optional<String> vetoReason = veto(deformerId, ids, name);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(
                    "Parameter structure operation 'addRotationParameter' was vetoed: " + vetoReason.get());
        }

        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(deformerId, ids, name);
                    boolean succeeded = false;
                    try {
                        final ParameterId result = action.get();
                        succeeded = true;
                        on(deformerId, ids, name);
                        return result;
                    } finally {
                        after(deformerId, ids, name, succeeded);
                    }
                },
                ignored -> true);
    }

    private Optional<String> veto(
            final String deformerId, final List<ParameterId> parameterIds, final Optional<String> parameterName) {
        return publisher.veto(ParameterStructureLifecycleEvent.BeforeVeto.class, () -> {
            final ParameterStructureLifecycleEvent.BeforeVeto.Callback callback =
                    ParameterStructureLifecycleEvent.BeforeVeto.openCallback(
                            ParameterStructureLifecycleEvent.Operation.ADD_ROTATION_PARAMETER,
                            deformerId,
                            parameterIds,
                            Optional.empty(),
                            parameterName);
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

    private void before(
            final String deformerId, final List<ParameterId> parameterIds, final Optional<String> parameterName) {
        publisher.publishSync(new ParameterStructureLifecycleEvent.Before(
                ParameterStructureLifecycleEvent.Operation.ADD_ROTATION_PARAMETER,
                deformerId,
                parameterIds,
                Optional.empty(),
                parameterName));
    }

    private void on(
            final String deformerId, final List<ParameterId> parameterIds, final Optional<String> parameterName) {
        publisher.publish(new ParameterStructureLifecycleEvent.On(
                ParameterStructureLifecycleEvent.Operation.ADD_ROTATION_PARAMETER,
                deformerId,
                parameterIds,
                Optional.empty(),
                parameterName));
    }

    private void after(
            final String deformerId,
            final List<ParameterId> parameterIds,
            final Optional<String> parameterName,
            final boolean succeeded) {
        publisher.publish(new ParameterStructureLifecycleEvent.After(
                ParameterStructureLifecycleEvent.Operation.ADD_ROTATION_PARAMETER,
                deformerId,
                parameterIds,
                Optional.empty(),
                parameterName,
                succeeded));
    }
}
