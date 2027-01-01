package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.ArtPathLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtPathId;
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
        return publisher.hasObserversFor(ArtPathLifecycleEvent.BeforeVeto.class)
                || publisher.hasObserversFor(ArtPathLifecycleEvent.Before.class)
                || publisher.hasObserversFor(ArtPathLifecycleEvent.On.class)
                || publisher.hasObserversFor(ArtPathLifecycleEvent.After.class);
    }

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

    public void before(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid) {
        publisher.publishSync(new ArtPathLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(artPathId, "artPathId"),
                Objects.requireNonNull(brushGuid, "brushGuid")));
    }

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

    public void publishPostHoc(
            final ArtPathLifecycleEvent.Operation operation,
            final Optional<ArtPathId> artPathId,
            final Optional<String> brushGuid,
            final Optional<String> resultSummary) {
        on(operation, artPathId, brushGuid, resultSummary);
        after(operation, artPathId, brushGuid, true, resultSummary);
    }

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
                        events.after(
                                operation,
                                artPathId,
                                finalBrushGuid,
                                succeeded,
                                optionalText(summary));
                    }
                },
                succeededPredicate);
    }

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
