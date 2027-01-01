package dev.turboism.delivery.schedule;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Shared {@link RuntimeEventBroker} snapshot fan-out and subscription-migration coordinator.
 *
 * <p>Manages deduplicated snapshot listener bindings, atomic migration when
 * {@link #attachEventBroker(RuntimeEventBroker)} switches from the initial synchronous broker
 * to the session broker, generation-gated synchronous publishing, and clean teardown on close.</p>
 *
 * @param <S> immutable snapshot type
 */
public final class SnapshotEventBroadcaster<S> {

    /**
     * Gate determining whether a snapshot for {@code expectedGeneration} is still current and
     * eligible for delivery.
     *
     * @param <S> snapshot type
     */
    @FunctionalInterface
    public interface DeliveryGate<S> {
        /**
         * Returns {@code true} if {@code snapshot} should still be delivered for {@code expectedGeneration}.
         *
         * @param snapshot snapshot candidate
         * @param expectedGeneration generation captured when the snapshot was produced
         * @return {@code true} to allow delivery
         */
        boolean isCurrent(S snapshot, long expectedGeneration);
    }

    private record SnapshotEvent(Object source, Object snapshot, long expectedGeneration)
            implements EventBus.TurboismEvent {}

    private record ListenerBinding<S>(Consumer<S> listener, Registration registration) {}

    private final Object lock = new Object();
    private final String internalOwnerId;
    private final Class<S> snapshotType;
    private final DeliveryGate<S> deliveryGate;
    private final boolean checkGatePerListener;
    private final Consumer<RuntimeException> listenerFailureHandler;
    private final List<ListenerBinding<S>> listenerBindings = new ArrayList<>();

    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner;
    private boolean closed;

    /**
     * Creates a broadcaster bound initially to {@link RuntimeEventBroker#synchronousOnly()}.
     *
     * @param internalOwnerId stable internal owner ID registered on each broker
     * @param snapshotType runtime class token for type-safe snapshot delivery
     * @param deliveryGate generation/state gate checked before publishing
     * @param checkGatePerListener whether {@code deliveryGate} is also re-checked before each listener invocation
     * @param listenerFailureHandler optional handler invoked when a listener throws {@link RuntimeException}
     */
    public SnapshotEventBroadcaster(
            final String internalOwnerId,
            final Class<S> snapshotType,
            final DeliveryGate<S> deliveryGate,
            final boolean checkGatePerListener,
            final Consumer<RuntimeException> listenerFailureHandler) {
        this.internalOwnerId = Objects.requireNonNull(internalOwnerId, "internalOwnerId");
        this.snapshotType = Objects.requireNonNull(snapshotType, "snapshotType");
        this.deliveryGate = Objects.requireNonNull(deliveryGate, "deliveryGate");
        this.checkGatePerListener = checkGatePerListener;
        this.listenerFailureHandler = listenerFailureHandler;
        this.internalOwner = this.eventBroker.pluginOwner(this.internalOwnerId);
    }

    /**
     * Attaches a session {@link RuntimeEventBroker} and migrates all active subscriptions cleanly.
     *
     * @param broker target session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (lock) {
            if (closed || eventBroker == target) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(internalOwnerId);
            eventBroker = target;
            internalOwner = owner;
            final List<ListenerBinding<S>> existing = List.copyOf(listenerBindings);
            listenerBindings.clear();
            for (final ListenerBinding<S> binding : existing) {
                previousRegistrations.add(binding.registration());
                listenerBindings.add(bindListenerLocked(binding.listener()));
            }
        }
        for (final Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    /**
     * Subscribes {@code listener} to snapshot broadcasts with deduplication and idempotent unsubscribe.
     *
     * @param listener snapshot consumer
     * @return registration handle that removes the listener on close
     */
    public Registration subscribe(final Consumer<S> listener) {
        final Consumer<S> target = Objects.requireNonNull(listener, "listener");
        synchronized (lock) {
            if (closed) {
                return () -> {};
            }
            for (final ListenerBinding<S> existing : listenerBindings) {
                if (existing.listener().equals(target)) {
                    final AtomicBoolean removed = new AtomicBoolean();
                    return () -> {
                        if (removed.compareAndSet(false, true)) {
                            removeListener(target);
                        }
                    };
                }
            }
            listenerBindings.add(bindListenerLocked(target));
        }
        final AtomicBoolean removed = new AtomicBoolean();
        return () -> {
            if (removed.compareAndSet(false, true)) {
                removeListener(target);
            }
        };
    }

    /**
     * Synchronously publishes {@code snapshot} through the active {@link RuntimeEventBroker} when
     * {@code deliveryGate} confirms {@code expectedGeneration} is still current.
     *
     * @param snapshot snapshot to deliver (ignored if {@code null})
     * @param expectedGeneration generation associated with {@code snapshot}
     */
    public void publish(final S snapshot, final long expectedGeneration) {
        if (snapshot == null || expectedGeneration < 0L) {
            return;
        }
        if (!deliveryGate.isCurrent(snapshot, expectedGeneration)) {
            return;
        }
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (closed) {
                return;
            }
            broker = eventBroker;
        }
        if (broker != null) {
            broker.publishRuntimeSync(new SnapshotEvent(this, snapshot, expectedGeneration));
        }
    }

    /**
     * Marks this broadcaster closed, detaches all listener registrations, and returns them for teardown.
     *
     * @return detached registrations to close outside caller locks
     */
    public List<Registration> closeAndDetach() {
        final List<Registration> detached = new ArrayList<>();
        synchronized (lock) {
            if (closed) {
                return List.of();
            }
            closed = true;
            for (final ListenerBinding<S> binding : listenerBindings) {
                detached.add(binding.registration());
            }
            listenerBindings.clear();
            eventBroker = null;
            internalOwner = null;
        }
        return detached;
    }

    /** Marks this broadcaster closed and immediately closes all detached listener registrations. */
    public void close() {
        for (final Registration registration : closeAndDetach()) {
            registration.close();
        }
    }

    private ListenerBinding<S> bindListenerLocked(final Consumer<S> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, SnapshotEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() != this) {
                        return;
                    }
                    final S snapshot = snapshotType.cast(event.snapshot());
                    if (checkGatePerListener && !deliveryGate.isCurrent(snapshot, event.expectedGeneration())) {
                        return;
                    }
                    if (listenerFailureHandler != null) {
                        try {
                            listener.accept(snapshot);
                        } catch (RuntimeException failure) {
                            listenerFailureHandler.accept(failure);
                        }
                    } else {
                        listener.accept(snapshot);
                    }
                });
        return new ListenerBinding<>(listener, registration);
    }

    private void removeListener(final Consumer<S> listener) {
        Registration toClose = null;
        synchronized (lock) {
            final Iterator<ListenerBinding<S>> iterator = listenerBindings.iterator();
            while (iterator.hasNext()) {
                final ListenerBinding<S> binding = iterator.next();
                if (binding.listener().equals(listener)) {
                    iterator.remove();
                    toClose = binding.registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }
}
