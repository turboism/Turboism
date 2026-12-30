package dev.turboism.core.event;

import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Package-private retained runtime observation store, eviction coordinator, and replay helper
 * extracted from {@link RuntimeEventBroker}.
 */
final class RuntimeEventRetainedStore {

    private final EventSubscriptionRegistry registry;
    private final EventOwnerGenerations generations;
    private final EventDeliveryPipeline pipeline;
    private final PublicEventRouteCatalog publicRoutes;
    private final ConcurrentMap<RetainedEventKey, RetainedRuntimeEvent> retainedRuntimeEvents =
            new ConcurrentHashMap<>();
    private final AtomicLong retainedPublicationOrder = new AtomicLong();

    RuntimeEventRetainedStore(
            final EventSubscriptionRegistry registry,
            final EventOwnerGenerations generations,
            final EventDeliveryPipeline pipeline,
            final PublicEventRouteCatalog publicRoutes) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.generations = Objects.requireNonNull(generations, "generations");
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.publicRoutes = Objects.requireNonNull(publicRoutes, "publicRoutes");
    }

    long retain(final RetainedEventKey key, final EventBus.TurboismEvent value, final boolean synchronous) {
        return retainedRuntimeEvents
                .compute(
                        key,
                        (ignored, previous) -> new RetainedRuntimeEvent(
                                key, retainedPublicationOrder.incrementAndGet(), value, synchronous))
                .sequence();
    }

    void evict(final RetainedEventKey key) {
        final RetainedRuntimeEvent evicted = retainedRuntimeEvents.remove(key);
        if (evicted != null) {
            evictRetainedFromSubscribers(key, evicted.sequence());
        }
    }

    private void evictRetainedFromSubscribers(final RetainedEventKey key, final long maxEvictedSequence) {
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription :
                registry.dispatchPlan(key.eventType())) {
            if (!subscription.active()) {
                continue;
            }
            final EventOwnerGenerations.OwnerMailbox owner = generations.find(subscription.owner());
            if (owner != null) {
                owner.evictRetained(subscription, key, maxEvictedSequence);
            }
        }
    }

    int retainedSequenceCount(final PluginEventOwnerKey owner) {
        final EventOwnerGenerations.OwnerMailbox mailbox = generations.find(owner);
        if (mailbox == null) {
            return 0;
        }
        final List<EventSubscription<? extends EventBus.TurboismEvent>> routes = registry.routesOf(owner);
        int total = 0;
        synchronized (mailbox.monitor()) {
            for (EventSubscription<? extends EventBus.TurboismEvent> route : routes) {
                total += route.retainedSequenceCount();
            }
        }
        return total;
    }

    void replay(final EventSubscription<? extends EventBus.TurboismEvent> subscription) {
        if (!subscription.replayRetained()) {
            return;
        }
        retainedRuntimeEvents.values().stream()
                .sorted(Comparator.comparingLong(RetainedRuntimeEvent::sequence))
                .forEach(retained -> {
                    final Class<?> concreteType = retained.event().getClass();
                    if (!subscription.active()
                            || !subscription.type().isAssignableFrom(concreteType)
                            || !publicRoutes.mayReceive(subscription.owner(), concreteType)) {
                        return;
                    }
                    if (retained.synchronous()
                            && !subscription.remoteAsyncDelivery()
                            && subscription.threadAffinity() != EventThreadAffinity.UI) {
                        pipeline.deliverSynchronous(
                                retained.event(),
                                subscription,
                                retained.key(),
                                retained.sequence(),
                                () -> Objects.equals(retainedRuntimeEvents.get(retained.key()), retained));
                        return;
                    }
                    pipeline.enqueueRetainedReplay(
                            retained.event(),
                            subscription,
                            retained.key(),
                            retained.sequence(),
                            () -> Objects.equals(retainedRuntimeEvents.get(retained.key()), retained));
                });
    }

    void replay(final PluginEventOwnerKey owner) {
        registry.routesOf(owner).forEach(this::replay);
    }

    private record RetainedRuntimeEvent(
            RetainedEventKey key, long sequence, EventBus.TurboismEvent event, boolean synchronous) {}
}
