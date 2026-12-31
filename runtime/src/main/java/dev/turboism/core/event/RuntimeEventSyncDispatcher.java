package dev.turboism.core.event;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Package-private synchronous cancellable and transform event dispatcher extracted from
 * {@link RuntimeEventBroker}.
 */
final class RuntimeEventSyncDispatcher {

    private static final int MAX_SYNC_VETO_REENTRANCY_DEPTH = 16;

    private final EventSubscriptionRegistry registry;
    private final EventOwnerGenerations generations;
    private final EventDeliveryDiagnostics diagnostics;
    private final EventDeliveryPipeline pipeline;
    private final ThreadLocal<Integer> syncVetoDepth = ThreadLocal.withInitial(() -> 0);

    RuntimeEventSyncDispatcher(
            final EventSubscriptionRegistry registry,
            final EventOwnerGenerations generations,
            final EventDeliveryDiagnostics diagnostics,
            final EventDeliveryPipeline pipeline) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.generations = Objects.requireNonNull(generations, "generations");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
    }

    <T> RuntimeEventBroker.TransformResult<T> publishRuntimeCancellableTransform(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final T initialValue,
            final Function<T, ? extends RuntimeEventBroker.TransformCallback> eventFactory,
            final Function<EventBus.TurboismEvent, T> candidate,
            final Predicate<T> validator) {
        Objects.requireNonNull(eventType, "eventType");
        RuntimeEventContractCatalog.requireSyncInterceptDispatchAllowed(eventType);
        Objects.requireNonNull(initialValue, "initialValue");
        Objects.requireNonNull(eventFactory, "eventFactory");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(validator, "validator");
        final List<EventSubscription<? extends EventBus.TurboismEvent>> plan = registry.dispatchPlan(eventType);
        if (!hasActiveSubscription(plan)) {
            return new RuntimeEventBroker.TransformResult<>(initialValue, Optional.empty());
        }
        final int depth = syncVetoDepth.get();
        if (depth >= MAX_SYNC_VETO_REENTRANCY_DEPTH) {
            diagnostics.report(
                    EventDeliveryDiagnostics.internalOwner(),
                    eventType.getName(),
                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
            return new RuntimeEventBroker.TransformResult<>(initialValue, Optional.empty());
        }
        syncVetoDepth.set(depth + 1);
        try {
            T current = initialValue;
            for (EventSubscription<? extends EventBus.TurboismEvent> subscription : plan) {
                if (!subscription.active()) {
                    continue;
                }
                final EventOwnerMailbox owner = generations.find(subscription.owner());
                if (owner == null
                        || !pipeline.mayDeliver(subscription, eventType)
                        || !owner.beginSynchronousDeliverySnapshot(subscription)) {
                    continue;
                }
                final long startedNanos = System.nanoTime();
                String retainedVeto = null;
                try {
                    try (RuntimeEventBroker.TransformCallback callback =
                            Objects.requireNonNull(eventFactory.apply(current), "eventFactory result")) {
                        final EventBus.TurboismEvent event =
                                Objects.requireNonNull(callback.event(), "transform event");
                        requireCompatibleTransformEvent(eventType, subscription, event);
                        try {
                            DeferredSemanticLifecycleScope.runWithSnapshot(
                                    DeferredSemanticLifecycleScope.emptySnapshot(),
                                    () -> subscription.deliverDispatched(event));
                            if (event instanceof CancellableEvent cancellable && cancellable.isCancelled()) {
                                retainedVeto = cancellable.cancellationReason().orElse(eventType.getName());
                            } else {
                                final T transformed = candidate.apply(event);
                                if (transformed != null && validator.test(transformed)) {
                                    current = transformed;
                                }
                            }
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            diagnostics.report(
                                    owner.key(),
                                    eventType.getName(),
                                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
                            if (event instanceof CancellableEvent cancellable && cancellable.isCancelled()) {
                                retainedVeto = cancellable.cancellationReason().orElse(eventType.getName());
                            }
                        }
                    }
                } finally {
                    owner.deliveryFinished();
                    diagnostics.reportSlowDeliveryIfOverrun(owner.key(), eventType, startedNanos);
                }
                if (retainedVeto != null) {
                    return new RuntimeEventBroker.TransformResult<>(current, Optional.of(retainedVeto));
                }
            }
            return new RuntimeEventBroker.TransformResult<>(current, Optional.empty());
        } finally {
            if (depth == 0) {
                syncVetoDepth.remove();
            } else {
                syncVetoDepth.set(depth);
            }
        }
    }

    Optional<String> publishRuntimeCancellableScoped(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final Supplier<? extends RuntimeEventBroker.CancellableCallback> callbackFactory) {
        Objects.requireNonNull(eventType, "eventType");
        RuntimeEventContractCatalog.requireSyncInterceptDispatchAllowed(eventType);
        Objects.requireNonNull(callbackFactory, "callbackFactory");
        final List<EventSubscription<? extends EventBus.TurboismEvent>> plan = registry.dispatchPlan(eventType);
        if (!hasActiveSubscription(plan)) {
            return Optional.empty();
        }
        final int depth = syncVetoDepth.get();
        if (depth >= MAX_SYNC_VETO_REENTRANCY_DEPTH) {
            diagnostics.report(
                    EventDeliveryDiagnostics.internalOwner(),
                    eventType.getName(),
                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
            return Optional.empty();
        }
        syncVetoDepth.set(depth + 1);
        try {
            for (EventSubscription<? extends EventBus.TurboismEvent> subscription : plan) {
                if (!subscription.active()) {
                    continue;
                }
                final EventOwnerMailbox owner = generations.find(subscription.owner());
                if (owner == null
                        || !pipeline.mayDeliver(subscription, eventType)
                        || !owner.beginSynchronousDeliverySnapshot(subscription)) {
                    continue;
                }
                final long startedNanos = System.nanoTime();
                String retainedVeto = null;
                try {
                    try (RuntimeEventBroker.CancellableCallback callback =
                            Objects.requireNonNull(callbackFactory.get(), "callbackFactory result")) {
                        final CancellableEvent event = Objects.requireNonNull(callback.event(), "cancellable event");
                        requireCompatibleTransformEvent(eventType, subscription, event);
                        try {
                            DeferredSemanticLifecycleScope.runWithSnapshot(
                                    DeferredSemanticLifecycleScope.emptySnapshot(),
                                    () -> subscription.deliverDispatched(event));
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            diagnostics.report(
                                    owner.key(),
                                    eventType.getName(),
                                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
                        } finally {
                            if (event.isCancelled()) {
                                retainedVeto = event.cancellationReason().orElse(eventType.getName());
                            }
                        }
                    }
                } finally {
                    owner.deliveryFinished();
                    diagnostics.reportSlowDeliveryIfOverrun(owner.key(), eventType, startedNanos);
                }
                if (retainedVeto != null) {
                    return Optional.of(retainedVeto);
                }
            }
            return Optional.empty();
        } finally {
            if (depth == 0) {
                syncVetoDepth.remove();
            } else {
                syncVetoDepth.set(depth);
            }
        }
    }

    private static boolean hasActiveSubscription(final List<EventSubscription<? extends EventBus.TurboismEvent>> plan) {
        for (int i = 0, size = plan.size(); i < size; i++) {
            if (plan.get(i).active()) {
                return true;
            }
        }
        return false;
    }

    private static void requireCompatibleTransformEvent(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final EventBus.TurboismEvent event) {
        if (!eventType.isInstance(event) || !subscription.type().isInstance(event)) {
            throw new IllegalArgumentException("Runtime transform factory produced an incompatible event: "
                    + event.getClass().getName());
        }
    }
}
