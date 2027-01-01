package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.PhysicsSimulatorLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link PhysicsSimulatorLifecycleEvent} states for {@link NativePhysicsSimulatorBridge}
 * preset-store, state, and window operations.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class PhysicsSimulatorLifecycleEvents {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Physics-simulator lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned Physics Simulator observations and vetoes.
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
     * Consults the synchronous {@link PhysicsSimulatorLifecycleEvent.BeforeVeto} state.
     *
     * @param operation Physics Simulator operation kind
     * @param subjectId optional stable subject identifier
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final PhysicsSimulatorLifecycleEvent.Operation operation, final Optional<String> subjectId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(subjectId, "subjectId");
        return publisher.veto(PhysicsSimulatorLifecycleEvent.BeforeVeto.class, () -> {
            final PhysicsSimulatorLifecycleEvent.BeforeVeto.Callback callback =
                    PhysicsSimulatorLifecycleEvent.BeforeVeto.openCallback(operation, subjectId);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public PhysicsSimulatorLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted Physics Simulator operation is starting.
     *
     * @param operation Physics Simulator operation kind
     * @param subjectId optional stable subject identifier
     */
    public void before(final PhysicsSimulatorLifecycleEvent.Operation operation, final Optional<String> subjectId) {
        publisher.publishSync(new PhysicsSimulatorLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(subjectId, "subjectId")));
    }

    /**
     * Announces asynchronously that a Physics Simulator operation took effect.
     *
     * @param operation Physics Simulator operation kind
     * @param subjectId optional stable subject identifier
     */
    public void on(final PhysicsSimulatorLifecycleEvent.Operation operation, final Optional<String> subjectId) {
        publisher.publish(new PhysicsSimulatorLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(subjectId, "subjectId")));
    }

    /**
     * Announces asynchronously that a Physics Simulator operation settled.
     *
     * @param operation Physics Simulator operation kind
     * @param succeeded whether the operation succeeded
     * @param subjectId optional stable subject identifier
     */
    public void after(
            final PhysicsSimulatorLifecycleEvent.Operation operation,
            final boolean succeeded,
            final Optional<String> subjectId) {
        publisher.publish(new PhysicsSimulatorLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                succeeded,
                Objects.requireNonNull(subjectId, "subjectId")));
    }
}
