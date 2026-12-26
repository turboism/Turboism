package dev.turboism.core.event;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Owns the diagnostics of one broker session: delivery codes, the once-per-route de-duplication
 * that keeps a hot failure from flooding the sink, and the slow-delivery clock.
 *
 * <p>Every sink call is contained. A diagnostic consumer is observer code owned by the host, so a
 * throwing or slow consumer must never change publication, delivery, or lifecycle behavior. Fatal
 * VM failures still propagate because no containment policy can make them recoverable.
 *
 * <p>De-duplication sets are keyed by owner and concrete event type, never by route, so one
 * misbehaving subscriber cannot mask a second one behind a shared diagnostic budget. They are
 * released when the owning generation closes.
 */
final class EventDeliveryDiagnostics {

    static final int DEFAULT_SLOW_QUARANTINE_THRESHOLD = 3;

    private static final String INTERNAL_PLUGIN_ID = "dev.turboism.runtime.internal";
    private static final String NO_EVENT_TYPE = "";
    private static final PluginEventOwnerKey INTERNAL_OWNER =
            new PluginEventOwnerKey(INTERNAL_PLUGIN_ID, PluginEventOwnerKey.INTERNAL_GENERATION);

    private final Consumer<RuntimeEventBroker.DeliveryDiagnostic> diagnosticSink;
    private final Duration slowDeliveryThreshold;
    private final int slowQuarantineThreshold;
    private final Set<OwnerRoute> deniedDeliveries = ConcurrentHashMap.newKeySet();
    private final Set<OwnerRoute> slowDeliveries = ConcurrentHashMap.newKeySet();

    EventDeliveryDiagnostics(
            final Consumer<RuntimeEventBroker.DeliveryDiagnostic> diagnosticSink,
            final Duration slowDeliveryThreshold) {
        this(diagnosticSink, slowDeliveryThreshold, DEFAULT_SLOW_QUARANTINE_THRESHOLD);
    }

    EventDeliveryDiagnostics(
            final Consumer<RuntimeEventBroker.DeliveryDiagnostic> diagnosticSink,
            final Duration slowDeliveryThreshold,
            final int slowQuarantineThreshold) {
        this.diagnosticSink = Objects.requireNonNull(diagnosticSink, "diagnosticSink");
        this.slowDeliveryThreshold = Objects.requireNonNull(slowDeliveryThreshold, "slowDeliveryThreshold");
        if (slowQuarantineThreshold < 1) {
            throw new IllegalArgumentException("slowQuarantineThreshold must be positive");
        }
        this.slowQuarantineThreshold = slowQuarantineThreshold;
    }

    /** Returns the configured slow-delivery threshold for this broker session. */
    Duration slowDeliveryThreshold() {
        return slowDeliveryThreshold;
    }

    /** Returns the pseudo-owner that attributes broker-internal failures in diagnostics. */
    static PluginEventOwnerKey internalOwner() {
        return INTERNAL_OWNER;
    }

    /** Emits one diagnostic, containing every failure raised by the sink itself. */
    void report(
            final PluginEventOwnerKey owner,
            final String eventType,
            final RuntimeEventBroker.DeliveryDiagnostic.Code code) {
        report(new RuntimeEventBroker.DeliveryDiagnostic(owner, eventType, code));
    }

    /** Emits one pre-built diagnostic, containing every failure raised by the sink itself. */
    void report(final RuntimeEventBroker.DeliveryDiagnostic diagnostic) {
        try {
            diagnosticSink.accept(diagnostic);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Diagnostics must never alter publication or host-operation behavior.
        }
    }

    /** Reports a scheduler refusal that carries no concrete event type. */
    void reportSchedulerRejected(final PluginEventOwnerKey owner) {
        report(owner, NO_EVENT_TYPE, RuntimeEventBroker.DeliveryDiagnostic.Code.SCHEDULER_REJECTED);
    }

