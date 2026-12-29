package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link AnimationParameterGroupLifecycleEvent} states for animation parameter group and
 * native frame-step mutations as well as host undo/redo callbacks.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class AnimationParameterGroupLifecycleEvents {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Animation parameter group lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned animation parameter group observations
     * and vetoes.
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
     * Consults the synchronous {@link AnimationParameterGroupLifecycleEvent.BeforeVeto} state.
     *
     * @param operation animation parameter group operation kind
     * @param trackGuid optional owning track GUID
     * @param groupId optional parameter group identifier
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final AnimationParameterGroupLifecycleEvent.Operation operation,
            final Optional<String> trackGuid,
            final Optional<String> groupId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(trackGuid, "trackGuid");
        Objects.requireNonNull(groupId, "groupId");
        return publisher.veto(AnimationParameterGroupLifecycleEvent.BeforeVeto.class, () -> {
            final AnimationParameterGroupLifecycleEvent.BeforeVeto.Callback callback =
                    AnimationParameterGroupLifecycleEvent.BeforeVeto.openCallback(operation, trackGuid, groupId);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public AnimationParameterGroupLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted animation parameter group mutation is starting.
     *
     * @param operation animation parameter group operation kind
     * @param trackGuid optional owning track GUID
     * @param groupId optional parameter group identifier
     */
    public void before(
            final AnimationParameterGroupLifecycleEvent.Operation operation,
            final Optional<String> trackGuid,
            final Optional<String> groupId) {
        publisher.publishSync(new AnimationParameterGroupLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(trackGuid, "trackGuid"),
                Objects.requireNonNull(groupId, "groupId")));
    }

    /**
     * Announces asynchronously that an animation parameter group mutation or undo/redo callback
     * took effect.
     *
     * @param operation animation parameter group operation kind
     * @param trackGuid optional owning track GUID
     * @param groupId optional parameter group identifier
     */
    public void on(
            final AnimationParameterGroupLifecycleEvent.Operation operation,
            final Optional<String> trackGuid,
            final Optional<String> groupId) {
        publisher.publish(new AnimationParameterGroupLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(trackGuid, "trackGuid"),
                Objects.requireNonNull(groupId, "groupId")));
    }

    /**
     * Announces asynchronously that an animation parameter group operation settled.
     *
     * @param operation animation parameter group operation kind
     * @param trackGuid optional owning track GUID
     * @param groupId optional parameter group identifier
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final AnimationParameterGroupLifecycleEvent.Operation operation,
            final Optional<String> trackGuid,
            final Optional<String> groupId,
            final boolean succeeded) {
        publisher.publish(new AnimationParameterGroupLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(trackGuid, "trackGuid"),
                Objects.requireNonNull(groupId, "groupId"),
                succeeded));
    }

    /**
     * Notifies observers that a host undo or redo callback replayed an animation parameter group
     * or native frame-step change.
     *
     * @param trackGuid optional owning track GUID
     * @param groupId optional parameter group identifier
     */
    void notifyUndoRedoStateChanged(final Optional<String> trackGuid, final Optional<String> groupId) {
        on(AnimationParameterGroupLifecycleEvent.Operation.UNDO_REDO_STATE_CHANGED, trackGuid, groupId);
        after(AnimationParameterGroupLifecycleEvent.Operation.UNDO_REDO_STATE_CHANGED, trackGuid, groupId, true);
    }

    /**
     * Returns {@code Optional.of(value)} when {@code value} is non-null and non-blank, otherwise
     * {@link Optional#empty()}.
     *
     * @param value candidate string value
     * @return non-blank optional value
     */
    static Optional<String> nonBlankOptional(final String value) {
        return RuntimeLifecycleEventPublisher.nonBlankOptional(value);
    }

    /**
     * Runs {@link #veto(AnimationParameterGroupLifecycleEvent.Operation, Optional, Optional)} and
     * throws {@link AnimationParameterGroupVetoedException} if a subscriber cancelled the operation.
     */
    static void vetoOrThrow(
            final AnimationParameterGroupLifecycleEvents events,
            final AnimationParameterGroupLifecycleEvent.Operation operation,
            final Optional<String> trackGuid,
            final Optional<String> groupId) {
        if (events == null) {
            return;
        }
        final Optional<String> reason = events.veto(operation, trackGuid, groupId);
        if (reason.isPresent()) {
            throw new AnimationParameterGroupVetoedException(operation, reason.get());
        }
    }
}
