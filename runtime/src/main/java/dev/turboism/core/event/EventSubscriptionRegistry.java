package dev.turboism.core.event;

import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Owns the subscription routes of one broker session: registration, deterministic ordering, and
 * the cached dispatch plans derived from them.
 *
 * <p>Two locks protect this state and their order is load-bearing. Callers hold the owner monitor
 * first and enter here second, so a lifecycle transition can never interleave with a registration
 * for the same generation. {@code subscriptionLock} guards every mutation of {@code subscribers}
 * and {@code dispatchPlans}; publications copy a plan under that lock and then deliver outside it.
 *
 * <p>Plans are cached per concrete event type and invalidated on every route change. A cached plan
 * is an immutable snapshot, so a route closed during publication stays visible to the in-flight
 * pass and is skipped by its own {@code active} flag instead.
 */
final class EventSubscriptionRegistry {

    private static final Comparator<EventSubscription<? extends EventBus.TurboismEvent>> SUBSCRIPTION_ORDER =
            Comparator.comparingInt((EventSubscription<? extends EventBus.TurboismEvent> value) ->
                            value.priority().ordinal())
                    .thenComparing(value -> value.owner().pluginId())
                    .thenComparingLong(value -> value.owner().generation())
                    .thenComparingInt(EventSubscription::entrypointOrdinal)
                    .thenComparingInt(EventSubscription::methodOrdinal)
                    .thenComparingLong(EventSubscription::sequence);

    private final Object subscriptionLock = new Object();
    private final AtomicLong sequence = new AtomicLong();
    private final ConcurrentMap<
                    Class<? extends EventBus.TurboismEvent>,
                    CopyOnWriteArrayList<EventSubscription<? extends EventBus.TurboismEvent>>>
            subscribers = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, List<EventSubscription<? extends EventBus.TurboismEvent>>> exactRoutes =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, List<EventSubscription<? extends EventBus.TurboismEvent>>> dispatchPlans =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<EventRouteKey, CopyOnWriteArrayList<EventSubscription<PluginCustomEvent>>>
            customSubscribers = new ConcurrentHashMap<>();
    private final ConcurrentMap<EventRouteKey, List<EventSubscription<PluginCustomEvent>>> customRoutes =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, EventSubscription<? extends EventBus.TurboismEvent>> bySequence =
            new ConcurrentHashMap<>();

