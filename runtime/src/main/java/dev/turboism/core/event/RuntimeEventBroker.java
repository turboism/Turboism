package dev.turboism.core.event;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Session-scoped registry and dispatcher shared by plugin event-bus facades.
 *
 * <p>This type is the stable seam the rest of {@code :runtime} depends on. It owns no routing,
 * mailbox, or diagnostic policy of its own: {@link EventSubscriptionRegistry} owns the routes,
 * {@link EventOwnerGenerations} owns generation lifecycle and mailboxes,
 * {@link EventDeliveryPipeline} owns admission and authorization, and
 * {@link EventDeliveryDiagnostics} owns the report sinks. The broker keeps only the state that
 * spans those collaborators — retained runtime observations, failure advice, and subscription
 * demand listeners — plus the public API that callers already use.
 */
public final class RuntimeEventBroker {

    private static final int DEFAULT_MAILBOX_CAPACITY = 64;
    private static final Duration DEFAULT_SLOW_DELIVERY = Duration.ofSeconds(5);
    private static final int MAX_SYNC_VETO_REENTRANCY_DEPTH = 16;
    private static final String PROGRAMMATIC_FAILURE_BOUNDARY = "event.subscribe";

    private final EventSubscriptionRegistry registry = new EventSubscriptionRegistry();
    private final EventOwnerGenerations generations;
    private final EventDeliveryDiagnostics diagnostics;
    private final EventDeliveryPipeline pipeline;
    private final RuntimeEventContractCatalog contractCatalog = new RuntimeEventContractCatalog();
    private final PublicEventRouteCatalog publicRoutes = new PublicEventRouteCatalog();
    private final Consumer<SubscriberFailure> subscriberFailureSink;
    private final ConcurrentMap<PluginEventOwnerKey, EventFailureInterceptor> failureInterceptors =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, AtomicReference<?>> runtimeObservationBaselines = new ConcurrentHashMap<>();
    private final ConcurrentMap<RetainedEventKey, RetainedRuntimeEvent> retainedRuntimeEvents =
            new ConcurrentHashMap<>();
    private final AtomicLong retainedPublicationOrder = new AtomicLong();
    private final CopyOnWriteArrayList<Consumer<Class<?>>> subscriptionDemandListeners = new CopyOnWriteArrayList<>();
    private final ThreadLocal<Integer> syncVetoDepth = ThreadLocal.withInitial(() -> 0);
    private final boolean synchronousOnly;

    /**
     * Creates a lightweight, thread-free synchronous-only event broker for standalone host sessions
     * before a kernel-managed scheduled broker is attached.
     *
     * @return a synchronous-only runtime event broker
     */
    public static RuntimeEventBroker synchronousOnly() {
        return new RuntimeEventBroker();
    }

    private RuntimeEventBroker() {
        this.synchronousOnly = true;
        this.subscriberFailureSink = ignored -> {};
        this.diagnostics = new EventDeliveryDiagnostics(ignored -> {}, DEFAULT_SLOW_DELIVERY);
        this.generations = new EventOwnerGenerations(null, DEFAULT_MAILBOX_CAPACITY, diagnostics);
        this.pipeline = new EventDeliveryPipeline(null, generations, registry, diagnostics, publicRoutes);
    }

    /**
     * Creates a new {@code RuntimeEventBroker} instance.
     *
     * @param scheduler the scheduler
     */
    public RuntimeEventBroker(final RuntimeScheduler scheduler) {
        this(scheduler, DEFAULT_MAILBOX_CAPACITY, ignored -> {}, ignored -> {});
    }

    RuntimeEventBroker(final RuntimeScheduler scheduler, final int mailboxCapacity) {
        this(scheduler, mailboxCapacity, ignored -> {}, ignored -> {});
    }

    /**
     * Creates a new {@code RuntimeEventBroker} instance.
     *
     * @param scheduler the scheduler
     * @param mailboxCapacity the mailbox capacity
     * @param diagnosticSink the diagnostic sink
     */
    public RuntimeEventBroker(
            final RuntimeScheduler scheduler,
            final int mailboxCapacity,
            final Consumer<DeliveryDiagnostic> diagnosticSink) {
        this(scheduler, mailboxCapacity, diagnosticSink, ignored -> {});
    }

    /**
     * Creates a new {@code RuntimeEventBroker} instance.
     *
     * @param scheduler the scheduler
     * @param mailboxCapacity the mailbox capacity
     * @param diagnosticSink the diagnostic sink
     * @param subscriberFailureSink the subscriber failure sink
     */
    public RuntimeEventBroker(
            final RuntimeScheduler scheduler,
            final int mailboxCapacity,
            final Consumer<DeliveryDiagnostic> diagnosticSink,
            final Consumer<SubscriberFailure> subscriberFailureSink) {
        this(scheduler, mailboxCapacity, diagnosticSink, subscriberFailureSink, DEFAULT_SLOW_DELIVERY);
    }

    /**
     * Creates a session-scoped event broker with explicit diagnostic sinks and slow-delivery
     * threshold.
     *
     * @param scheduler runtime scheduler owning asynchronous delivery drains
     * @param mailboxCapacity maximum queued deliveries per plugin generation
     * @param diagnosticSink sink receiving structured delivery diagnostics
     * @param subscriberFailureSink sink receiving structured subscriber failure records
     * @param slowDeliveryThreshold duration past which a subscriber delivery reports
     *     {@link DeliveryDiagnostic.Code#SUBSCRIBER_SLOW}
     */
    public RuntimeEventBroker(
            final RuntimeScheduler scheduler,
            final int mailboxCapacity,
            final Consumer<DeliveryDiagnostic> diagnosticSink,
            final Consumer<SubscriberFailure> subscriberFailureSink,
            final Duration slowDeliveryThreshold) {
        final RuntimeScheduler value = Objects.requireNonNull(scheduler, "scheduler");
        if (mailboxCapacity < 1) {
            throw new IllegalArgumentException("mailboxCapacity must be positive");
        }
        this.synchronousOnly = false;
        this.subscriberFailureSink = Objects.requireNonNull(subscriberFailureSink, "subscriberFailureSink");
        this.diagnostics = new EventDeliveryDiagnostics(diagnosticSink, slowDeliveryThreshold);
        this.generations = new EventOwnerGenerations(value, mailboxCapacity, diagnostics);
        this.pipeline = new EventDeliveryPipeline(value, generations, registry, diagnostics, publicRoutes);
    }

    /**
     * Returns true when this broker is a standalone synchronous-only session broker.
     *
     * @return {@code true} if this broker is synchronous-only, otherwise {@code false}
     */
    public boolean isSynchronousOnly() {
        return synchronousOnly;
    }

    /**
     * Returns the configured slow-delivery threshold for subscriber callbacks in this broker.
     *
     * @return non-null slow-delivery threshold duration
     */
    public Duration slowDeliveryThreshold() {
        return diagnostics.slowDeliveryThreshold();
    }

    /**
     * Returns the unique route sequence ID of the event subscription currently being delivered on
     * this thread, or {@code 0L} when called outside an asynchronous delivery turn.
     *
     * @return positive route sequence ID during delivery, or {@code 0L}
     */
    public static long currentDeliveryRouteId() {
        return EventDeliveryPipeline.currentDeliveryRouteId();
    }

    /**
     * Reports an uncaught failure raised inside a remote one-way asynchronous subscriber callback
     * (such as an out-of-process Python event handler) into this broker's delivery diagnostics.
     *
     * @param owner plugin generation key that owns the failing subscriber
     * @param eventTypeName concrete binary class name of the delivered event
     */
    public void reportAsyncSubscriberFailure(final PluginEventOwnerKey owner, final String eventTypeName) {
        reportAsyncSubscriberFailure(owner, eventTypeName, 0L, -1, null, null);
    }

