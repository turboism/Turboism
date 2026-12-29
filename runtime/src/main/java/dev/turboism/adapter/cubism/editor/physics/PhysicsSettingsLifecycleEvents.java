package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link PhysicsSettingsLifecycleEvent} states for {@link NativePhysicsBridge}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class PhysicsSettingsLifecycleEvents {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Physics-settings lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned physics-settings observations and vetoes.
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
     * Consults the synchronous {@link PhysicsSettingsLifecycleEvent.BeforeVeto} state.
     *
     * @param operation physics-settings operation kind
     * @param modelIdentity active model identity
     * @param groupCount number of physics groups
     * @param settingFps target physics simulation FPS
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        return publisher.veto(PhysicsSettingsLifecycleEvent.BeforeVeto.class, () -> {
            final PhysicsSettingsLifecycleEvent.BeforeVeto.Callback callback =
                    PhysicsSettingsLifecycleEvent.BeforeVeto.openCallback(
                            operation, modelIdentity, groupCount, settingFps);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public PhysicsSettingsLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted physics-settings update is starting.
     *
     * @param operation physics-settings operation kind
     * @param modelIdentity active model identity
     * @param groupCount number of physics groups
     * @param settingFps target physics simulation FPS
     */
    public void before(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps) {
        publisher.publishSync(new PhysicsSettingsLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                groupCount,
                settingFps));
    }

    /**
     * Announces asynchronously that a physics-settings update took effect.
     *
     * @param operation physics-settings operation kind
     * @param modelIdentity active model identity
     * @param groupCount number of physics groups
     * @param settingFps target physics simulation FPS
     */
    public void on(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps) {
        publisher.publish(new PhysicsSettingsLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                groupCount,
                settingFps));
    }

    /**
     * Announces asynchronously that a physics-settings update settled.
     *
     * @param operation physics-settings operation kind
     * @param modelIdentity active model identity
     * @param groupCount number of physics groups
     * @param settingFps target physics simulation FPS
     * @param succeeded whether the update succeeded
     */
    public void after(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final boolean succeeded) {
        publisher.publish(new PhysicsSettingsLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                groupCount,
                settingFps,
                succeeded));
    }
}
