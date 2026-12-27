package dev.turboism.core.event;

import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * One registered callback route owned by an exact plugin generation.
 *
 * <p>The sequence number is assigned once at registration and never reused, so ordering stays
 * deterministic when a generation resubscribes. Route activity, retained sequence claims, and
 * slow-delivery quarantine are the only mutable state: a closed
 * {@link dev.turboism.sdk.plugin.Registration} deactivates the route instead of removing it from
 * an in-flight publication snapshot, which keeps an already-started publish consistent.
 */
final class EventSubscription<T extends EventBus.TurboismEvent> {

    private final long sequence;
    private final PluginEventOwnerKey owner;
    private final Class<T> type;
    private final EventPriority priority;
    private final EventThreadAffinity threadAffinity;
    private final int entrypointOrdinal;
    private final int methodOrdinal;
    private final boolean deliverWhileEnabling;
    private final boolean permissionFiltered;
    private final boolean replayRetained;
    private final boolean remoteAsyncDelivery;
    private final String operationId;
    private final Consumer<T> listener;
    private final AtomicInteger consecutiveSlowDeliveries = new AtomicInteger();
    private final AtomicBoolean quarantined = new AtomicBoolean();
    private Map<RetainedEventKey, Long> retainedSequences;
    private volatile boolean active = true;

    EventSubscription(
            final long sequence,
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final boolean deliverWhileEnabling,
            final boolean permissionFiltered,
            final boolean replayRetained,
            final Consumer<T> listener) {
        this(
                sequence,
                owner,
                type,
                priority,
                threadAffinity,
                entrypointOrdinal,
                methodOrdinal,
                deliverWhileEnabling,
                permissionFiltered,
                replayRetained,
                false,
                null,
                listener);
    }

    EventSubscription(
            final long sequence,
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final boolean deliverWhileEnabling,
            final boolean permissionFiltered,
            final boolean replayRetained,
            final boolean remoteAsyncDelivery,
            final String operationId,
            final Consumer<T> listener) {
        this.sequence = sequence;
        this.owner = owner;
        this.type = type;
        this.priority = priority;
        this.threadAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        this.entrypointOrdinal = entrypointOrdinal;
        this.methodOrdinal = methodOrdinal;
        this.deliverWhileEnabling = deliverWhileEnabling;
        this.permissionFiltered = permissionFiltered;
        this.replayRetained = replayRetained;
        this.remoteAsyncDelivery = remoteAsyncDelivery;
        this.operationId = operationId;
        this.listener = listener;
    }

    long sequence() {
        return sequence;
    }

    PluginEventOwnerKey owner() {
        return owner;
    }

    Class<T> type() {
        return type;
    }

    EventPriority priority() {
        return priority;
    }

    EventThreadAffinity threadAffinity() {
        return threadAffinity;
    }

    int entrypointOrdinal() {
        return entrypointOrdinal;
    }

    int methodOrdinal() {
        return methodOrdinal;
    }

    boolean active() {
        return active;
    }

    boolean permissionFiltered() {
        return permissionFiltered;
    }

    boolean replayRetained() {
        return replayRetained;
    }

    boolean remoteAsyncDelivery() {
        return remoteAsyncDelivery;
    }

    String operationId() {
        return operationId;
    }

    boolean quarantined() {
        return quarantined.get();
    }

    void resetSlowStreak() {
        consecutiveSlowDeliveries.set(0);
    }

    int incrementSlowStreak() {
        return consecutiveSlowDeliveries.incrementAndGet();
    }

    boolean quarantine() {
        return quarantined.compareAndSet(false, true);
    }

    boolean clearQuarantine() {
        consecutiveSlowDeliveries.set(0);
        return quarantined.getAndSet(false);
    }

    /**
     * Reports whether this route admits deliveries in the given owner lifecycle state. Staged
     * subscriptions stay queued during initialization and enabling; the flag decides whether those
     * queued deliveries run before the owner reaches {@code ACTIVE}.
     */
    boolean accepts(final RuntimeEventBroker.OwnerLifecycle lifecycle) {
        return lifecycle == RuntimeEventBroker.OwnerLifecycle.ACTIVE
                || (deliverWhileEnabling
                        && (lifecycle == RuntimeEventBroker.OwnerLifecycle.ENABLING
                                || lifecycle == RuntimeEventBroker.OwnerLifecycle.INITIALIZING));
    }

    void deactivate() {
        active = false;
    }

    /**
     * Claims one strictly increasing retained sequence for a concrete event type and instance key.
     * Callers must hold the owner mailbox monitor that serializes this route's admissions.
     */
    boolean claimRetainedSequence(final RetainedEventKey key, final long sequence) {
        if (retainedSequences == null) {
            retainedSequences = new HashMap<>();
        } else {
            final Long previous = retainedSequences.get(key);
            if (previous != null && previous >= sequence) {
                return false;
            }
        }
        retainedSequences.put(key, sequence);
        return true;
    }

    /**
     * Removes any claimed retained sequence for {@code key} whose sequence is at most
     * {@code maxEvictedSequence}, clearing the backing map when empty. Callers must hold the owner
     * mailbox monitor that serializes this route's admissions.
     */
    void evictRetainedSequence(final RetainedEventKey key, final long maxEvictedSequence) {
        if (retainedSequences == null) {
            return;
        }
        final Long claimed = retainedSequences.get(key);
        if (claimed != null && claimed <= maxEvictedSequence) {
            retainedSequences.remove(key);
            if (retainedSequences.isEmpty()) {
                retainedSequences = null;
            }
        }
    }

    /**
     * Returns the number of currently tracked retained keys for this route. Callers must hold the
     * owner mailbox monitor.
     */
    int retainedSequenceCount() {
        return retainedSequences == null ? 0 : retainedSequences.size();
    }

    void deliverDispatched(final EventBus.TurboismEvent event) {
        if (type.isInstance(event)) {
            listener.accept(type.cast(event));
        }
    }
}
