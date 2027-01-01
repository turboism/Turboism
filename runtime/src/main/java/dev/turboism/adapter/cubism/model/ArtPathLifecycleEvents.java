package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Publishes {@link ArtPathLifecycleEvent} states for direct ArtPath and ArtPath brush-preset write
 * boundaries as well as post-hoc native history observations.
 */
public final class ArtPathLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("ArtPath lifecycle events");

    /**
     * Returns whether the current thread is already inside an active ArtPath lifecycle write scope.
     *
     * @return {@code true} if a guarded ArtPath write is already executing on the current thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Runs a value-returning action while marking the current thread as inside an active scope.
     *
     * @param <T>    result type of the action
     * @param action action to execute
     * @return result returned by {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    /**
     * Runs a void action while marking the current thread as inside an active scope.
     *
     * @param action action to execute
     */
    public void runWithinActiveScope(final Runnable action) {
        Objects.requireNonNull(action, "action");
        runWithinActiveScope(() -> {
            action.run();
            return null;
        });
    }

    /**
     * Attaches the runtime event broker used to publish ArtPath lifecycle events.
     *
     * @param broker runtime event broker to attach
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /** Detaches any previously attached runtime event broker. */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Returns whether any subscriber is currently listening to any ArtPath lifecycle phase.
     *
     * @return {@code true} if at least one observer is registered
     */
    public boolean hasAnyObserver() {
        return publisher.hasObserversFor(ArtPathLifecycleEvent.BeforeVeto.class)
                || publisher.hasObserversFor(ArtPathLifecycleEvent.Before.class)
                || publisher.hasObserversFor(ArtPathLifecycleEvent.On.class)
                || publisher.hasObserversFor(ArtPathLifecycleEvent.After.class);
    }

    /**
     * Publishes a synchronous {@link ArtPathLifecycleEvent.BeforeVeto} callback scope.
     *
     * @param operation ArtPath operation about to run
     * @param artPathId target ArtPath identifier when applicable
     * @param brushGuid target brush preset GUID when applicable
     * @return cancellation reason if a subscriber vetoed the operation, or empty if admitted
     */
    public Optional<String> veto(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(artPathId, "artPathId");
        Objects.requireNonNull(brushGuid, "brushGuid");
        return publisher.veto(ArtPathLifecycleEvent.BeforeVeto.class, () -> {
            final ArtPathLifecycleEvent.BeforeVeto.Callback callback =
                    ArtPathLifecycleEvent.BeforeVeto.openCallback(operation, artPathId, brushGuid);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ArtPathLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Publishes a synchronous {@link ArtPathLifecycleEvent.Before} observation event.
     *
     * @param operation ArtPath operation about to execute
     * @param artPathId target ArtPath identifier when applicable
     * @param brushGuid target brush preset GUID when applicable
     */
    public void before(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid) {
        publisher.publishSync(new ArtPathLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(artPathId, "artPathId"),
                Objects.requireNonNull(brushGuid, "brushGuid")));
    }

    /**
     * Publishes an asynchronous {@link ArtPathLifecycleEvent.On} event after mutation commit.
     *
     * @param operation     ArtPath operation that executed
     * @param artPathId     target ArtPath identifier when applicable
     * @param brushGuid     target brush preset GUID when applicable
     * @param resultSummary optional summary describing the outcome
     */
    public void on(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid,
            final Optional<String> resultSummary) {
        publisher.publish(new ArtPathLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(artPathId, "artPathId"),
                Objects.requireNonNull(brushGuid, "brushGuid"),
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    /**
     * Publishes an asynchronous {@link ArtPathLifecycleEvent.After} completion event.
     *
     * @param operation     ArtPath operation that finished
     * @param artPathId     target ArtPath identifier when applicable
     * @param brushGuid     target brush preset GUID when applicable
     * @param succeeded     whether the mutation succeeded
     * @param resultSummary optional summary or failure message
     */
    public void after(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid,
            final boolean succeeded,
            final Optional<String> resultSummary) {
        publisher.publish(new ArtPathLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(artPathId, "artPathId"),
                Objects.requireNonNull(brushGuid, "brushGuid"),
                succeeded,
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    /**
     * Publishes post-hoc {@link ArtPathLifecycleEvent.On} and {@link ArtPathLifecycleEvent.After}
     * observations for native host UI edits without emitting {@code BeforeVeto} or {@code Before}.
     *
     * @param operation     decoded ArtPath operation
     * @param artPathId     target ArtPath identifier when available
     * @param brushGuid     target brush preset GUID when available
     * @param resultSummary optional history entry summary
     */
    public void publishPostHoc(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid,
            final Optional<String> resultSummary) {
        on(operation, artPathId, brushGuid, resultSummary);
        after(operation, artPathId, brushGuid, true, resultSummary);
    }

    /**
     * Executes a void ArtPath mutation guarded by the four-phase lifecycle contract.
     *
     * @param events    lifecycle publisher, or {@code null} when unbound
     * @param operation ArtPath operation being executed
     * @param artPathId target ArtPath identifier when applicable
     * @param brushGuid target brush preset GUID when applicable
     * @param action    mutation to run once admitted
     */
    public static void runGuarded(
            final ArtPathLifecycleEvents events,
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid,
            final Runnable action) {
        runGuarded(
                events,
                operation,
                artPathId,
                brushGuid,
                () -> {
                    action.run();
                    return Boolean.TRUE;
                },
                ignored -> true,
                ignored -> brushGuid);
    }

    /**
     * Executes a value-returning ArtPath mutation guarded by the four-phase lifecycle contract.
     *
     * @param <T>                result type of the mutation
     * @param events             lifecycle publisher, or {@code null} when unbound
     * @param operation          ArtPath operation being executed
     * @param artPathId          target ArtPath identifier when applicable
     * @param brushGuid          initial brush preset GUID when known before execution
     * @param action             mutation to run once admitted
     * @param succeededPredicate predicate determining whether the return value represents success
     * @param resolvedBrushGuid  extractor for a brush GUID discovered from the return value
     * @return result returned by {@code action}
     */
    public static <T> T runGuarded(
            final ArtPathLifecycleEvents events,
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate,
            final Function<T, Optional<String>> resolvedBrushGuid) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(artPathId, "artPathId");
        Objects.requireNonNull(brushGuid, "brushGuid");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        Objects.requireNonNull(resolvedBrushGuid, "resolvedBrushGuid");
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> vetoReason = events.veto(operation, artPathId, brushGuid);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("ArtPath operation was vetoed: " + vetoReason.orElseThrow());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(operation, artPathId, brushGuid);
                    boolean succeeded = false;
                    Optional<String> finalBrushGuid = brushGuid;
                    String summary = null;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (result != null) {
                            final Optional<String> extracted = resolvedBrushGuid.apply(result);
                            if (extracted != null && extracted.isPresent()) {
                                finalBrushGuid = extracted;
                            }
                        }
                        if (succeeded) {
                            events.on(operation, artPathId, finalBrushGuid, Optional.empty());
                        }
                        return result;
                    } catch (RuntimeException failure) {
                        succeeded = false;
                        summary = failure.getMessage();
                        throw failure;
                    } finally {
                        events.after(operation, artPathId, finalBrushGuid, succeeded, optionalText(summary));
                    }
                },
                succeededPredicate);
    }

    /**
     * Executes a high-frequency ArtPath keyform write using a zero-observer fast path while still
     * entering any active {@link DeferredSemanticLifecycleScope}.
     *
     * @param events            lifecycle publisher, or {@code null} when unbound
     * @param operation         keyform operation being executed
     * @param artPathIdSupplier lazy supplier for the target ArtPath identifier
     * @param action            mutation to run once admitted
     */
    public static void runGuardedKeyform(
            final ArtPathLifecycleEvents events,
            final ArtPathLifecycleEvent.Operation operation,
            final Supplier<Optional<ArtPathId>> artPathIdSupplier,
            final Runnable action) {
        if (events == null || events.isActiveOnCurrentThread() || !events.hasAnyObserver()) {
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        action.run();
                        return Boolean.TRUE;
                    },
                    ignored -> true);
            return;
        }
        runGuarded(events, operation, artPathIdSupplier.get(), Optional.empty(), action);
    }

    private static Optional<String> optionalText(final String value) {
        if (value == null) {
            return Optional.empty();
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
