package dev.turboism.core.event;

import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * Package-private retained runtime observation store, eviction coordinator, and replay helper
 * extracted from {@link RuntimeEventBroker}.
 *
 * <p>Publication and eviction are two independent steps, so a live retained publication can still
 * be between "retained" and "admitted into the owner mailbox" when its key is evicted. Every
 * retained snapshot therefore belongs to a {@link RetentionEpoch} that is shared by all snapshots
 * of one key lifetime and flipped on eviction, and each publication carries a guard built from that
 * epoch which both the mailbox admission and the delivery-time re-validation consult. A snapshot
 * whose epoch was evicted is dropped instead of being delivered after the eviction, and it never
 * re-claims a retained sequence.
 *
 * <p>The epoch lives in the retained entry plus the guards and deliveries it produced, so evicting a
 * key leaves no per-key state behind: after the eviction the entry is gone and the epoch becomes
 * collectible once its last in-flight delivery settles. A re-retain starts a fresh epoch, so a later
 * publication of the same key is never rejected.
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

    /**
     * Retains one observation for {@code key} and returns the publication the caller routes.
     *
     * <p>The new snapshot joins the epoch of the entry it replaces, so a newer snapshot never
     * invalidates an older one by itself; a retain after an eviction starts a fresh epoch.
     *
     * @param key retention key of the observation, never {@code null}
     * @param value observation to retain, never {@code null}
     * @param synchronous whether the observation is also dispatched synchronously on publication
     * @return the retained publication, which carries its sequence and its still-retained guard
     */
    RetainedRuntimeEvent retain(
            final RetainedEventKey key, final EventBus.TurboismEvent value, final boolean synchronous) {
        return retainedRuntimeEvents.compute(
                key,
                (ignored, previous) -> new RetainedRuntimeEvent(
                        key,
                        retainedPublicationOrder.incrementAndGet(),
                        value,
                        synchronous,
                        previous == null ? new RetentionEpoch() : previous.epoch()));
    }

    void evict(final RetainedEventKey key) {
        final RetainedRuntimeEvent evicted = retainedRuntimeEvents.remove(key);
        if (evicted == null) {
            return;
        }
        // Flipped before the subscriber purge so a concurrent publication that already slipped past
        // its admission check is either rejected by its own guard or dropped by the purge below.
        evicted.epoch().evict();
        evictRetainedFromSubscribers(key, evicted.sequence());
    }

    private void evictRetainedFromSubscribers(final RetainedEventKey key, final long maxEvictedSequence) {
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription :
                registry.dispatchPlan(key.eventType())) {
            if (!subscription.active()) {
                continue;
            }
            final EventOwnerMailbox owner = generations.find(subscription.owner());
            if (owner != null) {
                owner.evictRetained(subscription, key, maxEvictedSequence);
            }
        }
    }

    int retainedSequenceCount(final PluginEventOwnerKey owner) {
        final EventOwnerMailbox mailbox = generations.find(owner);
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

    /**
     * One retained publication: the retained observation plus the epoch that fences its deliveries.
     *
     * @param key retention key of the observation
     * @param sequence retained publication sequence, strictly increasing per publication
     * @param event the retained observation
     * @param synchronous whether the observation is also dispatched synchronously on publication
     * @param epoch shared eviction epoch of this key lifetime
     */
    record RetainedRuntimeEvent(
            RetainedEventKey key,
            long sequence,
            EventBus.TurboismEvent event,
            boolean synchronous,
            RetentionEpoch epoch) {

        /**
         * Returns the guard this publication carries until its callback runs.
         *
         * <p>The guard is evaluated under the owner mailbox monitor at admission time and again
         * immediately before delivery, so an eviction that wins either race suppresses the snapshot.
         * It captures only the epoch, never the retained event, so a suppressed publication is not
         * pinned by its own guard.
         *
         * @return the still-retained guard for this publication
         */
        BooleanSupplier stillRetained() {
            final RetentionEpoch captured = epoch;
            return () -> !captured.evicted();
        }
    }

    /**
     * One retained-key lifetime, shared by every snapshot retained for a key between two evictions.
     *
     * <p>An eviction flips {@link #evicted()} once, and every guard built from this epoch then
     * rejects its snapshot. Because the token is referenced only by the live entry and by in-flight
     * guards and deliveries, an evicted key leaves no per-key state once those deliveries settle; a
     * retain after an eviction starts a fresh epoch.
     */
    static final class RetentionEpoch {

        private volatile boolean evicted;

        boolean evicted() {
            return evicted;
        }

        void evict() {
            evicted = true;
        }
    }
}
