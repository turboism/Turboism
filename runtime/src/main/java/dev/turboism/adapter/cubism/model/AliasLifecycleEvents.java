package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Publishes {@link AliasLifecycleEvent} states for direct Alias write boundaries as well as
 * post-hoc native history observations.
 */
public final class AliasLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Alias lifecycle events");

    /**
     * Returns whether the current thread is already inside an active Alias lifecycle write scope.
     *
     * @return {@code true} if a guarded Alias write is already executing on the current thread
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
     * Attaches the runtime event broker used to publish Alias lifecycle events.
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
     * Returns whether any subscriber is currently listening to any Alias lifecycle phase.
     *
     * @return {@code true} if at least one observer is registered
     */
    public boolean hasAnyObserver() {
        return publisher.hasObserversFor(AliasLifecycleEvent.BeforeVeto.class)
                || publisher.hasObserversFor(AliasLifecycleEvent.Before.class)
                || publisher.hasObserversFor(AliasLifecycleEvent.On.class)
                || publisher.hasObserversFor(AliasLifecycleEvent.After.class);
    }

    /**
     * Publishes a synchronous {@link AliasLifecycleEvent.BeforeVeto} callback scope.
     *
     * @param operation Alias operation about to run
     * @param aliasId   target Alias identifier when applicable
     * @return cancellation reason if a subscriber vetoed the operation, or empty if admitted
     */
    public Optional<String> veto(final AliasLifecycleEvent.Operation operation, final Optional<AliasId> aliasId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(aliasId, "aliasId");
        return publisher.veto(AliasLifecycleEvent.BeforeVeto.class, () -> {
            final AliasLifecycleEvent.BeforeVeto.Callback callback =
                    AliasLifecycleEvent.BeforeVeto.openCallback(operation, aliasId);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public AliasLifecycleEvent.BeforeVeto event() {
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
     * Publishes a synchronous {@link AliasLifecycleEvent.Before} observation event.
     *
     * @param operation Alias operation about to execute
     * @param aliasId   target Alias identifier when applicable
     */
    public void before(final AliasLifecycleEvent.Operation operation, final Optional<AliasId> aliasId) {
        publisher.publishSync(new AliasLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(aliasId, "aliasId")));
    }

    /**
     * Publishes an asynchronous {@link AliasLifecycleEvent.On} event after mutation commit.
     *
     * @param operation     Alias operation that executed
     * @param aliasId       target Alias identifier when applicable
     * @param resultSummary optional summary describing the outcome
     */
    public void on(
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final Optional<String> resultSummary) {
        publisher.publish(new AliasLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(aliasId, "aliasId"),
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    /**
     * Publishes an asynchronous {@link AliasLifecycleEvent.After} completion event.
     *
     * @param operation     Alias operation that finished
     * @param aliasId       target Alias identifier when applicable
     * @param succeeded     whether the mutation succeeded
     * @param resultSummary optional summary or failure message
     */
    public void after(
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final boolean succeeded,
            final Optional<String> resultSummary) {
        publisher.publish(new AliasLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(aliasId, "aliasId"),
                succeeded,
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    /**
     * Publishes post-hoc {@link AliasLifecycleEvent.On} and {@link AliasLifecycleEvent.After}
     * observations for native host UI edits without emitting {@code BeforeVeto} or {@code Before}.
     *
     * @param operation     decoded Alias operation
     * @param aliasId       target Alias identifier when available
     * @param resultSummary optional history entry summary
     */
    public void publishPostHoc(
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final Optional<String> resultSummary) {
        on(operation, aliasId, resultSummary);
        after(operation, aliasId, true, resultSummary);
    }

    /**
     * Executes a void Alias mutation guarded by the four-phase lifecycle contract.
     *
     * @param events    lifecycle publisher, or {@code null} when unbound
     * @param operation Alias operation being executed
     * @param aliasId   target Alias identifier when applicable
     * @param action    mutation to run once admitted
     */
    public static void runGuarded(
            final AliasLifecycleEvents events,
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final Runnable action) {
        runGuarded(
                events,
                operation,
                aliasId,
                () -> {
                    action.run();
                    return Boolean.TRUE;
                },
                ignored -> true);
    }

    /**
     * Executes a value-returning Alias mutation guarded by the four-phase lifecycle contract.
     *
     * @param <T>                result type of the mutation
     * @param events             lifecycle publisher, or {@code null} when unbound
     * @param operation          Alias operation being executed
     * @param aliasId            target Alias identifier when applicable
     * @param action             mutation to run once admitted
     * @param succeededPredicate predicate determining whether the return value represents success
     * @return result returned by {@code action}
     */
    public static <T> T runGuarded(
            final AliasLifecycleEvents events,
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(aliasId, "aliasId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> vetoReason = events.veto(operation, aliasId);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Alias operation was vetoed: " + vetoReason.orElseThrow());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(operation, aliasId);
                    boolean succeeded = false;
                    String summary = null;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (succeeded) {
                            events.on(operation, aliasId, Optional.empty());
                        }
                        return result;
                    } catch (RuntimeException failure) {
                        succeeded = false;
                        summary = failure.getMessage();
                        throw failure;
                    } finally {
                        events.after(operation, aliasId, succeeded, optionalText(summary));
                    }
                },
                succeededPredicate);
    }

    /**
     * Executes a high-frequency Alias keyform write using a zero-observer fast path while still
     * entering any active {@link DeferredSemanticLifecycleScope}.
     *
     * @param events          lifecycle publisher, or {@code null} when unbound
     * @param operation       keyform operation being executed
     * @param aliasIdSupplier lazy supplier for the target Alias identifier
     * @param action          mutation to run once admitted
     */
    public static void runGuardedKeyform(
            final AliasLifecycleEvents events,
            final AliasLifecycleEvent.Operation operation,
            final Supplier<Optional<AliasId>> aliasIdSupplier,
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
        runGuarded(events, operation, aliasIdSupplier.get(), action);
    }

    private static Optional<String> optionalText(final String value) {
        if (value == null) {
            return Optional.empty();
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
