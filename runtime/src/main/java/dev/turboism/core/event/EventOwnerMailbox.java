package dev.turboism.core.event;

import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * One generation's bounded mailbox and lifecycle state. All fields are guarded by {@link #monitor};
 * the accessors that skip the lock are only called while the caller already holds it.
 */
final class EventOwnerMailbox {

    private static final String EVENT_TASK_TYPE = "event.subscribe";
    private static final String DEFAULT_CAPABILITY = "none";
    private static final int DEFAULT_CRITICAL_CAPACITY = 64;

    private final PluginEventOwnerKey key;
    private final PluginTask drainTask;
    private final int mailboxCapacity;
    private final int criticalCapacity;
    private final EventDeliveryDiagnostics diagnostics;
    private final Runnable stateChangeNotifier;
    private final Object monitor = new Object();
    private final ArrayDeque<EventDelivery> criticalMailbox = new ArrayDeque<>();
    private final LinkedHashMap<CoalesceKey, EventDelivery> coalescedMailbox = new LinkedHashMap<>();
    private final ArrayDeque<EventDelivery> normalMailbox = new ArrayDeque<>();
    private final ArrayDeque<EventOwnerGenerations.PendingEdtDelivery> pendingEdtDeliveries = new ArrayDeque<>();
    private final List<Runnable> quiesceListeners = new ArrayList<>();
    private volatile RuntimeEventBroker.OwnerLifecycle lifecycle;
    private RuntimeCancellationToken drainToken = new RuntimeCancellationToken();
    private boolean drainScheduled;
    private int runningDeliveries;
    private long droppedDeliveries;

    EventOwnerMailbox(
            final PluginEventOwnerKey key,
            final int mailboxCapacity,
            final RuntimeEventBroker.OwnerLifecycle lifecycle,
            final EventDeliveryDiagnostics diagnostics,
            final Runnable stateChangeNotifier) {
        this.key = key;
        this.drainTask = new PluginTask(
                EVENT_TASK_TYPE,
                key.pluginId(),
                key.pluginId() + " event generation " + key.generation(),
                DEFAULT_CAPABILITY);
        this.mailboxCapacity = mailboxCapacity;
        this.criticalCapacity = Math.max(DEFAULT_CRITICAL_CAPACITY, mailboxCapacity);
        this.diagnostics = diagnostics;
        this.stateChangeNotifier = stateChangeNotifier;
        this.lifecycle = lifecycle;
    }

    private record CoalesceKey(
            EventSubscription<? extends EventBus.TurboismEvent> subscription,
            Class<?> concreteEventType,
            RetainedEventKey retentionKey) {}

    PluginEventOwnerKey key() {
        return key;
    }

    PluginTask drainTask() {
        return drainTask;
    }

    Object monitor() {
        return monitor;
    }

    RuntimeEventBroker.OwnerLifecycle lifecycleSnapshot() {
        return lifecycle;
    }

    RuntimeEventBroker.OwnerLifecycle lifecycle() {
        return lifecycle;
    }

    void lifecycle(final RuntimeEventBroker.OwnerLifecycle value) {
        lifecycle = value;
    }

    boolean isDeliverableLifecycle() {
        final RuntimeEventBroker.OwnerLifecycle current = lifecycle;
        return current == RuntimeEventBroker.OwnerLifecycle.ACTIVE
                || current == RuntimeEventBroker.OwnerLifecycle.ENABLING
                || current == RuntimeEventBroker.OwnerLifecycle.INITIALIZING;
    }

    /**
     * Admits one delivery into its classified lane under the backpressure contract: critical
     * lifecycle events use an independently reserved lane and dequeue first, coalesced state
     * snapshots overwrite pending copies in O(1) by {@code (subscription, concreteEventType,
     * retentionKey)}, and normal events use the bounded FIFO lane.
     */
    EventOwnerGenerations.EnqueueResult enqueue(
            final EventDelivery delivery,
            final RuntimeEventContractCatalog.DeliveryLane lane,
            final RetainedEventKey retentionKey,
            final long sequence) {
        return enqueue(delivery, lane, retentionKey, sequence, null);
    }

