package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link PhysicsBakeLifecycleEvent} states for {@link NativePhysicsBakeBridge}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class PhysicsBakeLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned physics-bake observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Physics-bake lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link PhysicsBakeLifecycleEvent.BeforeVeto} state.
     *
     * @param mode physics bake execution mode
     * @param modelIdentity active model identity
     * @param targetScene optional target scene identifier
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final PhysicsBakeLifecycleEvent.Mode mode, final String modelIdentity, final Optional<String> targetScene) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(targetScene, "targetScene");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(PhysicsBakeLifecycleEvent.BeforeVeto.class, () -> {
                final PhysicsBakeLifecycleEvent.BeforeVeto.Callback callback =
                        PhysicsBakeLifecycleEvent.BeforeVeto.openCallback(mode, modelIdentity, targetScene);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public PhysicsBakeLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted physics bake is starting.
     *
     * @param mode physics bake execution mode
     * @param modelIdentity active model identity
     * @param targetScene optional target scene identifier
     */
    public void before(
            final PhysicsBakeLifecycleEvent.Mode mode, final String modelIdentity, final Optional<String> targetScene) {
        publishSync(new PhysicsBakeLifecycleEvent.Before(
                Objects.requireNonNull(mode, "mode"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetScene, "targetScene")));
    }

    /**
     * Announces asynchronously that a physics bake took effect.
     *
     * @param mode physics bake execution mode
     * @param modelIdentity active model identity
     * @param targetScene optional target scene identifier
     * @param bakedParameterCount number of baked parameters
     * @param totalKeyframesWritten total keyframes written
     */
    public void on(
            final PhysicsBakeLifecycleEvent.Mode mode,
            final String modelIdentity,
            final Optional<String> targetScene,
            final int bakedParameterCount,
            final int totalKeyframesWritten) {
        publish(new PhysicsBakeLifecycleEvent.On(
                Objects.requireNonNull(mode, "mode"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetScene, "targetScene"),
                bakedParameterCount,
                totalKeyframesWritten));
    }

    /**
     * Announces asynchronously that a physics bake settled.
     *
     * @param mode physics bake execution mode
     * @param modelIdentity active model identity
     * @param targetScene optional target scene identifier
     * @param succeeded whether the bake succeeded
     * @param bakedParameterCount number of baked parameters
     * @param totalKeyframesWritten total keyframes written
     */
    public void after(
            final PhysicsBakeLifecycleEvent.Mode mode,
            final String modelIdentity,
            final Optional<String> targetScene,
            final boolean succeeded,
            final int bakedParameterCount,
            final int totalKeyframesWritten) {
        publish(new PhysicsBakeLifecycleEvent.After(
                Objects.requireNonNull(mode, "mode"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetScene, "targetScene"),
                succeeded,
                bakedParameterCount,
                totalKeyframesWritten));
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
