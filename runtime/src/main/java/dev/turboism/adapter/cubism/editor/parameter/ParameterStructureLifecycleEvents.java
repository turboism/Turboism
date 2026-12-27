package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link ParameterStructureLifecycleEvent} states for {@link EditorParameterStructureAccess}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ParameterStructureLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned parameter-structure observations and
     * vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(
                        "Parameter-structure lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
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
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(ParameterStructureLifecycleEvent.BeforeVeto.class, () -> {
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
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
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
        publishSync(new ParameterStructureLifecycleEvent.Before(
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
        publish(new ParameterStructureLifecycleEvent.On(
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
        publish(new ParameterStructureLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(parameterIds, "parameterIds"),
                Objects.requireNonNull(groupId, "groupId"),
                Objects.requireNonNull(groupName, "groupName"),
                succeeded));
    }

    private void publish(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishSync(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