    EventOwnerGenerations.EnqueueResult enqueue(
            final EventDelivery delivery,
            final RuntimeEventContractCatalog.DeliveryLane lane,
            final RetainedEventKey retentionKey,
            final long sequence,
            final BooleanSupplier stillRetained) {
        synchronized (monitor) {
            if (!isDeliverableLifecycle()) {
                return EventOwnerGenerations.EnqueueResult.REJECTED_LIFECYCLE;
            }
            if (stillRetained != null && !stillRetained.getAsBoolean()) {
                return EventOwnerGenerations.EnqueueResult.SUPERSEDED;
            }
            switch (lane) {
                case CRITICAL -> {
                    if (criticalMailbox.size() >= criticalCapacity) {
                        droppedDeliveries++;
                        return EventOwnerGenerations.EnqueueResult.SATURATED;
                    }
                    if (isSupersededRetained(delivery, retentionKey, sequence)) {
                        return EventOwnerGenerations.EnqueueResult.SUPERSEDED;
                    }
                    criticalMailbox.addLast(delivery);
                }
                case COALESCED -> {
                    if (isSupersededRetained(delivery, retentionKey, sequence)) {
                        return EventOwnerGenerations.EnqueueResult.SUPERSEDED;
                    }
                    coalescedMailbox.put(
                            new CoalesceKey(
                                    delivery.subscription(), delivery.event().getClass(), retentionKey),
                            delivery);
                }
                case NORMAL -> {
                    if (normalMailbox.size() >= mailboxCapacity) {
                        droppedDeliveries++;
                        return EventOwnerGenerations.EnqueueResult.SATURATED;
                    }
                    if (isSupersededRetained(delivery, retentionKey, sequence)) {
                        return EventOwnerGenerations.EnqueueResult.SUPERSEDED;
                    }
                    normalMailbox.addLast(delivery);
                }
            }
            if (drainScheduled) {
                return EventOwnerGenerations.EnqueueResult.QUEUED;
            }
            drainScheduled = true;
            drainToken = new RuntimeCancellationToken();
            return EventOwnerGenerations.EnqueueResult.SCHEDULE;
        }
    }

    /**
     * Clears the claimed retained sequence and drops any queued retained deliveries whose sequence
     * is at most {@code maxEvictedSequence} for {@code (subscription, retentionKey)} under the owner
     * mailbox monitor.
     */
    void evictRetained(
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long maxEvictedSequence) {
        synchronized (monitor) {
            subscription.evictRetainedSequence(retentionKey, maxEvictedSequence);
            criticalMailbox.removeIf(
                    delivery -> delivery.isRetainedReplayFor(subscription, retentionKey, maxEvictedSequence));
            normalMailbox.removeIf(
                    delivery -> delivery.isRetainedReplayFor(subscription, retentionKey, maxEvictedSequence));
            coalescedMailbox
                    .values()
                    .removeIf(delivery -> delivery.isRetainedFor(subscription, retentionKey, maxEvictedSequence));
        }
    }

    private static boolean isSupersededRetained(
            final EventDelivery delivery, final RetainedEventKey retentionKey, final long sequence) {
        return sequence != EventDeliveryPipeline.UNRETAINED_SEQUENCE
                && !delivery.subscription().claimRetainedSequence(retentionKey, sequence);
    }

    /**
     * Reserves one synchronous delivery slot so quiescence cannot be reported while a transform
     * callback is still running.
     *
     * @return {@code false} when the route does not accept this lifecycle state
     */
    boolean beginSynchronousDeliverySnapshot(final EventSubscription<? extends EventBus.TurboismEvent> subscription) {
        return beginSynchronousDeliverySnapshot(subscription, null, EventDeliveryPipeline.UNRETAINED_SEQUENCE, null);
    }

    /**
     * Reserves one synchronous delivery slot and, when {@code sequence} is retained, atomically
     * claims {@code (retentionKey, sequence)} under the owner mailbox monitor so a later activation
     * replay does not duplicate the delivery.
     *
     * @return {@code false} when the route does not accept this lifecycle state or the retained
     *     sequence was already claimed or evicted
     */
    boolean beginSynchronousDeliverySnapshot(
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long sequence,
            final BooleanSupplier stillRetained) {
        synchronized (monitor) {
            if (!subscription.accepts(lifecycle)) {
                return false;
            }
            if (stillRetained != null && !stillRetained.getAsBoolean()) {
                return false;
            }
            if (sequence != EventDeliveryPipeline.UNRETAINED_SEQUENCE
                    && !subscription.claimRetainedSequence(retentionKey, sequence)) {
                return false;
            }
            runningDeliveries++;
            return true;
        }
    }

    RuntimeCancellationToken drainToken() {
        synchronized (monitor) {
            return drainToken;
        }
    }

    /** Takes the next queued delivery in lane priority order, dropping the backlog once closing. */
    EventDelivery nextDelivery() {
        synchronized (monitor) {
            if (!isDeliverableLifecycle()) {
                dropPending();
                return null;
            }
            final EventDelivery delivery = pollNextLaneDelivery();
            if (delivery != null) {
                runningDeliveries++;
            }
            return delivery;
        }
    }

    /**
     * Atomically peeks the next queued delivery in lane priority order and pops it only if its
     * target route has {@link EventThreadAffinity#UI}. Non-UI head deliveries remain untouched so
     * strict lane priority and FIFO ordering are preserved when handing back to a worker.
     */
    EventDelivery nextUiDelivery() {
        synchronized (monitor) {
            if (!isDeliverableLifecycle()) {
                dropPending();
                return null;
            }
            final EventDelivery next = peekNextLaneDelivery();
            if (next == null || next.subscription().threadAffinity() != EventThreadAffinity.UI) {
                return null;
            }
            final EventDelivery delivery = pollNextLaneDelivery();
            if (delivery != null) {
                runningDeliveries++;
            }
            return delivery;
        }
    }

