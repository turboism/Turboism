package dev.turboism.core.event;

import dev.turboism.sdk.event.EventBus;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * One queued event delivery: the concrete event and the route that must receive it.
 *
 * <p>The owner is re-checked at delivery time instead of trusting the enqueue snapshot, so a
 * mailbox that was reused by a newer generation can never deliver to the wrong plugin instance.
 *
 * <p>A retained delivery also carries the {@code stillRetained} guard it was admitted with, so the
 * pipeline can re-validate the snapshot immediately before the callback runs. The guard captures
 * only the {@link RuntimeEventRetainedStore.RetentionEpoch} of the key lifetime the snapshot was
 * retained under, never the
 * event, and an eviction flips that epoch. Without it a snapshot that waited in a mailbox or in a
 * UI hand-off would run after an eviction that already replaced it. Ordinary asynchronous events
 * carry no guard and keep their existing delivery semantics.
 */
record EventDelivery(
        EventBus.TurboismEvent event,
        EventSubscription<? extends EventBus.TurboismEvent> subscription,
        RetainedEventKey retentionKey,
        long retainedSequence,
        boolean retainedReplay,
        BooleanSupplier stillRetained) {

    EventDelivery(
            final EventBus.TurboismEvent event,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription) {
        this(event, subscription, null, EventDeliveryPipeline.UNRETAINED_SEQUENCE, false, null);
    }

    EventDelivery(
            final EventBus.TurboismEvent event,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long retainedSequence,
            final boolean retainedReplay) {
        this(event, subscription, retentionKey, retainedSequence, retainedReplay, null);
    }

    boolean isRetainedReplayFor(
            final EventSubscription<? extends EventBus.TurboismEvent> target,
            final RetainedEventKey key,
            final long maxEvictedSequence) {
        return retainedReplay && isRetainedFor(target, key, maxEvictedSequence);
    }

    boolean isRetainedFor(
            final EventSubscription<? extends EventBus.TurboismEvent> target,
            final RetainedEventKey key,
            final long maxEvictedSequence) {
        return subscription == target
                && Objects.equals(retentionKey, key)
                && retainedSequence != EventDeliveryPipeline.UNRETAINED_SEQUENCE
                && retainedSequence <= maxEvictedSequence;
    }

    /**
     * Reports whether this delivery may still run. An ordinary delivery has no guard and always may;
     * a retained snapshot is dropped once the key lifetime it was retained under was evicted.
     */
    boolean retainsValidSnapshot() {
        return stillRetained == null || stillRetained.getAsBoolean();
    }

    void deliver(final PluginEventOwnerKey owner, final EventBus.TurboismEvent deliveredEvent) {
        if (subscription.owner().equals(owner)) {
            subscription.deliverDispatched(deliveredEvent);
        }
    }
}
