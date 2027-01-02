package dev.turboism.adapter.cubism.lifecycle.property;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates the 4-phase {@link EntityRenderingPropertyLifecycleEvent} lifecycle for programmatic
 * rendering and metadata property writes across Part, Drawable, and Deformer entities.
 */
public final class EntityRenderingPropertyLifecycleCoordinator {

    private final PropertyLifecycleReentrancyGuard reentrancyGuard =
            new PropertyLifecycleReentrancyGuard("Recursive entity rendering property lifecycle is not allowed.");
    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned entity rendering property lifecycle events.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(
                        "Entity rendering property lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Executes one entity rendering property write guarded by {@link PropertyLifecycleReentrancyGuard} and
     * the 4-phase {@link EntityRenderingPropertyLifecycleEvent} contract.
     *
     * <p>If a synchronous {@link EntityRenderingPropertyLifecycleEvent.BeforeVeto} subscriber cancels
     * the operation, {@code writeAction} is not invoked and no {@code Before}, {@code On}, or
     * {@code After} event is published.</p>
     *
     * @param entityKind entity kind being mutated
     * @param operation property write operation
     * @param targetId target entity identifier
     * @param writeAction underlying host write action
     */
    public void run(
            final EntityRenderingPropertyLifecycleEvent.EntityKind entityKind,
            final EntityRenderingPropertyLifecycleEvent.Operation operation,
            final String targetId,
            final Runnable writeAction) {
        Objects.requireNonNull(entityKind, "entityKind");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(writeAction, "writeAction");
        reentrancyGuard.runGuarded(() -> runGuarded(entityKind, operation, targetId, writeAction));
    }

    private void runGuarded(
            final EntityRenderingPropertyLifecycleEvent.EntityKind entityKind,
            final EntityRenderingPropertyLifecycleEvent.Operation operation,
            final String targetId,
            final Runnable writeAction) {
        if (veto(entityKind, operation, targetId).isPresent()) {
            return;
        }
        publishSync(new EntityRenderingPropertyLifecycleEvent.Before(entityKind, operation, targetId));
        final long startNanos = System.nanoTime();
        boolean succeeded = false;
        try {
            writeAction.run();
            succeeded = true;
            publishAsync(new EntityRenderingPropertyLifecycleEvent.On(entityKind, operation, targetId));
        } finally {
            final long durationNanos = Math.max(0L, System.nanoTime() - startNanos);
            publishAsync(new EntityRenderingPropertyLifecycleEvent.After(
                    entityKind, operation, targetId, succeeded, durationNanos));
        }
    }

    private Optional<String> veto(
            final EntityRenderingPropertyLifecycleEvent.EntityKind entityKind,
            final EntityRenderingPropertyLifecycleEvent.Operation operation,
            final String targetId) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(
                    EntityRenderingPropertyLifecycleEvent.BeforeVeto.class, () -> {
                        final EntityRenderingPropertyLifecycleEvent.BeforeVeto.Callback callback =
                                EntityRenderingPropertyLifecycleEvent.BeforeVeto.openCallback(
                                        entityKind, operation, targetId);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public EntityRenderingPropertyLifecycleEvent.BeforeVeto event() {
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
