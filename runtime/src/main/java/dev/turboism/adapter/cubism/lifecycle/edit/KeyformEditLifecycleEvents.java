package dev.turboism.adapter.cubism.lifecycle.edit;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Publishes {@link KeyformEditLifecycleEvent} states for ordinary keyform single-entry and batch
 * write boundaries across Warp Deformers, Rotation Deformers, ArtMeshes, and Parts.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class KeyformEditLifecycleEvents implements DeferredSemanticLifecycleScope.VetoGuarded {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Keyform-edit lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned keyform-edit observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Returns whether the current thread is already inside an outer keyform-edit lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle publication scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link KeyformEditLifecycleEvent} phases.
     *
     * @param action the work to execute
     * @param <T> the return type
     * @return the value returned by {@code action}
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
     * Formats a compact coordinate summary for a single keyform's parameter coordinates.
     *
     * @param coordinates the keyform coordinates, or {@code null}
     * @return optional formatted coordinate summary
     */
    public static Optional<String> summarizeCoordinates(final List<?> coordinates) {
        if (coordinates == null || coordinates.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(coordinates.toString());
    }

    /**
     * Consults the synchronous {@link KeyformEditLifecycleEvent.BeforeVeto} state.
     *
     * @param entityKind target entity kind
     * @param entityId target entity ID
     * @param operation keyform edit operation kind
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount number of targeted keyform entries
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final KeyformEditLifecycleEvent.EntityKind entityKind,
            final String entityId,
            final KeyformEditLifecycleEvent.Operation operation,
            final Optional<String> coordinateSummary,
            final int editCount) {
        Objects.requireNonNull(entityKind, "entityKind");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(coordinateSummary, "coordinateSummary");
        return publisher.veto(KeyformEditLifecycleEvent.BeforeVeto.class, () -> {
            final KeyformEditLifecycleEvent.BeforeVeto.Callback callback =
                    KeyformEditLifecycleEvent.BeforeVeto.openCallback(
                            entityKind, entityId, operation, coordinateSummary, editCount);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public KeyformEditLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted ordinary keyform edit is starting.
     *
     * @param entityKind target entity kind
     * @param entityId target entity ID
     * @param operation keyform edit operation kind
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount number of targeted keyform entries
     */
    public void before(
            final KeyformEditLifecycleEvent.EntityKind entityKind,
            final String entityId,
            final KeyformEditLifecycleEvent.Operation operation,
            final Optional<String> coordinateSummary,
            final int editCount) {
        publisher.publishSync(new KeyformEditLifecycleEvent.Before(
                Objects.requireNonNull(entityKind, "entityKind"),
                Objects.requireNonNull(entityId, "entityId"),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(coordinateSummary, "coordinateSummary"),
                editCount));
    }

    /**
     * Announces asynchronously that an ordinary keyform edit took effect.
     *
     * @param entityKind target entity kind
     * @param entityId target entity ID
     * @param operation keyform edit operation kind
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount number of targeted keyform entries
     */
    public void on(
            final KeyformEditLifecycleEvent.EntityKind entityKind,
            final String entityId,
            final KeyformEditLifecycleEvent.Operation operation,
            final Optional<String> coordinateSummary,
            final int editCount) {
        publisher.publish(new KeyformEditLifecycleEvent.On(
                Objects.requireNonNull(entityKind, "entityKind"),
                Objects.requireNonNull(entityId, "entityId"),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(coordinateSummary, "coordinateSummary"),
                editCount));
    }

    /**
     * Announces asynchronously that an ordinary keyform edit settled.
     *
     * @param entityKind target entity kind
     * @param entityId target entity ID
     * @param operation keyform edit operation kind
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount number of targeted keyform entries
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final KeyformEditLifecycleEvent.EntityKind entityKind,
            final String entityId,
            final KeyformEditLifecycleEvent.Operation operation,
            final Optional<String> coordinateSummary,
            final int editCount,
            final boolean succeeded) {
        publisher.publish(new KeyformEditLifecycleEvent.After(
                Objects.requireNonNull(entityKind, "entityKind"),
                Objects.requireNonNull(entityId, "entityId"),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(coordinateSummary, "coordinateSummary"),
                editCount,
                succeeded));
    }

    /**
     * Executes a void ordinary keyform mutation under the full {@code BeforeVeto -> Before -> On ->
     * After} lifecycle. If a subscriber vetoes in {@code BeforeVeto}, this method returns cleanly
     * without entering {@link DeferredSemanticLifecycleScope} or running {@code action}.
     *
     * @param entityKind target entity kind
     * @param entityId target entity ID
     * @param operation keyform edit operation kind
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount number of targeted keyform entries
     * @param action the mutation action to execute once admitted
     */
    public void runVoidLifecycle(
            final KeyformEditLifecycleEvent.EntityKind entityKind,
            final String entityId,
            final KeyformEditLifecycleEvent.Operation operation,
            final Optional<String> coordinateSummary,
            final int editCount,
            final Runnable action) {
        Objects.requireNonNull(entityKind, "entityKind");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(coordinateSummary, "coordinateSummary");
        Objects.requireNonNull(action, "action");
        if (isActiveOnCurrentThread()) {
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        action.run();
                        return Boolean.TRUE;
                    },
                    Boolean::booleanValue);
            return;
        }
        if (veto(entityKind, entityId, operation, coordinateSummary, editCount).isPresent()) {
            return;
        }
        DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(entityKind, entityId, operation, coordinateSummary, editCount);
                    boolean succeeded = false;
                    try {
                        runWithinActiveScope(() -> {
                            action.run();
                            return null;
                        });
                        on(entityKind, entityId, operation, coordinateSummary, editCount);
                        succeeded = true;
                        return Boolean.TRUE;
                    } finally {
                        after(entityKind, entityId, operation, coordinateSummary, editCount, succeeded);
                    }
                },
                Boolean::booleanValue);
    }

    /**
     * Executes a void ordinary keyform mutation under the full {@code BeforeVeto -> Before -> On ->
     * After} lifecycle while reporting whether {@code stateReader}'s observed state changed to the
     * enclosing {@link DeferredSemanticLifecycleScope}.
     *
     * @param entityKind target entity kind
     * @param entityId target entity ID
     * @param operation keyform edit operation kind
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount number of targeted keyform entries
     * @param stateReader before/after state reader used to distinguish changed vs. no-op writes
     * @param action the mutation action to execute once admitted
     * @param <T> state snapshot type
     */
    public <T> void runVoidLifecycle(
            final KeyformEditLifecycleEvent.EntityKind entityKind,
            final String entityId,
            final KeyformEditLifecycleEvent.Operation operation,
            final Optional<String> coordinateSummary,
            final int editCount,
            final Supplier<T> stateReader,
            final Runnable action) {
        Objects.requireNonNull(entityKind, "entityKind");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(coordinateSummary, "coordinateSummary");
        Objects.requireNonNull(stateReader, "stateReader");
        Objects.requireNonNull(action, "action");
        if (isActiveOnCurrentThread()) {
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        final T beforeState = stateReader.get();
                        action.run();
                        return !Objects.equals(beforeState, stateReader.get());
                    },
                    Boolean::booleanValue);
            return;
        }
        if (veto(entityKind, entityId, operation, coordinateSummary, editCount).isPresent()) {
            return;
        }
        DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final T beforeState = stateReader.get();
                    before(entityKind, entityId, operation, coordinateSummary, editCount);
                    boolean succeeded = false;
                    try {
                        runWithinActiveScope(() -> {
                            action.run();
                            return null;
                        });
                        on(entityKind, entityId, operation, coordinateSummary, editCount);
                        succeeded = true;
                        return !Objects.equals(beforeState, stateReader.get());
                    } finally {
                        after(entityKind, entityId, operation, coordinateSummary, editCount, succeeded);
                    }
                },
                Boolean::booleanValue);
    }
}
