package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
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

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned physics-settings observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Physics-settings lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /** Consults the synchronous {@link PhysicsSettingsLifecycleEvent.BeforeVeto} state. */
    public Optional<String> veto(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(PhysicsSettingsLifecycleEvent.BeforeVeto.class, () -> {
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
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /** Announces synchronously that an admitted physics-settings update is starting. */
    public void before(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps) {
        publishSync(new PhysicsSettingsLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                groupCount,
                settingFps));
    }

    /** Announces asynchronously that a physics-settings update took effect. */
    public void on(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps) {
        publish(new PhysicsSettingsLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                groupCount,
                settingFps));
    }

    /** Announces asynchronously that a physics-settings update settled. */
    public void after(
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final boolean succeeded) {
        publish(new PhysicsSettingsLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                groupCount,
                settingFps,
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
