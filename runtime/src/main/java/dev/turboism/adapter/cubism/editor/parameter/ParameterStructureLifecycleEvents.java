package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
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

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Parameter-structure lifecycle events");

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
}
