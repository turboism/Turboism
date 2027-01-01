package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.GlueLifecycleEvent;
import dev.turboism.sdk.cubism.model.GlueId;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Publishes {@link GlueLifecycleEvent} states for direct Glue write boundaries as well as post-hoc
 * native history observations.
 */
public final class GlueLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Glue lifecycle events");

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
        return publisher.hasObserversFor(GlueLifecycleEvent.BeforeVeto.class)
                || publisher.hasObserversFor(GlueLifecycleEvent.Before.class)
                || publisher.hasObserversFor(GlueLifecycleEvent.On.class)
                || publisher.hasObserversFor(GlueLifecycleEvent.After.class);
    }

    public Optional<String> veto(final GlueLifecycleEvent.Operation operation, final Optional<GlueId> glueId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(glueId, "glueId");
        return publisher.veto(GlueLifecycleEvent.BeforeVeto.class, () -> {
            final GlueLifecycleEvent.BeforeVeto.Callback callback =
                    GlueLifecycleEvent.BeforeVeto.openCallback(operation, glueId);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public GlueLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    public void before(final GlueLifecycleEvent.Operation operation, final Optional<GlueId> glueId) {
        publisher.publishSync(new GlueLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(glueId, "glueId")));
    }

    public void on(
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final Optional<String> resultSummary) {
        publisher.publish(new GlueLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(glueId, "glueId"),
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    public void after(
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final boolean succeeded,
            final Optional<String> resultSummary) {
        publisher.publish(new GlueLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(glueId, "glueId"),
                succeeded,
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    public void publishPostHoc(
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final Optional<String> resultSummary) {
        on(operation, glueId, resultSummary);
        after(operation, glueId, true, resultSummary);
    }

    public static void runGuarded(
            final GlueLifecycleEvents events,
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final Runnable action) {
        runGuarded(
                events,
                operation,
                glueId,
                () -> {
                    action.run();
                    return Boolean.TRUE;
                },
                ignored -> true);
    }

    public static <T> T runGuarded(
            final GlueLifecycleEvents events,
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(glueId, "glueId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> vetoReason = events.veto(operation, glueId);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Glue operation was vetoed: " + vetoReason.orElseThrow());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(operation, glueId);
                    boolean succeeded = false;
                    String summary = null;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (succeeded) {
                            events.on(operation, glueId, Optional.empty());
                        }
                        return result;
                    } catch (RuntimeException failure) {
                        succeeded = false;
                        summary = failure.getMessage();
                        throw failure;
                    } finally {
                        events.after(
                                operation,
                                glueId,
                                succeeded,
                                optionalText(summary));
                    }
                },
                succeededPredicate);
    }

    public static void runGuardedKeyform(
            final GlueLifecycleEvents events,
            final GlueLifecycleEvent.Operation operation,
            final Supplier<Optional<GlueId>> glueIdSupplier,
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
        runGuarded(events, operation, glueIdSupplier.get(), action);
    }

    private static Optional<String> optionalText(final String value) {
        if (value == null) {
            return Optional.empty();
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
