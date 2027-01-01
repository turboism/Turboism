package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.AliasLifecycleEvent;
import dev.turboism.sdk.cubism.model.AliasId;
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

    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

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

    public void runWithinActiveScope(final Runnable action) {
        Objects.requireNonNull(action, "action");
        runWithinActiveScope(() -> {
            action.run();
            return null;
        });
    }

    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    public boolean hasAnyObserver() {
        return publisher.hasObserversFor(AliasLifecycleEvent.BeforeVeto.class)
                || publisher.hasObserversFor(AliasLifecycleEvent.Before.class)
                || publisher.hasObserversFor(AliasLifecycleEvent.On.class)
                || publisher.hasObserversFor(AliasLifecycleEvent.After.class);
    }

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

    public void before(final AliasLifecycleEvent.Operation operation, final Optional<AliasId> aliasId) {
        publisher.publishSync(new AliasLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(aliasId, "aliasId")));
    }

    public void on(
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final Optional<String> resultSummary) {
        publisher.publish(new AliasLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(aliasId, "aliasId"),
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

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

    public void publishPostHoc(
            final AliasLifecycleEvent.Operation operation,
            final Optional<AliasId> aliasId,
            final Optional<String> resultSummary) {
        on(operation, aliasId, resultSummary);
        after(operation, aliasId, true, resultSummary);
    }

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
                        events.after(
                                operation,
                                aliasId,
                                succeeded,
                                optionalText(summary));
                    }
                },
                succeededPredicate);
    }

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