    /** Adds one route and returns the handle its owner registration closes. */
    <T extends EventBus.TurboismEvent> EventSubscription<T> register(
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
        return register(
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

    /** Adds one route with explicit remote-async and operation metadata. */
    <T extends EventBus.TurboismEvent> EventSubscription<T> register(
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
        final EventSubscription<T> subscription = new EventSubscription<>(
                sequence.incrementAndGet(),
                Objects.requireNonNull(owner, "owner"),
                Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(priority, "priority"),
                Objects.requireNonNull(threadAffinity, "threadAffinity"),
                entrypointOrdinal,
                methodOrdinal,
                deliverWhileEnabling,
                permissionFiltered,
                replayRetained,
                remoteAsyncDelivery,
                operationId,
                Objects.requireNonNull(listener, "listener"));
        synchronized (subscriptionLock) {
            final CopyOnWriteArrayList<EventSubscription<? extends EventBus.TurboismEvent>> route =
                    subscribers.computeIfAbsent(type, ignored -> new CopyOnWriteArrayList<>());
            route.add(subscription);
            route.sort(SUBSCRIPTION_ORDER);
            bySequence.put(subscription.sequence(), subscription);
            exactRoutes.clear();
            dispatchPlans.clear();
        }
        return subscription;
    }

    /**
     * Deactivates and removes one route, dropping its event type when the route was the last.
     *
     * @return {@code true} when this call removed an active route
     */
    <T extends EventBus.TurboismEvent> boolean remove(final Class<T> type, final EventSubscription<T> subscription) {
        subscription.deactivate();
        bySequence.remove(subscription.sequence(), subscription);
        synchronized (subscriptionLock) {
            final CopyOnWriteArrayList<EventSubscription<? extends EventBus.TurboismEvent>> eventSubscribers =
                    subscribers.get(type);
            if (eventSubscribers == null || !eventSubscribers.remove(subscription)) {
                return false;
            }
            exactRoutes.clear();
            dispatchPlans.clear();
            if (eventSubscribers.isEmpty()) {
                subscribers.remove(type, eventSubscribers);
            }
            return true;
        }
    }

    /** Adds one custom topic route and returns the handle its owner registration closes. */
    EventSubscription<PluginCustomEvent> registerCustom(
            final PluginEventOwnerKey owner,
            final EventRouteKey routeKey,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final boolean deliverWhileEnabling,
            final boolean permissionFiltered,
            final Consumer<PluginCustomEvent> listener) {
        return registerCustom(
                owner,
                routeKey,
                priority,
                threadAffinity,
                entrypointOrdinal,
                methodOrdinal,
                deliverWhileEnabling,
                permissionFiltered,
                false,
                null,
                listener);
    }

    /** Adds one custom topic route with explicit remote-async and operation metadata. */
    EventSubscription<PluginCustomEvent> registerCustom(
            final PluginEventOwnerKey owner,
            final EventRouteKey routeKey,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final boolean deliverWhileEnabling,
            final boolean permissionFiltered,
            final boolean remoteAsyncDelivery,
            final String operationId,
            final Consumer<PluginCustomEvent> listener) {
        final EventRouteKey key = Objects.requireNonNull(routeKey, "routeKey");
        final EventSubscription<PluginCustomEvent> subscription = new EventSubscription<>(
                sequence.incrementAndGet(),
                Objects.requireNonNull(owner, "owner"),
                PluginCustomEvent.class,
                Objects.requireNonNull(priority, "priority"),
                Objects.requireNonNull(threadAffinity, "threadAffinity"),
                entrypointOrdinal,
                methodOrdinal,
                deliverWhileEnabling,
                permissionFiltered,
                false,
                remoteAsyncDelivery,
                operationId,
                Objects.requireNonNull(listener, "listener"));
        synchronized (subscriptionLock) {
            final CopyOnWriteArrayList<EventSubscription<PluginCustomEvent>> route =
                    customSubscribers.computeIfAbsent(key, ignored -> new CopyOnWriteArrayList<>());
            route.add(subscription);
            route.sort(SUBSCRIPTION_ORDER);
            bySequence.put(subscription.sequence(), subscription);
            customRoutes.remove(key);
        }
        return subscription;
    }

    /** Deactivates and removes one custom topic route, dropping its topic when the route was the last. */
    void removeCustom(final EventRouteKey routeKey, final EventSubscription<PluginCustomEvent> subscription) {
        subscription.deactivate();
        bySequence.remove(subscription.sequence(), subscription);
        synchronized (subscriptionLock) {
            final CopyOnWriteArrayList<EventSubscription<PluginCustomEvent>> route = customSubscribers.get(routeKey);
            if (route == null) {
                return;
            }
            route.remove(subscription);
            customRoutes.remove(routeKey);
            if (route.isEmpty()) {
                customSubscribers.remove(routeKey, route);
            }
        }
    }

    /**
     * Deactivates and removes every route owned by one generation.
     *
     * @return distinct typed event classes that lost at least one route
     */
    List<Class<? extends EventBus.TurboismEvent>> removeOwner(final PluginEventOwnerKey owner) {
        final List<Class<? extends EventBus.TurboismEvent>> removedTypes = new ArrayList<>();
        synchronized (subscriptionLock) {
            subscribers.forEach((type, route) -> {
                final boolean removed = route.removeIf(subscription -> {
                    if (!subscription.owner().equals(owner)) {
                        return false;
                    }
                    subscription.deactivate();
                    bySequence.remove(subscription.sequence(), subscription);
                    return true;
                });
                if (removed) {
                    removedTypes.add(type);
                }
                if (route.isEmpty()) {
                    subscribers.remove(type, route);
                }
            });
            customSubscribers.forEach((topic, route) -> {
                route.removeIf(subscription -> {
                    if (!subscription.owner().equals(owner)) {
                        return false;
                    }
                    subscription.deactivate();
                    bySequence.remove(subscription.sequence(), subscription);
                    return true;
                });
                if (route.isEmpty()) {
                    customSubscribers.remove(topic, route);
                }
            });
            exactRoutes.clear();
            dispatchPlans.clear();
            customRoutes.clear();
        }
        return List.copyOf(removedTypes);
    }

    /** Returns the topic routes registered for one custom envelope event topic. */
    List<EventSubscription<PluginCustomEvent>> customRoute(final EventRouteKey routeKey) {
        final List<EventSubscription<PluginCustomEvent>> cached = customRoutes.get(routeKey);
        if (cached != null) {
            return cached;
        }
        synchronized (subscriptionLock) {
            final List<EventSubscription<PluginCustomEvent>> current = customRoutes.get(routeKey);
            if (current != null) {
                return current;
            }
            final CopyOnWriteArrayList<EventSubscription<PluginCustomEvent>> route = customSubscribers.get(routeKey);
            final List<EventSubscription<PluginCustomEvent>> snapshot = route == null ? List.of() : List.copyOf(route);
            customRoutes.put(routeKey, snapshot);
            return snapshot;
        }
    }

    /** Returns the exact-type routes registered for one concrete event class. */
    List<EventSubscription<? extends EventBus.TurboismEvent>> exactRoute(final Class<?> concreteType) {
        final List<EventSubscription<? extends EventBus.TurboismEvent>> cached = exactRoutes.get(concreteType);
        if (cached != null) {
            return cached;
        }
        synchronized (subscriptionLock) {
            final List<EventSubscription<? extends EventBus.TurboismEvent>> current = exactRoutes.get(concreteType);
            if (current != null) {
                return current;
            }
            final CopyOnWriteArrayList<EventSubscription<? extends EventBus.TurboismEvent>> route =
                    subscribers.get(concreteType);
            final List<EventSubscription<? extends EventBus.TurboismEvent>> snapshot =
                    route == null ? List.of() : List.copyOf(route);
            exactRoutes.put(concreteType, snapshot);
            return snapshot;
        }
    }

    /**
     * Returns the ordered plan for one concrete event class: every route whose registered type is
     * assignable from it. The plan is cached because publication runs per event and the route set
     * changes only on registration or removal.
     */
    List<EventSubscription<? extends EventBus.TurboismEvent>> dispatchPlan(final Class<?> concreteType) {
        final List<EventSubscription<? extends EventBus.TurboismEvent>> cached = dispatchPlans.get(concreteType);
        if (cached != null) {
            return cached;
        }
        synchronized (subscriptionLock) {
            final List<EventSubscription<? extends EventBus.TurboismEvent>> current = dispatchPlans.get(concreteType);
            if (current != null) {
                return current;
            }
            final List<EventSubscription<? extends EventBus.TurboismEvent>> planned = subscribers.entrySet().stream()
                    .filter(entry -> entry.getKey().isAssignableFrom(concreteType))
                    .flatMap(entry -> entry.getValue().stream())
                    .sorted(SUBSCRIPTION_ORDER)
                    .toList();
            dispatchPlans.put(concreteType, planned);
            return planned;
        }
    }

    /** Returns every route owned by one generation, in deterministic subscription order. */
    List<EventSubscription<? extends EventBus.TurboismEvent>> routesOf(final PluginEventOwnerKey owner) {
        return subscribers.values().stream()
                .flatMap(List::stream)
                .filter(subscription -> subscription.owner().equals(owner))
                .sorted(SUBSCRIPTION_ORDER)
                .toList();
    }

    /** Looks up an active route owned by {@code owner} by its unique registration sequence ID. */
    EventSubscription<? extends EventBus.TurboismEvent> findBySequence(
            final PluginEventOwnerKey owner, final long routeId) {
        if (routeId <= 0L) {
            return null;
        }
        final EventSubscription<? extends EventBus.TurboismEvent> subscription = bySequence.get(routeId);
        if (subscription == null
                || !subscription.active()
                || !subscription.owner().equals(owner)) {
            return null;
        }
        return subscription;
    }

    /** Clears slow-delivery quarantine on every typed and custom route owned by one generation. */
    int clearQuarantine(final PluginEventOwnerKey owner) {
        int cleared = 0;
        for (CopyOnWriteArrayList<EventSubscription<? extends EventBus.TurboismEvent>> route : subscribers.values()) {
            for (EventSubscription<? extends EventBus.TurboismEvent> subscription : route) {
                if (subscription.owner().equals(owner) && subscription.clearQuarantine()) {
                    cleared++;
                }
            }
        }
        for (CopyOnWriteArrayList<EventSubscription<PluginCustomEvent>> route : customSubscribers.values()) {
            for (EventSubscription<PluginCustomEvent> subscription : route) {
                if (subscription.owner().equals(owner) && subscription.clearQuarantine()) {
                    cleared++;
                }
            }
        }
        return cleared;
    }
}