    /** Reports a failure raised inside a remote one-way asynchronous subscriber callback. */
    void reportAsyncSubscriberFailed(final PluginEventOwnerKey owner, final String eventTypeName) {
        if (eventTypeName == null || eventTypeName.isBlank()) {
            return;
        }
        report(
                Objects.requireNonNull(owner, "owner"),
                eventTypeName,
                RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
    }

    /**
     * Records one permission denial.
     *
     * @return {@code true} when this is the first denial for the owner and type, so the caller
     *     reports it; a repeated denial stays silent to keep the sink bounded
     */
    boolean recordDeniedDelivery(final PluginEventOwnerKey owner, final Class<?> eventType) {
        return deniedDeliveries.add(new OwnerRoute(owner, eventType.getName()));
    }

    /**
     * Reports one subscriber that ran past the slow-delivery threshold.
     *
     * <p>The subscriber is never interrupted: the caller still receives its final candidate, and
     * the diagnostic records that the callback overran rather than that it was stopped.
     */
    void reportSlowDeliveryIfOverrun(
            final PluginEventOwnerKey owner, final Class<?> eventType, final long startedNanos) {
        reportSlowDeliveryIfOverrun(owner, eventType.getName(), System.nanoTime() - startedNanos);
    }

    /**
     * Reports one subscriber identified by concrete event class name that ran past the
     * slow-delivery threshold, sharing the per-route de-duplication set with local deliveries.
     */
    void reportSlowDeliveryIfOverrun(
            final PluginEventOwnerKey owner, final String eventTypeName, final long elapsedNanos) {
        if (eventTypeName == null || eventTypeName.isBlank() || elapsedNanos < slowDeliveryThreshold.toNanos()) {
            return;
        }
        if (slowDeliveries.add(new OwnerRoute(Objects.requireNonNull(owner, "owner"), eventTypeName))) {
            report(owner, eventTypeName, RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW);
        }
    }

    /**
     * Evaluates one completed asynchronous delivery against the slow-delivery threshold.
     *
     * <p>Consecutive overruns on a non-critical route increment that route's slow streak and
     * quarantine it once {@link #slowQuarantineThreshold} is reached, emitting
     * {@link RuntimeEventBroker.DeliveryDiagnostic.Code#SUBSCRIBER_QUARANTINED}. A timely
     * completion resets the streak. Critical lifecycle deliveries are never quarantined.
     */
    void recordDeliveryDuration(
            final PluginEventOwnerKey owner,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final Class<?> eventType,
            final boolean criticalEvent,
            final long startedNanos) {
        recordRemoteDeliveryDuration(
                owner, subscription, eventType.getName(), criticalEvent, System.nanoTime() - startedNanos);
    }

    /**
     * Evaluates one completed remote asynchronous delivery against the slow-delivery threshold.
     *
     * <p>A timely completion resets the route's slow streak. Consecutive overruns on a non-critical
     * route increment that route's slow streak and quarantine it once {@link #slowQuarantineThreshold}
     * is reached, emitting {@link RuntimeEventBroker.DeliveryDiagnostic.Code#SUBSCRIBER_QUARANTINED}.</p>
     */
    void recordRemoteDeliveryDuration(
            final PluginEventOwnerKey owner,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final String eventTypeName,
            final boolean criticalEvent,
            final long elapsedNanos) {
        if (eventTypeName == null || eventTypeName.isBlank()) {
            return;
        }
        if (elapsedNanos < slowDeliveryThreshold.toNanos()) {
            subscription.resetSlowStreak();
            return;
        }
        if (slowDeliveries.add(new OwnerRoute(Objects.requireNonNull(owner, "owner"), eventTypeName))) {
            report(owner, eventTypeName, RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW);
        }
        if (!criticalEvent
                && subscription.incrementSlowStreak() >= slowQuarantineThreshold
                && subscription.quarantine()) {
            report(owner, eventTypeName, RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED);
        }
    }

    /** Releases the de-duplication state of one closed generation. */
    void release(final PluginEventOwnerKey owner) {
        deniedDeliveries.removeIf(route -> route.owner().equals(owner));
        slowDeliveries.removeIf(route -> route.owner().equals(owner));
    }

    private record OwnerRoute(PluginEventOwnerKey owner, String eventType) {}
}
