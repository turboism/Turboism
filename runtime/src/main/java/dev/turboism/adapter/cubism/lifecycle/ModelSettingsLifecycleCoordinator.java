package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.ModelSettingsLifecycleEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates the 4-phase {@link ModelSettingsLifecycleEvent} lifecycle for programmatic
 * model-level settings writes on {@code CubismModel}.
 */
public final class ModelSettingsLifecycleCoordinator {

    private final LifecycleReentrancyGuard reentrancyGuard =
            new LifecycleReentrancyGuard("Recursive model settings lifecycle is not allowed.");
    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned model settings lifecycle events.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Model settings lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Executes one model settings write guarded by {@link LifecycleReentrancyGuard} and the
     * 4-phase {@link ModelSettingsLifecycleEvent} contract.
     *
     * <p>If a synchronous {@link ModelSettingsLifecycleEvent.BeforeVeto} subscriber cancels the
     * operation, {@code writeAction} is not invoked and no {@code Before}, {@code On}, or
     * {@code After} event is published.</p>
     *
     * @param operation model settings write operation
     * @param targetId target model identifier
     * @param writeAction underlying host write action
     */
    public void run(
            final ModelSettingsLifecycleEvent.Operation operation,
            final String targetId,
            final Runnable writeAction) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(writeAction, "writeAction");
        reentrancyGuard.runGuarded(() -> runGuarded(operation, targetId, writeAction));
    }

    private void runGuarded(
            final ModelSettingsLifecycleEvent.Operation operation,
            final String targetId,
            final Runnable writeAction) {
        if (veto(operation, targetId).isPresent()) {
            return;
        }
        publishSync(new ModelSettingsLifecycleEvent.Before(operation, targetId));
        final long startNanos = System.nanoTime();
        boolean succeeded = false;
        try {
            writeAction.run();
            succeeded = true;
            publishAsync(new ModelSettingsLifecycleEvent.On(operation, targetId));
        } finally {
            final long durationNanos = Math.max(0L, System.nanoTime() - startNanos);
            publishAsync(new ModelSettingsLifecycleEvent.After(operation, targetId, succeeded, durationNanos));
        }
    }

    private Optional<String> veto(final ModelSettingsLifecycleEvent.Operation operation, final String targetId) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(ModelSettingsLifecycleEvent.BeforeVeto.class, () -> {
                final ModelSettingsLifecycleEvent.BeforeVeto.Callback callback =
                        ModelSettingsLifecycleEvent.BeforeVeto.openCallback(operation, targetId);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public ModelSettingsLifecycleEvent.BeforeVeto event() {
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

    private void publishSync(final TurboismEvent event) {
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

    private void publishAsync(final TurboismEvent event) {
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
}