    /**
     * Reports an uncaught failure raised inside a remote one-way asynchronous subscriber callback
     * into both delivery diagnostics and the structured subscriber failure sink.
     *
     * @param owner plugin generation key that owns the failing subscriber
     * @param eventTypeName concrete binary class name of the delivered event
     * @param routeId optional route sequence ID from {@code CB_DIAG}, or {@code <= 0} if absent
     * @param callbackId optional remote callback ID, or {@code < 0} if absent
     * @param exceptionType remote exception type name (e.g. Python {@code errType}), or {@code null}
     * @param message optional error message detail, or {@code null}
     */
    public void reportAsyncSubscriberFailure(
            final PluginEventOwnerKey owner,
            final String eventTypeName,
            final long routeId,
            final int callbackId,
            final String exceptionType,
            final String message) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        if (eventTypeName == null || eventTypeName.isBlank()) {
            return;
        }
        if (generations.find(key) == null) {
            return;
        }
        diagnostics.reportAsyncSubscriberFailed(key, eventTypeName);
        final EventSubscription<? extends EventBus.TurboismEvent> route =
                routeId > 0L ? registry.findBySequence(key, routeId) : null;
        final String operationId;
        if (route != null && route.operationId() != null && !route.operationId().isBlank()) {
            operationId = route.operationId();
        } else if (callbackId >= 0) {
            operationId = PROGRAMMATIC_FAILURE_BOUNDARY + "#cb" + callbackId;
        } else {
            operationId = PROGRAMMATIC_FAILURE_BOUNDARY;
        }
        final String resolvedExceptionType = exceptionType != null && !exceptionType.isBlank()
                ? exceptionType.trim()
                : "PythonAsyncCallbackException";
        recordSubscriberFailure(key, operationId, eventTypeName, resolvedExceptionType, false, message);
    }

    /**
     * Reports a slow remote one-way asynchronous subscriber callback when {@code elapsedNanos}
     * meets or exceeds {@link #slowDeliveryThreshold()}, reusing the broker's per-route
     * de-duplication set.
     *
     * @param owner plugin generation key that owns the slow subscriber
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds
     */
    public void reportAsyncSubscriberSlow(
            final PluginEventOwnerKey owner, final String eventTypeName, final long elapsedNanos) {
        reportAsyncSubscriberDuration(owner, eventTypeName, elapsedNanos, 0L);
    }

    /**
     * Reports the completion duration of a remote one-way asynchronous subscriber callback.
     *
     * <p>When {@code routeId} resolves to an active route owned by {@code owner}, slow streaks and
     * quarantine transitions are evaluated on that exact route (resetting on timely completions and
     * quarantining non-critical routes after consecutive overruns). When {@code routeId} is absent
     * ({@code <= 0}) or the route is no longer active, falls back to deduplicated slow reporting.</p>
     *
     * @param owner plugin generation key that owns the subscriber
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds
     * @param routeId optional route sequence ID from {@code CB_DIAG}, or {@code <= 0} if absent
     */
    public void reportAsyncSubscriberDuration(
            final PluginEventOwnerKey owner, final String eventTypeName, final long elapsedNanos, final long routeId) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        if (eventTypeName == null || eventTypeName.isBlank() || elapsedNanos < 0L) {
            return;
        }
        if (generations.find(key) == null) {
            return;
        }
        if (routeId > 0L) {
            final EventSubscription<? extends EventBus.TurboismEvent> route = registry.findBySequence(key, routeId);
            if (route != null) {
                final Class<?> resolvedType =
                        RuntimeEventContractCatalog.resolveCompatibleEventType(eventTypeName, route.type());
                final boolean criticalEvent = RuntimeEventContractCatalog.isCritical(route.type())
                        || RuntimeEventContractCatalog.isCritical(resolvedType);
                diagnostics.recordRemoteDeliveryDuration(
                        key, route, resolvedType.getName(), criticalEvent, elapsedNanos);
                return;
            }
        }
        diagnostics.reportSlowDeliveryIfOverrun(key, eventTypeName, elapsedNanos);
    }

    /**
     * Validates shared public event payload classes before plugin code is initialized.
     *
     * @param descriptor the descriptor
     */
    public void preflight(final PluginDescriptor descriptor) {
        publicRoutes.preflight(descriptor);
    }

    /**
     * Returns session-scoped mutable observation state owned by Runtime rather than any plugin
     * generation. The key type identifies one observation family and must be shared-parent code.
     *
     * @param <T> the element or value type
     * @param keyType the key type
     * @return the observation baseline
     */
    // Map keys are Class<T> tokens paired with matching AtomicReference<T> baselines.
    @SuppressWarnings("unchecked")
    public <T> AtomicReference<T> observationBaseline(final Class<T> keyType) {
        Objects.requireNonNull(keyType, "keyType");
        return (AtomicReference<T>)
                runtimeObservationBaselines.computeIfAbsent(keyType, ignored -> new AtomicReference<>());
    }

    /**
     * Registers a runtime-internal demand listener notified after each typed subscription is added,
     * unregistered via {@link Registration#close()}, or removed when its owner begins closing.
     * Listeners receive the subscribed (possibly root/supertype) event type and decide whether
     * observation demand changed — for example the selection and performance observers park
     * themselves while no subscription can receive their events. Notifications always run outside
     * {@code subscriptionLock} and owner monitors. Listener failures are diagnosed as subscriber
     * failures and never abort registration or cleanup.
     *
     * @param listener the listener
     */
    public void addSubscriptionDemandListener(final Consumer<Class<?>> listener) {
        subscriptionDemandListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * True when at least one active subscription could receive deliveries of {@code eventType}
     * — that is, a subscription whose registered type is assignable from the concrete type.
     * This is a demand probe only; delivery-time permission filtering still applies per owner.
     *
     * @param eventType the event type
     * @return {@code true} if has observers for
     */
    public boolean hasObserversFor(final Class<? extends EventBus.TurboismEvent> eventType) {
        Objects.requireNonNull(eventType, "eventType");
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription : registry.dispatchPlan(eventType)) {
            if (subscription.active()) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when at least one active subscription is registered specifically for {@code eventType}
     * (excluding broader supertype subscriptions). Used by runtime publishers to emit legacy
     * compatibility records only when an exact subscriber is listening.
     *
     * @param eventType concrete event class to probe for exact subscriptions
     * @return {@code true} when at least one active exact subscription exists for {@code eventType}
     */
    public boolean hasExactObserversFor(final Class<? extends EventBus.TurboismEvent> eventType) {
        Objects.requireNonNull(eventType, "eventType");
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription : registry.exactRoute(eventType)) {
            if (subscription.active()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Binds the permission checker a plugin-facing facade was granted to an event
     * owner. Bound owners are filtered per delivered concrete event type; an owner
     * that never gets a facade binding is a runtime-internal participant (raw broker
     * subscriptions are a compatibility seam not exposed through the public SDK)
     * and delivers unfiltered.
     */
    void bindOwnerPermissions(final PluginEventOwnerKey owner, final PermissionChecker permissionChecker) {
        pipeline.bindOwnerPermissions(owner, permissionChecker);
    }

    /**
     * Admits one inactive plugin generation whose subscriptions can be staged before activation.
     *
     * @param pluginId the plugin id
     * @return the admit
     */
    public Owner admit(final String pluginId) {
        return admit(Requirements.text(pluginId, "pluginId"), null);
    }

    /**
     * Admits one generation and registers its descriptor-declared public event contracts.
     *
     * @param descriptor the descriptor
     * @return the admit
     */
    public Owner admit(final PluginDescriptor descriptor) {
        final PluginDescriptor value = Objects.requireNonNull(descriptor, "descriptor");
        return admit(Requirements.text(value.id(), "descriptor.id"), value);
    }

    private Owner admit(final String id, final PluginDescriptor descriptor) {
        final PluginEventOwnerKey key = generations.nextGeneration(id);
        final EventOwnerGenerations.OwnerMailbox mailbox = generations.register(key);
        try {
            if (descriptor != null) {
                publicRoutes.admit(key, descriptor);
            }
            return new Owner(this, key);
        } catch (RuntimeException | Error failure) {
            generations.unregister(key, mailbox);
            throw failure;
        }
    }

    /**
     * Returns the active generation-zero owner shared by plugin contexts and integrations.
     *
     * @param pluginId the plugin id
     * @return the plugin owner
     */
    public PluginEventOwnerKey pluginOwner(final String pluginId) {
        final PluginEventOwnerKey key = new PluginEventOwnerKey(Requirements.text(pluginId, "pluginId"), 0L);
        generations.registerActive(key);
        return key;
    }

    /**
     * Registers a typed subscription owned by an exact active plugin generation.
     *
     * @param <T> the element or value type
     * @param owner the owner
     * @param type the type
     * @param listener the listener
     * @return the subscribe
     */
    public <T extends EventBus.TurboismEvent> Registration subscribe(
            final PluginEventOwnerKey owner, final Class<T> type, final Consumer<T> listener) {
        return subscribe(owner, type, EventPriority.NORMAL, EventThreadAffinity.ASYNC, listener);
    }

    /**
     * Registers a priority-ordered typed subscription owned by an exact active plugin generation.
     *
     * @param owner active plugin generation key that owns the subscription
     * @param type event class or supertype to subscribe to
     * @param priority dispatch priority for {@code listener}
     * @param listener event callback invoked when matching events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     * @param <T> the element or value type
     */
    public <T extends EventBus.TurboismEvent> Registration subscribe(
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final Consumer<T> listener) {
        return subscribe(owner, type, priority, EventThreadAffinity.ASYNC, listener);
    }

    /**
     * Registers a priority-ordered typed subscription with explicit {@link EventThreadAffinity}.
     *
     * @param owner active plugin generation key that owns the subscription
     * @param type event class or supertype to subscribe to
     * @param priority dispatch priority for {@code listener}
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param listener event callback invoked when matching events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     * @param <T> the element or value type
     */
    public <T extends EventBus.TurboismEvent> Registration subscribe(
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<T> listener) {
        return subscribe(owner, type, priority, threadAffinity, false, listener);
    }

    <T extends EventBus.TurboismEvent> Registration subscribe(
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final boolean remoteAsyncDelivery,
            final Consumer<T> listener) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, effectiveAffinity);
        publicRoutes.requireSubscription(key, type);
        return subscribe(
                key,
                type,
                Objects.requireNonNull(priority, "priority"),
                effectiveAffinity,
                0,
                0,
                true,
                true,
                true,
                remoteAsyncDelivery,
                PROGRAMMATIC_FAILURE_BOUNDARY,
                wrapProgrammaticListener(key, PROGRAMMATIC_FAILURE_BOUNDARY, listener));
    }

    /**
     * Registers a priority-ordered subscription for contracted custom envelope events exported by
     * {@code providerId} under {@code eventId}.
     *
     * @param owner active or staged plugin generation key that owns the subscription
     * @param providerId reverse-domain plugin identifier of the declaring provider
     * @param eventId stable lowercase event identifier declared in {@code eventImports}
     * @param priority dispatch priority for {@code listener}
     * @param listener event callback invoked when matching custom events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    public Registration subscribeCustom(
            final PluginEventOwnerKey owner,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final Consumer<PluginCustomEvent> listener) {
        return subscribeCustom(owner, providerId, eventId, priority, EventThreadAffinity.ASYNC, listener);
    }

    /**
     * Registers a priority-ordered subscription with explicit {@link EventThreadAffinity} for
     * contracted custom envelope events exported by {@code providerId} under {@code eventId}.
     *
     * @param owner active or staged plugin generation key that owns the subscription
     * @param providerId reverse-domain plugin identifier of the declaring provider
     * @param eventId stable lowercase event identifier declared in {@code eventImports}
     * @param priority dispatch priority for {@code listener}
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param listener event callback invoked when matching custom events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    public Registration subscribeCustom(
            final PluginEventOwnerKey owner,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<PluginCustomEvent> listener) {
        return subscribeCustom(owner, providerId, eventId, priority, threadAffinity, false, listener);
    }

    Registration subscribeCustom(
            final PluginEventOwnerKey owner,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final boolean remoteAsyncDelivery,
            final Consumer<PluginCustomEvent> listener) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        final EventRouteKey routeKey =
                new EventRouteKey(Requirements.text(providerId, "providerId"), Requirements.text(eventId, "eventId"));
        final EventPriority effectivePriority = Objects.requireNonNull(priority, "priority");
        final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        final Consumer<PluginCustomEvent> callback =
                wrapProgrammaticListener(key, PROGRAMMATIC_FAILURE_BOUNDARY, listener);
        publicRoutes.requireCustomSubscription(key, routeKey.providerId(), routeKey.eventId());
        final EventSubscription<PluginCustomEvent> subscription;
        synchronized (generations.require(key).monitor()) {
            generations.requireSubscribable(key);
            subscription = registry.registerCustom(
                    key,
                    routeKey,
                    effectivePriority,
                    effectiveAffinity,
                    0,
                    0,
                    true,
                    true,
                    remoteAsyncDelivery,
                    PROGRAMMATIC_FAILURE_BOUNDARY,
                    callback);
        }
        return () -> registry.removeCustom(routeKey, subscription);
    }

    /**
     * Registers a runtime-internal subscription without plugin permission filtering or retained replay.
     *
     * @param <T> event type
     * @param owner internal owner key
     * @param type concrete event class
     * @param priority dispatch priority
     * @param listener event callback
     * @return registration handle that detaches this subscription when closed
     */
    public <T extends EventBus.TurboismEvent> Registration subscribeInternal(
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final Consumer<T> listener) {
        return subscribe(
                owner,
                type,
                Objects.requireNonNull(priority, "priority"),
                EventThreadAffinity.ASYNC,
                0,
                0,
                false,
                false,
                false,
                listener);
    }

    /**
     * Registers a runtime-internal subscription without plugin permission filtering and replays
     * matching retained runtime events in publication order when {@code owner} is active.
     *
     * @param <T> event type
     * @param owner internal owner key
     * @param type concrete event class
     * @param priority dispatch priority
     * @param listener event callback
     * @return registration handle that detaches this subscription when closed
     */
    public <T extends EventBus.TurboismEvent> Registration subscribeInternalRetained(
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final EventPriority priority,
            final Consumer<T> listener) {
        return subscribe(
                owner,
                type,
                Objects.requireNonNull(priority, "priority"),
                EventThreadAffinity.ASYNC,
                0,
                0,
                false,
                false,
                true,
                listener);
    }

    /**
     * Registers a deterministically ordered adapter subscription for a legacy hook.
     *
     * @param <T> the element or value type
     * @param owner the owner
     * @param type the type
     * @param entrypointOrdinal the entrypoint ordinal
     * @param methodOrdinal the method ordinal
     * @param listener the listener
     * @return the subscribe adapter
     */
    public <T extends EventBus.TurboismEvent> Registration subscribeAdapter(
            final PluginEventOwnerKey owner,
            final Class<T> type,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final Consumer<T> listener) {
        // Legacy hook adapters are already permission-gated when the registry builds
        // them (intercept/observe flags); they must not be filtered again at delivery.
        return subscribe(
                owner,
                type,
                EventPriority.NORMAL,
                EventThreadAffinity.ASYNC,
                entrypointOrdinal,
                methodOrdinal,
                false,
                false,
                true,
                listener);
    }

    private <T extends EventBus.TurboismEvent> Registration subscribe(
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
        return subscribe(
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

    private <T extends EventBus.TurboismEvent> Registration subscribe(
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
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        final EventOwnerGenerations.OwnerMailbox mailbox = generations.require(key);
        final EventSubscription<T> subscription;
        final OwnerLifecycle lifecycleAtRegistration;
        // The owner monitor is held across registration and lifecycle snapshot so a lifecycle
        // transition cannot interleave with the route or fail a post-unlock owner lookup.
        synchronized (mailbox.monitor()) {
            generations.requireSubscribable(mailbox);
            subscription = registry.register(
                    key,
                    type,
                    priority,
                    threadAffinity,
                    entrypointOrdinal,
                    methodOrdinal,
                    deliverWhileEnabling,
                    permissionFiltered,
                    replayRetained,
                    remoteAsyncDelivery,
                    operationId,
                    listener);
            lifecycleAtRegistration = mailbox.lifecycle();
        }
        if (replayRetained && lifecycleAtRegistration == OwnerLifecycle.ACTIVE) {
            replayRetained(subscription);
        }
        notifySubscriptionDemand(type);
        return () -> {
            if (registry.remove(type, subscription)) {
                notifySubscriptionDemand(type);
            }
        };
    }

    private void notifySubscriptionDemand(final Class<?> subscribedType) {
        for (Consumer<Class<?>> listener : subscriptionDemandListeners) {
            try {
                listener.accept(subscribedType);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                diagnostics.report(
                        EventDeliveryDiagnostics.internalOwner(),
                        subscribedType.getName(),
                        DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
            }
        }
    }

    /**
     * Registers validated annotated subscribers for an exact plugin generation.
     *
     * @param owner the owner
     * @param descriptors the descriptors
     * @return the register annotated
     */
    public List<Registration> registerAnnotated(
            final PluginEventOwnerKey owner, final List<EventSubscriberDescriptor> descriptors) {
        return registerAnnotated(owner, descriptors, List.of());
    }

    /**
     * Registers a single validated subscriber descriptor for an exact plugin generation without
     * replacing any existing entrypoint failure advice bound to {@code owner}.
     */
    Registration registerDescriptor(final PluginEventOwnerKey owner, final EventSubscriberDescriptor descriptor) {
        final EventSubscriberDescriptor target = Objects.requireNonNull(descriptor, "descriptor");
        return registerDescriptor(owner, target, target.isBridged());
    }

    /**
     * Registers a single validated subscriber descriptor for an exact plugin generation without
     * replacing any existing entrypoint failure advice bound to {@code owner}, honoring an
     * explicit {@code remoteAsyncDelivery} flag in addition to {@link EventSubscriberDescriptor#isBridged()}.
     */
    Registration registerDescriptor(
            final PluginEventOwnerKey owner,
            final EventSubscriberDescriptor descriptor,
            final boolean remoteAsyncDelivery) {
        final PluginEventOwnerKey key = generations.requireSubscribable(owner);
        final EventSubscriberDescriptor target = Objects.requireNonNull(descriptor, "descriptor");
        if (target.isCustomEvent()) {
            publicRoutes.requireCustomSubscription(key, target.customProviderId(), target.customEventId());
        } else {
            publicRoutes.requireSubscription(key, target.eventType());
        }
        return subscribeDescriptor(
                key, target, new EventSubscriberInvoker(), remoteAsyncDelivery || target.isBridged());
    }

    /**
     * Registers subscribers and their entrypoint failure advice for one plugin generation.
     *
     * @param owner the owner
     * @param descriptors the descriptors
     * @param entrypoints the entrypoints
     * @return the register annotated
     */
    public List<Registration> registerAnnotated(
            final PluginEventOwnerKey owner,
            final List<EventSubscriberDescriptor> descriptors,
            final List<?> entrypoints) {
        final PluginEventOwnerKey key = generations.requireSubscribable(owner);
        final List<EventSubscriberDescriptor> values = List.copyOf(Objects.requireNonNull(descriptors, "descriptors"));
        for (EventSubscriberDescriptor descriptor : values) {
            if (descriptor.isCustomEvent()) {
                publicRoutes.requireCustomSubscription(key, descriptor.customProviderId(), descriptor.customEventId());
            } else {
                publicRoutes.requireSubscription(key, descriptor.eventType());
            }
        }
        final EventFailureInterceptor interceptor = new EventFailureInterceptor(entrypoints);
        failureInterceptors.put(key, interceptor);
        final EventSubscriberInvoker invoker = new EventSubscriberInvoker();
        final List<Registration> registrations = new java.util.ArrayList<>(values.size());
        try {
            for (EventSubscriberDescriptor descriptor : values) {
                registrations.add(subscribeDescriptor(key, descriptor, invoker));
            }
            return List.copyOf(registrations);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            for (int index = registrations.size() - 1; index >= 0; index--) {
                try {
                    registrations.get(index).close();
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                }
            }
            throw failure;
        }
    }

    /**
     * Invokes Runtime-owned synchronous cancellable float transforms in deterministic order.
     *
     * <p>Subscribers may either replace the candidate value or veto the write via
     * {@link dev.turboism.sdk.event.CancellableEvent#cancel(String)}. On the first valid veto,
     * delivery short-circuits immediately and returns the retained cancellation reason. Non-finite
     * candidate values restore the preceding checkpoint.</p>
     *
     * @param eventType concrete transform event state to route
     * @param initialValue initial candidate before subscribers
     * @param eventFactory opens one callback-scoped event from the current candidate
     * @param candidate extracts the candidate after a successful callback
     * @return the final valid candidate or retained cancellation reason
     */
    public TransformResult<Float> publishRuntimeCancellableTransform(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final float initialValue,
            final java.util.function.Function<Float, ? extends TransformCallback> eventFactory,
            final java.util.function.Function<EventBus.TurboismEvent, Float> candidate) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(eventFactory, "eventFactory");
        Objects.requireNonNull(candidate, "candidate");
        return publishRuntimeCancellableTransform(
                eventType, Float.valueOf(initialValue), eventFactory, candidate, Float::isFinite);
    }

    /**
     * Invokes Runtime-owned synchronous cancellable reference transforms with checkpoint and veto
     * semantics.
     *
     * <p>Each subscriber is checked for active registration before invocation. On the first valid
     * veto, delivery short-circuits immediately. A veto recorded before a subscriber throws a
     * non-fatal exception is retained; fatal VM errors propagate. A thread-local reentrancy depth
     * limit prevents infinite synchronous veto cycles. A type whose dispatch plan is empty returns
     * {@code initialValue} uncancelled without touching that depth, so an unobserved write costs a
     * single cached route lookup.</p>
     *
     * @param eventType concrete transform event state to route
     * @param initialValue initial candidate before subscribers
     * @param eventFactory opens one callback-scoped event from the current candidate
     * @param candidate extracts the candidate after a successful callback
     * @param validator accepts or rejects extracted candidate values
     * @param <T> candidate value type
     * @return the final valid candidate or retained cancellation reason
     */
    public <T> TransformResult<T> publishRuntimeCancellableTransform(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final T initialValue,
            final java.util.function.Function<T, ? extends TransformCallback> eventFactory,
            final java.util.function.Function<EventBus.TurboismEvent, T> candidate,
            final java.util.function.Predicate<T> validator) {
        Objects.requireNonNull(eventType, "eventType");
        RuntimeEventContractCatalog.requireSyncInterceptDispatchAllowed(eventType);
        Objects.requireNonNull(initialValue, "initialValue");
        Objects.requireNonNull(eventFactory, "eventFactory");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(validator, "validator");
        final List<EventSubscription<? extends EventBus.TurboismEvent>> plan = registry.dispatchPlan(eventType);
        if (!hasActiveSubscription(plan)) {
            return new TransformResult<>(initialValue, java.util.Optional.empty());
        }
        final int depth = syncVetoDepth.get();
        if (depth >= MAX_SYNC_VETO_REENTRANCY_DEPTH) {
            diagnostics.report(
                    EventDeliveryDiagnostics.internalOwner(),
                    eventType.getName(),
                    DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
            return new TransformResult<>(initialValue, java.util.Optional.empty());
        }
        syncVetoDepth.set(depth + 1);
        try {
            T current = initialValue;
            for (EventSubscription<? extends EventBus.TurboismEvent> subscription : plan) {
                if (!subscription.active()) {
                    continue;
                }
                final EventOwnerGenerations.OwnerMailbox owner = generations.find(subscription.owner());
                if (owner == null
                        || !pipeline.mayDeliver(subscription, eventType)
                        || !owner.beginSynchronousDeliverySnapshot(subscription)) {
                    continue;
                }
                final long startedNanos = System.nanoTime();
                String retainedVeto = null;
                try {
                    try (TransformCallback callback =
                            Objects.requireNonNull(eventFactory.apply(current), "eventFactory result")) {
                        final EventBus.TurboismEvent event =
                                Objects.requireNonNull(callback.event(), "transform event");
                        requireCompatibleTransformEvent(eventType, subscription, event);
                        try {
                            subscription.deliverDispatched(event);
                            if (event instanceof dev.turboism.sdk.event.CancellableEvent cancellable
                                    && cancellable.isCancelled()) {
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
                                    owner.key(), eventType.getName(), DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
                            if (event instanceof dev.turboism.sdk.event.CancellableEvent cancellable
                                    && cancellable.isCancelled()) {
                                retainedVeto = cancellable.cancellationReason().orElse(eventType.getName());
                            }
                        }
                    }
                } finally {
                    owner.deliveryFinished();
                    diagnostics.reportSlowDeliveryIfOverrun(owner.key(), eventType, startedNanos);
                }
                if (retainedVeto != null) {
                    return new TransformResult<>(current, java.util.Optional.of(retainedVeto));
                }
            }
            return new TransformResult<>(current, java.util.Optional.empty());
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

    /**
     * Invokes Runtime-owned synchronous cancellable subscribers and returns the retained veto.
     *
     * <p>Each subscriber receives its own event instance created by {@code eventFactory} and is
     * delivered on the caller's thread, so a veto is observed before the protected operation runs.
     * Delivery short-circuits on the first valid veto, skips subscriptions closed during delivery,
     * preserves a veto recorded before a non-fatal subscriber failure, and enforces a thread-local
     * reentrancy depth limit.</p>
     *
     * @param eventType concrete cancellable event state to route
     * @param eventFactory creates one event per subscriber
     * @return the retained cancellation reason, or empty when no subscriber vetoed
     */
    public java.util.Optional<String> publishRuntimeCancellable(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final java.util.function.Supplier<? extends dev.turboism.sdk.event.CancellableEvent> eventFactory) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(eventFactory, "eventFactory");
        return publishRuntimeCancellableScoped(eventType, () -> {
            final dev.turboism.sdk.event.CancellableEvent event =
                    Objects.requireNonNull(eventFactory.get(), "eventFactory result");
            return new CancellableCallback() {
                @Override
                public dev.turboism.sdk.event.CancellableEvent event() {
                    return event;
                }

                @Override
                public void close() {}
            };
        });
    }

    /**
     * Invokes Runtime-owned synchronous cancellable subscribers using a Runtime-owned
     * {@link CancellableCallback} scope per subscriber.
     *
     * <p>Each callback scope is closed immediately after the subscriber returns or throws,
     * preventing retained event references from mutating cancellation state outside the callback
     * window. Delivery short-circuits on the first valid veto, checks {@code subscription.active()}
     * before each subscriber, preserves any veto recorded before a non-fatal exception, and
     * enforces a thread-local reentrancy depth limit. A type whose dispatch plan is empty returns
     * no veto without touching that depth, so an unobserved operation costs a single cached route
     * lookup.</p>
     *
     * @param eventType concrete cancellable event state to route
     * @param callbackFactory opens one callback scope per subscriber
     * @return the retained cancellation reason, or empty when no subscriber vetoed
     */
    public java.util.Optional<String> publishRuntimeCancellableScoped(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final java.util.function.Supplier<? extends CancellableCallback> callbackFactory) {
        Objects.requireNonNull(eventType, "eventType");
        RuntimeEventContractCatalog.requireSyncInterceptDispatchAllowed(eventType);
        Objects.requireNonNull(callbackFactory, "callbackFactory");
        final List<EventSubscription<? extends EventBus.TurboismEvent>> plan = registry.dispatchPlan(eventType);
        if (!hasActiveSubscription(plan)) {
            return java.util.Optional.empty();
        }
        final int depth = syncVetoDepth.get();
        if (depth >= MAX_SYNC_VETO_REENTRANCY_DEPTH) {
            diagnostics.report(
                    EventDeliveryDiagnostics.internalOwner(),
                    eventType.getName(),
                    DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
            return java.util.Optional.empty();
        }
        syncVetoDepth.set(depth + 1);
        try {
            for (EventSubscription<? extends EventBus.TurboismEvent> subscription : plan) {
                if (!subscription.active()) {
                    continue;
                }
                final EventOwnerGenerations.OwnerMailbox owner = generations.find(subscription.owner());
                if (owner == null
                        || !pipeline.mayDeliver(subscription, eventType)
                        || !owner.beginSynchronousDeliverySnapshot(subscription)) {
                    continue;
                }
                final long startedNanos = System.nanoTime();
                String retainedVeto = null;
                try {
                    try (CancellableCallback callback =
                            Objects.requireNonNull(callbackFactory.get(), "callbackFactory result")) {
                        final dev.turboism.sdk.event.CancellableEvent event =
                                Objects.requireNonNull(callback.event(), "cancellable event");
                        requireCompatibleTransformEvent(eventType, subscription, event);
                        try {
                            subscription.deliverDispatched(event);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            diagnostics.report(
                                    owner.key(), eventType.getName(), DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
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
                    return java.util.Optional.of(retainedVeto);
                }
            }
            return java.util.Optional.empty();
        } finally {
            if (depth == 0) {
                syncVetoDepth.remove();
            } else {
                syncVetoDepth.set(depth);
            }
        }
    }

    /**
     * Rejects a transform event that does not match the published type or the route's registered
     * type. A mismatched event would otherwise reach a listener that never agreed to receive it.
     */
    private static void requireCompatibleTransformEvent(
            final Class<? extends EventBus.TurboismEvent> eventType,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final EventBus.TurboismEvent event) {
        if (!eventType.isInstance(event) || !subscription.type().isInstance(event)) {
            throw new IllegalArgumentException("Runtime transform factory produced an incompatible event: "
                    + event.getClass().getName());
        }
    }

    /** One callback-scoped Runtime transform event. */
    public interface TransformCallback extends AutoCloseable {
        /**
         * @return the event this callback may transform in place; valid only while the
         *         callback is open
         */
        EventBus.TurboismEvent event();

        @Override
        void close();
    }

    /** One callback-scoped Runtime cancellable event. */
    public interface CancellableCallback extends AutoCloseable {
        /**
         * @return the cancellable event valid only while the callback scope is open
         */
        dev.turboism.sdk.event.CancellableEvent event();

        @Override
        void close();
    }

    /**
     * Outcome of a synchronous cancellable transform chain.
     *
     * @param value the latest valid candidate value before completion or veto
     * @param cancellationReason the retained veto reason, or empty if allowed to proceed
     * @param <T> candidate value type
     */
    public record TransformResult<T>(T value, java.util.Optional<String> cancellationReason) {
        /**
         * Validates non-null components for a transform result.
         *
         * @param value the latest valid candidate value
         * @param cancellationReason the retained veto reason, or empty if allowed
         */
        public TransformResult {
            value = Objects.requireNonNull(value, "value");
            cancellationReason = Objects.requireNonNull(cancellationReason, "cancellationReason");
        }

        /**
         * Returns whether any subscriber vetoed the transform.
         *
         * @return {@code true} if cancelled, {@code false} otherwise
         */
        public boolean isCancelled() {
            return cancellationReason.isPresent();
        }
    }

    private Registration subscribeDescriptor(
            final PluginEventOwnerKey owner,
            final EventSubscriberDescriptor descriptor,
            final EventSubscriberInvoker invoker) {
        return subscribeDescriptor(owner, descriptor, invoker, descriptor.isBridged());
    }

    private Registration subscribeDescriptor(
            final PluginEventOwnerKey owner,
            final EventSubscriberDescriptor descriptor,
            final EventSubscriberInvoker invoker,
            final boolean remoteAsyncDelivery) {
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(descriptor.eventType(), descriptor.threadAffinity());
        final String operationId = descriptor.failureBoundary();
        if (descriptor.isCustomEvent()) {
            final EventRouteKey routeKey = new EventRouteKey(descriptor.customProviderId(), descriptor.customEventId());
            final EventSubscription<PluginCustomEvent> subscription;
            synchronized (generations.require(owner).monitor()) {
                generations.requireSubscribable(owner);
                subscription = registry.registerCustom(
                        owner,
                        routeKey,
                        descriptor.priority(),
                        descriptor.threadAffinity(),
                        descriptor.entrypointOrdinal(),
                        descriptor.methodOrdinal(),
                        true,
                        true,
                        remoteAsyncDelivery,
                        operationId,
                        event -> invokeSafely(owner, invoker, descriptor, event));
            }
            return () -> registry.removeCustom(routeKey, subscription);
        }
        // Descriptor pairs eventType with a handler already guarded by eventType.cast().
        @SuppressWarnings({"unchecked", "rawtypes"})
        final Registration registration = subscribe(
                owner,
                (Class) descriptor.eventType(),
                descriptor.priority(),
                descriptor.threadAffinity(),
                descriptor.entrypointOrdinal(),
                descriptor.methodOrdinal(),
                true,
                true,
                true,
                remoteAsyncDelivery,
                operationId,
                event -> invokeSafely(owner, invoker, descriptor, event));
        return registration;
    }

    private <T extends EventBus.TurboismEvent> Consumer<T> wrapProgrammaticListener(
            final PluginEventOwnerKey owner, final String operationId, final Consumer<T> listener) {
        final Consumer<T> callback = Objects.requireNonNull(listener, "listener");
        return event -> {
            try {
                callback.accept(event);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                final EventFailureInterceptor interceptor = failureInterceptors.get(owner);
                final boolean advised =
                        interceptor != null && interceptor.intercept(owner.pluginId(), operationId, event, failure);
                recordSubscriberFailure(owner, operationId, event, failure, advised);
                if (failure instanceof RuntimeException runtimeFailure) {
                    throw runtimeFailure;
                }
                if (failure instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException("Event subscriber failed: " + operationId, failure);
            }
        };
    }

    private void invokeSafely(
            final PluginEventOwnerKey owner,
            final EventSubscriberInvoker invoker,
            final EventSubscriberDescriptor descriptor,
            final EventBus.TurboismEvent event) {
        try {
            invoker.invoke(descriptor, event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            final EventFailureInterceptor interceptor = failureInterceptors.get(owner);
            final boolean advised =
                    interceptor != null && interceptor.intercept(owner.pluginId(), descriptor, event, failure);
            recordSubscriberFailure(owner, descriptor.failureBoundary(), event, failure, advised);
            if (failure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Event subscriber failed: " + descriptor.canonicalSignature(), failure);
        }
    }

    private void recordSubscriberFailure(
            final PluginEventOwnerKey owner,
            final String operationId,
            final EventBus.TurboismEvent event,
            final Throwable failure,
            final boolean advised) {
        recordSubscriberFailure(
                owner,
                operationId,
                event.getClass().getName(),
                failure.getClass().getName(),
                advised,
                failure.getMessage());
    }

    private void recordSubscriberFailure(
            final PluginEventOwnerKey owner,
            final String operationId,
            final String eventTypeName,
            final String exceptionTypeName,
            final boolean advised,
            final String message) {
        try {
            subscriberFailureSink.accept(
                    new SubscriberFailure(owner, operationId, eventTypeName, exceptionTypeName, advised, message));
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Structured failure collection cannot alter subscriber containment.
        }
    }

    /**
     * Explicitly clears slow-delivery quarantine on all routes owned by {@code owner}.
     *
     * @param owner plugin generation key whose quarantined routes should be restored
     * @return number of routes restored from quarantine
     */
    public int resetQuarantinedRoutes(final PluginEventOwnerKey owner) {
        return registry.clearQuarantine(Objects.requireNonNull(owner, "owner"));
    }

    /**
     * Publishes a plugin-owned event after exact-owner and contract validation.
     *
     * @param <T> the element or value type
     * @param publisher the publisher
     * @param event the event
     */
    public <T extends EventBus.TurboismEvent> void publish(final PluginEventOwnerKey publisher, final T event) {
        generations.requireActive(publisher, "publish");
        final T value = Objects.requireNonNull(event, "event");
        contractCatalog.requirePluginPublicationAllowed(publisher, value);
        publicRoutes.requirePublication(publisher, value);
        if (value instanceof PluginCustomEvent customEvent) {
            pipeline.publishCustom(customEvent);
            return;
        }
        pipeline.publishExact(value);
    }

    /**
     * Publishes a contracted custom envelope event declared in {@code publisher}'s active
     * {@code eventExports}.
     *
     * @param publisher active plugin generation key of the declaring provider
     * @param eventId stable lowercase event identifier declared in {@code eventExports}
     * @param payload pure-data payload map (or {@code null} for an empty payload)
     */
    public void publishCustom(final PluginEventOwnerKey publisher, final String eventId, final Map<String, ?> payload) {
        generations.requireActive(publisher, "publish");
        final String id = Requirements.text(eventId, "eventId");
        final String contractVersion = publicRoutes.resolveCustomExport(publisher, id);
        final PluginCustomEvent event = new PluginCustomEvent(publisher.pluginId(), id, contractVersion, payload);
        contractCatalog.requirePluginPublicationAllowed(publisher, event);
        publicRoutes.requirePublication(publisher, event);
        pipeline.publishCustom(event);
    }

    /**
     * Publishes a Runtime-owned event from a reviewed Runtime integration point.
     *
     * @param <T> the element or value type
     * @param event the event
     */
    public <T extends EventBus.TurboismEvent> void publishRuntime(final T event) {
        final T value = Objects.requireNonNull(event, "event");
        RuntimeEventContractCatalog.requireAsyncDispatchAllowed(value.getClass());
        pipeline.publishRouted(value, null, EventDeliveryPipeline.UNRETAINED_SEQUENCE);
    }

    /**
     * Waits up to {@code timeout} for any already-queued asynchronous deliveries across active
     * owners to finish before a synchronous lifecycle barrier such as editor exit.
     *
     * <p>When invoked on the Swing Event Dispatch Thread (EDT), this method cooperatively drains
     * ready {@link EventThreadAffinity#UI} deliveries inline (with reentrancy protection and
     * fair round-robin scheduling across owners) while event-driven waiting for background
     * {@link EventThreadAffinity#ASYNC} drains to finish or hand off additional UI deliveries.
     * All owners share the same bounded deadline so a single slow mailbox cannot starve or skip
     * remaining healthy mailboxes.</p>
     *
     * @param timeout maximum duration to wait
     */
    public void awaitPendingDeliveries(final Duration timeout) {
        if (synchronousOnly) {
            return;
        }
        generations.awaitPendingDeliveries(timeout);
    }

    /**
     * Publishes a Runtime-owned observation synchronously on the caller's thread in deterministic
     * dispatch-plan order.
     *
     * <p>Every authorized active subscriber completes before this method returns. Used for
     * lifecycle phases that must complete before the host call returns (such as editor exit,
     * file-before hooks, and synchronous document-close cleanup). Ordinary subscriber failures are
     * isolated and diagnosed so later subscribers still run and the host operation is never
     * aborted; fatal VM errors still propagate.</p>
     *
     * @param <T> event type
     * @param event Runtime-owned event to deliver synchronously, never {@code null}
     */
    public <T extends EventBus.TurboismEvent> void publishRuntimeSync(final T event) {
        final T value = Objects.requireNonNull(event, "event");
        RuntimeEventContractCatalog.requireSyncObservationDispatchAllowed(value.getClass());
        pipeline.publishSynchronous(value);
    }

    /**
     * Publishes a Runtime-owned observation synchronously on the caller's thread and retains it
     * for late subscriber replay in publication order.
     *
     * @param <T> event type
     * @param event Runtime-owned event to deliver synchronously and retain, never {@code null}
     */
    public <T extends EventBus.TurboismEvent> void publishRuntimeSyncRetained(final T event) {
        final T value = Objects.requireNonNull(event, "event");
        RuntimeEventContractCatalog.requireSyncObservationDispatchAllowed(value.getClass());
        final RetainedEventKey key = RetainedEventKey.singleSlot(value.getClass());
        final RetainedRuntimeEvent retained = retainRuntimeEvent(key, value, true);
        pipeline.publishSynchronous(value, key, retained.sequence());
    }

    /**
     * Publishes and retains the latest Runtime-owned observation for late subscriber replay.
     *
     * @param <T> the element or value type
     * @param event the event
     */
    public <T extends EventBus.TurboismEvent> void publishRuntimeRetained(final T event) {
        final T value = Objects.requireNonNull(event, "event");
        RuntimeEventContractCatalog.requireAsyncDispatchAllowed(value.getClass());
        final RetainedEventKey key = RetainedEventKey.singleSlot(value.getClass());
        final RetainedRuntimeEvent retained = retainRuntimeEvent(key, value, false);
        pipeline.publishRouted(value, key, retained.sequence());
    }

    /**
     * Publishes and retains a Runtime-owned observation under a caller-supplied per-instance key so
     * multiple concurrent instances of the same concrete event type can replay in publication order
     * without overwriting one another.
     *
     * <p>Callers should pass a lightweight key (not a heavy UI component or surface handle) so
     * closed UI objects are never pinned after eviction.</p>
     *
     * @param <T> event type
     * @param event Runtime-owned event to publish and retain, never {@code null}
     * @param retentionKey non-null per-instance retention key using value equality
     */
    public <T extends EventBus.TurboismEvent> void publishRuntimeRetained(final T event, final Object retentionKey) {
        final T value = Objects.requireNonNull(event, "event");
        RuntimeEventContractCatalog.requireAsyncDispatchAllowed(value.getClass());
        final RetainedEventKey key = RetainedEventKey.of(value.getClass(), retentionKey);
        final RetainedRuntimeEvent retained = retainRuntimeEvent(key, value, false);
        pipeline.publishRouted(value, key, retained.sequence());
    }

    /**
     * Atomically evicts the retained observation for {@code (event.getClass(), retentionKey)} and
     * publishes {@code event} without retention.
     *
     * <p>Active subscribers observe the live event, late subscribers receive no retained replay for
     * the evicted key, and any concurrent or queued replay of an older retained snapshot for the
     * same type and instance key is suppressed without retaining the evicted key in subscriber
     * sequence tables.</p>
     *
     * @param <T> event type
     * @param event Runtime-owned transition event to publish without retention, never {@code null}
     * @param retentionKey non-null per-instance retention key to evict
     */
    public <T extends EventBus.TurboismEvent> void publishRuntimeEvictingRetained(
            final T event, final Object retentionKey) {
        final T value = Objects.requireNonNull(event, "event");
        RuntimeEventContractCatalog.requireAsyncDispatchAllowed(value.getClass());
        final RetainedEventKey key = RetainedEventKey.of(value.getClass(), retentionKey);
        final RetainedRuntimeEvent evicted = retainedRuntimeEvents.remove(key);
        if (evicted != null) {
            evictRetainedFromSubscribers(key, evicted.sequence());
        }
        pipeline.publishRouted(value, key, EventDeliveryPipeline.UNRETAINED_SEQUENCE);
    }

    /**
     * Evicts a keyed retained observation without publishing a live event.
     *
     * @param eventType concrete event class of the retained entry, never {@code null}
     * @param retentionKey non-null per-instance retention key to evict
     */
    public void evictRuntimeRetained(
            final Class<? extends EventBus.TurboismEvent> eventType, final Object retentionKey) {
        final RetainedEventKey key = RetainedEventKey.of(Objects.requireNonNull(eventType, "eventType"), retentionKey);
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

    private RetainedRuntimeEvent retainRuntimeEvent(
            final RetainedEventKey key, final EventBus.TurboismEvent value, final boolean synchronous) {
        return retainedRuntimeEvents.compute(
                key,
                (ignored, previous) ->
                        new RetainedRuntimeEvent(key, retainedPublicationOrder.incrementAndGet(), value, synchronous));
    }

    private void replayRetained(final EventSubscription<? extends EventBus.TurboismEvent> subscription) {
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

    private void replayRetained(final PluginEventOwnerKey owner) {
        registry.routesOf(owner).forEach(this::replayRetained);
    }

    private void beginInitializing(final PluginEventOwnerKey owner) {
        generations.beginInitializing(owner);
    }

    private void beginEnabling(final PluginEventOwnerKey owner) {
        generations.beginEnabling(owner);
    }

    private void activate(final PluginEventOwnerKey owner) {
        generations.activate(owner, () -> publicRoutes.activate(owner));
        replayRetained(owner);
    }

    private void beginClosing(final PluginEventOwnerKey owner) {
        if (generations.beginClosing(owner)) {
            for (Class<? extends EventBus.TurboismEvent> removedType : registry.removeOwner(owner)) {
                notifySubscriptionDemand(removedType);
            }
        }
    }

    private boolean awaitQuiescence(final PluginEventOwnerKey owner, final Duration timeout) {
        return generations.awaitQuiescence(owner, timeout);
    }

    private void whenQuiesced(final PluginEventOwnerKey owner, final Runnable callback) {
        generations.whenQuiesced(owner, callback);
    }

    private void close(final PluginEventOwnerKey owner) {
        if (!generations.close(owner)) {
            return;
        }
        failureInterceptors.remove(owner);
        publicRoutes.remove(owner);
        pipeline.releaseOwner(owner);
        diagnostics.release(owner);
    }

    private void claimExecutors(final PluginEventOwnerKey key) {
        generations.claimExecutors(key);
    }

    private void releaseExecutors(final PluginEventOwnerKey key) {
        generations.releaseExecutors(key);
    }

    private void discardExecutors(final PluginEventOwnerKey key) {
        generations.discardExecutors(key);
    }

    private OwnerLifecycle lifecycle(final PluginEventOwnerKey owner) {
        return generations.lifecycle(owner);
    }

    private long droppedDeliveries(final PluginEventOwnerKey owner) {
        return generations.droppedDeliveries(owner);
    }

    /** Lifecycle handle retained by the exact plugin generation that was admitted. */
    public static final class Owner {
        private final RuntimeEventBroker broker;
        private final PluginEventOwnerKey key;

        private Owner(final RuntimeEventBroker broker, final PluginEventOwnerKey key) {
            this.broker = broker;
            this.key = key;
        }

        /**
         * Returns the exact plugin identifier and generation owned by this handle.
         *
         * @return the key
         */
        public PluginEventOwnerKey key() {
            return key;
        }

        /**
         * Registers validated annotated subscribers owned by this generation.
         *
         * @param descriptors the descriptors
         * @return the register annotated
         */
        public List<Registration> registerAnnotated(final List<EventSubscriberDescriptor> descriptors) {
            return broker.registerAnnotated(key, descriptors);
        }

        /**
         * Registers subscribers and entrypoint failure advice owned by this generation.
         *
         * @param descriptors the descriptors
         * @param entrypoints the entrypoints
         * @return the register annotated
         */
        public List<Registration> registerAnnotated(
                final List<EventSubscriberDescriptor> descriptors, final List<?> entrypoints) {
            return broker.registerAnnotated(key, descriptors, entrypoints);
        }

        /** Advances this owner into plugin initialization. */
        public void beginInitializing() {
            broker.beginInitializing(key);
        }

        /** Advances this owner into plugin enabling. */
        public void beginEnabling() {
            broker.beginEnabling(key);
        }

        /** Activates staged subscriptions for event delivery. */
        public void activate() {
            broker.activate(key);
        }

        /** Stops new owner work and begins delivery shutdown. */
        public void beginClosing() {
            broker.beginClosing(key);
        }

        /**
         * Claims this generation's plugin executor set for lifecycle reclamation. Call at
         * fencing; the captured set is what {@link #releaseExecutors()} will shut down.
         * Idempotent per generation.
         */
        public void claimExecutors() {
            broker.claimExecutors(key);
        }

        /**
         * Releases this generation's claimed executor set: removed from the registry when still
         * mapped, then shut down either way. Safe to call after {@link #close()} — the failed
         * load path closes the owner before its executor release runs — and idempotent.
         */
        public void releaseExecutors() {
            broker.releaseExecutors(key);
        }

        /**
         * Aborts this generation's claimed executor set without waiting: removed from the
         * registry when still mapped, then discarded either way. Safe to call after
         * {@link #close()} and idempotent. Intended for failed generations whose owner is
         * already fenced, where a graceful shutdown has nothing admissible left to drain.
         */
        public void discardExecutors() {
            broker.discardExecutors(key);
        }

        /**
         * Waits up to the timeout for this owner mailbox to become quiescent.
         *
         * @param timeout the timeout
         * @return {@code true} if await quiescence succeeds
         */
        public boolean awaitQuiescence(final Duration timeout) {
            return broker.awaitQuiescence(key, timeout);
        }

        /**
         * Registers a non-blocking callback invoked once this owner mailbox has quiesced or closed.
         *
         * @param callback action to invoke once the owner mailbox is quiescent
         */
        public void whenQuiesced(final Runnable callback) {
            broker.whenQuiesced(key, callback);
        }

        /** Releases this generation and all of its subscriptions and retained references. */
        public void close() {
            broker.close(key);
        }

        /**
         * Returns the current lifecycle state of this owner generation.
         *
         * @return the lifecycle
         */
        public OwnerLifecycle lifecycle() {
            return broker.lifecycle(key);
        }

        /**
         * Returns the number of deliveries dropped by this owner mailbox.
         *
         * @return the dropped deliveries
         */
        public long droppedDeliveries() {
            return broker.droppedDeliveries(key);
        }

        /**
         * Explicitly clears slow-delivery quarantine on all routes owned by this generation.
         *
         * @return number of routes removed from quarantine
         */
        public int resetQuarantinedRoutes() {
            return broker.resetQuarantinedRoutes(key);
        }
    }

    /** Lifecycle state of one event-owner mailbox inside the broker. */
    public enum OwnerLifecycle {
        /** The owner is registered but not yet initializing; deliveries may queue. */
        ADMITTED,
        /** The owner is being initialized. */
        INITIALIZING,
        /** The owner is being enabled. */
        ENABLING,
        /** The owner receives deliveries normally. */
        ACTIVE,
        /** The owner is closing; new deliveries stop being admitted. */
        CLOSING,
        /** In-flight deliveries drained; the owner no longer runs callbacks. */
        QUIESCED,
        /** The owner is fully closed and its mailbox is released. */
        CLOSED
    }

    private record RetainedRuntimeEvent(
            RetainedEventKey key, long sequence, EventBus.TurboismEvent event, boolean synchronous) {}

    /**
     * Structured, contained failure raised while delivering one event subscriber.
     *
     * @param owner plugin generation key that owns the failing subscriber
     * @param operationId failure boundary or subscriber operation identifier
     * @param eventType concrete event class name
     * @param exceptionType exception class or remote error type name
     * @param advised whether an entrypoint failure interceptor handled the failure
     * @param message optional error detail message, or {@code null} when absent
     */
    public record SubscriberFailure(
            PluginEventOwnerKey owner,
            String operationId,
            String eventType,
            String exceptionType,
            boolean advised,
            String message) {
        /**
         * Validates and normalizes one contained subscriber failure record.
         *
         * @param owner plugin generation key that owns the failing subscriber
         * @param operationId failure boundary or subscriber operation identifier
         * @param eventType concrete event class name
         * @param exceptionType exception class or remote error type name
         * @param advised whether an entrypoint failure interceptor handled the failure
         * @param message optional error detail message, or {@code null} when absent
         */
        public SubscriberFailure {
            owner = Objects.requireNonNull(owner, "owner");
            operationId = Requirements.text(operationId, "operationId");
            eventType = Requirements.text(eventType, "eventType");
            exceptionType = Requirements.text(exceptionType, "exceptionType");
            message = message == null || message.isBlank() ? null : message.trim();
        }

        /**
         * Creates a contained subscriber failure record without a detail message.
         *
         * @param owner plugin generation key that owns the failing subscriber
         * @param operationId failure boundary or subscriber operation identifier
         * @param eventType concrete event class name
         * @param exceptionType exception class or remote error type name
         * @param advised whether an entrypoint failure interceptor handled the failure
         */
        public SubscriberFailure(
                final PluginEventOwnerKey owner,
                final String operationId,
                final String eventType,
                final String exceptionType,
                final boolean advised) {
            this(owner, operationId, eventType, exceptionType, advised, null);
        }
    }

    /**
     * Structured diagnostic emitted when an event delivery cannot be admitted or completed.
     *
     * @param owner the owner
     * @param eventType the event type
     * @param code the code
     */
    public record DeliveryDiagnostic(PluginEventOwnerKey owner, String eventType, Code code) {
        /**
         * Validates and normalizes one structured event delivery diagnostic.
         *
         * @param owner the owner
         * @param eventType the event type
         * @param code the code
         */
        public DeliveryDiagnostic {
            owner = Objects.requireNonNull(owner, "owner");
            eventType = Objects.requireNonNull(eventType, "eventType");
            code = Objects.requireNonNull(code, "code");
        }

        /** Why one delivery could not be admitted or completed. */
        public enum Code {
            /** The owner mailbox was full and the delivery was dropped. */
            MAILBOX_SATURATED,
            /** The scheduler refused the drain task. */
            SCHEDULER_REJECTED,
            /** The subscriber callback threw; the failure was contained. */
            SUBSCRIBER_FAILED,
            /** The bound permission checker denied delivery of the concrete event type. */
            DELIVERY_PERMISSION_DENIED,
            /** The subscriber callback exceeded the slow-delivery threshold. */
            SUBSCRIBER_SLOW,
            /** A non-critical subscriber route exceeded consecutive slow-delivery limits and was quarantined. */
            SUBSCRIBER_QUARANTINED
        }
    }
}