    private EventDelivery peekNextLaneDelivery() {
        final EventDelivery critical = criticalMailbox.peekFirst();
        if (critical != null) {
            return critical;
        }
        final EventDelivery normal = normalMailbox.peekFirst();
        if (normal != null) {
            return normal;
        }
        final Iterator<EventDelivery> iterator = coalescedMailbox.values().iterator();
        return iterator.hasNext() ? iterator.next() : null;
    }

    private EventDelivery pollNextLaneDelivery() {
        final EventDelivery critical = criticalMailbox.pollFirst();
        if (critical != null) {
            return critical;
        }
        final EventDelivery normal = normalMailbox.pollFirst();
        if (normal != null) {
            return normal;
        }
        final Iterator<Map.Entry<CoalesceKey, EventDelivery>> iterator =
                coalescedMailbox.entrySet().iterator();
        if (iterator.hasNext()) {
            final EventDelivery coalesced = iterator.next().getValue();
            iterator.remove();
            return coalesced;
        }
        return null;
    }

    private boolean hasPending() {
        return !criticalMailbox.isEmpty() || !normalMailbox.isEmpty() || !coalescedMailbox.isEmpty();
    }

    private void dropPending() {
        droppedDeliveries += criticalMailbox.size() + normalMailbox.size() + coalescedMailbox.size();
        criticalMailbox.clear();
        normalMailbox.clear();
        coalescedMailbox.clear();
    }

    void scheduleEdtDelivery(final EventOwnerGenerations.PendingEdtDelivery pending) {
        synchronized (monitor) {
            pendingEdtDeliveries.addLast(pending);
            monitor.notifyAll();
        }
        stateChangeNotifier.run();
    }

    void removePendingEdtDelivery(final EventOwnerGenerations.PendingEdtDelivery pending) {
        synchronized (monitor) {
            pendingEdtDeliveries.remove(pending);
            monitor.notifyAll();
        }
        stateChangeNotifier.run();
    }

    EventOwnerGenerations.PendingEdtDelivery pollPendingEdtDelivery() {
        synchronized (monitor) {
            while (!pendingEdtDeliveries.isEmpty()) {
                final EventOwnerGenerations.PendingEdtDelivery next = pendingEdtDeliveries.pollFirst();
                if (next.markClaimed()) {
                    return next;
                }
            }
            return null;
        }
    }

    void deliveryFinished() {
        final List<Runnable> listeners;
        synchronized (monitor) {
            runningDeliveries--;
            monitor.notifyAll();
            listeners = takeQuiesceListenersIfReady();
        }
        stateChangeNotifier.run();
        runQuiesceListeners(listeners);
    }

    /**
     * Ends one drain pass and reschedules when the mailbox refilled while draining, so a delivery
     * enqueued during the last callback is never stranded.
     */
    boolean drainFinished() {
        final List<Runnable> listeners;
        synchronized (monitor) {
            drainScheduled = false;
            if (isDeliverableLifecycle() && hasPending()) {
                drainScheduled = true;
                drainToken = new RuntimeCancellationToken();
                return true;
            }
            monitor.notifyAll();
            listeners = takeQuiesceListenersIfReady();
        }
        stateChangeNotifier.run();
        runQuiesceListeners(listeners);
        return false;
    }

    /** Drops the backlog after the scheduler refused the drain task. */
    void rejectDrain() {
        final List<Runnable> listeners;
        synchronized (monitor) {
            dropPending();
            drainScheduled = false;
            monitor.notifyAll();
            listeners = takeQuiesceListenersIfReady();
        }
        stateChangeNotifier.run();
        runQuiesceListeners(listeners);
    }

    void cancelPending() {
        dropPending();
        drainToken.cancel();
        monitor.notifyAll();
    }

    boolean quiescent() {
        return !drainScheduled && runningDeliveries == 0 && pendingEdtDeliveries.isEmpty();
    }

    boolean isQuiescedOrClosed() {
        return lifecycle == RuntimeEventBroker.OwnerLifecycle.QUIESCED
                || lifecycle == RuntimeEventBroker.OwnerLifecycle.CLOSED
                || (lifecycle == RuntimeEventBroker.OwnerLifecycle.CLOSING && quiescent());
    }

    void addQuiesceListener(final Runnable callback) {
        quiesceListeners.add(callback);
    }

    List<Runnable> takeQuiesceListenersIfReady() {
        if (quiesceListeners.isEmpty() || !isQuiescedOrClosed()) {
            return List.of();
        }
        final List<Runnable> snapshot = new ArrayList<>(quiesceListeners);
        quiesceListeners.clear();
        return snapshot;
    }

    void runQuiesceListeners(final List<Runnable> listeners) {
        runQuiesceListeners(key, diagnostics, listeners);
    }

    static void runQuiesceListeners(
            final PluginEventOwnerKey owner,
            final EventDeliveryDiagnostics diagnostics,
            final List<Runnable> listeners) {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (diagnostics != null) {
                    diagnostics.report(
                            owner,
                            EventOwnerGenerations.QUIESCE_LISTENER_EVENT_TYPE,
                            RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
                }
            }
        }
    }

    long droppedDeliveries() {
        return droppedDeliveries;
    }
}
