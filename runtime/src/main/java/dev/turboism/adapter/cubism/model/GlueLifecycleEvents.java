package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueKeyform;
import dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent;
import java.util.List;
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

    /**
     * Returns whether the current thread is already inside an active Glue lifecycle write scope.
     *
     * @return {@code true} if a guarded Glue write is already executing on the current thread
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
     * Attaches the runtime event broker used to publish Glue lifecycle events.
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
     * Returns whether any subscriber is currently listening to any Glue lifecycle phase.
     *
     * @return {@code true} if at least one observer is registered
     */
    public boolean hasAnyObserver() {
        return publisher.hasObserversFor(GlueLifecycleEvent.BeforeVeto.class)
                || publisher.hasObserversFor(GlueLifecycleEvent.Before.class)
                || publisher.hasObserversFor(GlueLifecycleEvent.On.class)
                || publisher.hasObserversFor(GlueLifecycleEvent.After.class);
    }

    /**
     * Publishes a synchronous {@link GlueLifecycleEvent.BeforeVeto} callback scope.
     *
     * @param operation Glue operation about to run
     * @param glueId    target Glue identifier when applicable
     * @return cancellation reason if a subscriber vetoed the operation, or empty if admitted
     */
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

    /**
     * Publishes a synchronous {@link GlueLifecycleEvent.Before} observation event.
     *
     * @param operation Glue operation about to execute
     * @param glueId    target Glue identifier when applicable
     */
    public void before(final GlueLifecycleEvent.Operation operation, final Optional<GlueId> glueId) {
        publisher.publishSync(new GlueLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(glueId, "glueId")));
    }

    /**
     * Publishes an asynchronous {@link GlueLifecycleEvent.On} event after mutation commit.
     *
     * @param operation     Glue operation that executed
     * @param glueId        target Glue identifier when applicable
     * @param resultSummary optional summary describing the outcome
     */
    public void on(
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final Optional<String> resultSummary) {
        publisher.publish(new GlueLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(glueId, "glueId"),
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    /**
     * Publishes an asynchronous {@link GlueLifecycleEvent.After} completion event.
     *
     * @param operation     Glue operation that finished
     * @param glueId        target Glue identifier when applicable
     * @param succeeded     whether the mutation succeeded
     * @param resultSummary optional summary or failure message
     */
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

    /**
     * Publishes post-hoc {@link GlueLifecycleEvent.On} and {@link GlueLifecycleEvent.After}
     * observations for native host UI edits without emitting {@code BeforeVeto} or {@code Before}.
     *
     * @param operation     decoded Glue operation
     * @param glueId        target Glue identifier when available
     * @param resultSummary optional history entry summary
     */
    public void publishPostHoc(
            final GlueLifecycleEvent.Operation operation,
            final Optional<GlueId> glueId,
            final Optional<String> resultSummary) {
        on(operation, glueId, resultSummary);
        after(operation, glueId, true, resultSummary);
    }

    /**
     * Executes a void Glue mutation guarded by the four-phase lifecycle contract.
     *
     * @param events    lifecycle publisher, or {@code null} when unbound
     * @param operation Glue operation being executed
     * @param glueId    target Glue identifier when applicable
     * @param action    mutation to run once admitted
     */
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

    /**
     * Executes a value-returning Glue mutation guarded by the four-phase lifecycle contract.
     *
     * @param <T>                result type of the mutation
     * @param events             lifecycle publisher, or {@code null} when unbound
     * @param operation          Glue operation being executed
     * @param glueId             target Glue identifier when applicable
     * @param action             mutation to run once admitted
     * @param succeededPredicate predicate determining whether the return value represents success
     * @return result returned by {@code action}
     */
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
                        events.after(operation, glueId, succeeded, optionalText(summary));
                    }
                },
                succeededPredicate);
    }

    /**
     * Executes a high-frequency Glue keyform write using a zero-observer fast path while still
     * entering any active {@link DeferredSemanticLifecycleScope}.
     *
     * @param events         lifecycle publisher, or {@code null} when unbound
     * @param operation      keyform operation being executed
     * @param glueIdSupplier lazy supplier for the target Glue identifier
     * @param action         mutation to run once admitted
     */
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

    /**
     * Wraps a {@link GlueKeyform} so {@link GlueKeyform#setIntensity(float)} publishes four-phase
     * {@link GlueLifecycleEvent} notifications.
     *
     * @param events         lifecycle publisher, or {@code null} when unbound
     * @param glueIdSupplier lazy supplier for the owning Glue identifier
     * @param delegate       underlying keyform handle to delegate reads and writes to
     * @return lifecycle-guarded {@link GlueKeyform}
     */
    public static GlueKeyform wrapKeyform(
            final GlueLifecycleEvents events,
            final Supplier<Optional<GlueId>> glueIdSupplier,
            final GlueKeyform delegate) {
        Objects.requireNonNull(glueIdSupplier, "glueIdSupplier");
        Objects.requireNonNull(delegate, "delegate");
        return new GlueKeyform() {
            @Override
            public List<GlueAuthoringSnapshot.Coordinate> coordinates() {
                return delegate.coordinates();
            }

            @Override
            public GlueAuthoringSnapshot.Form snapshot() {
                return delegate.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                return delegate.defaultKeyform();
            }

            @Override
            public void setIntensity(final float intensity) {
                runGuardedKeyform(
                        events,
                        GlueLifecycleEvent.Operation.SET_KEYFORM_INTENSITY,
                        glueIdSupplier,
                        () -> delegate.setIntensity(intensity));
            }
        };
    }

    private static Optional<String> optionalText(final String value) {
        if (value == null) {
            return Optional.empty();
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
