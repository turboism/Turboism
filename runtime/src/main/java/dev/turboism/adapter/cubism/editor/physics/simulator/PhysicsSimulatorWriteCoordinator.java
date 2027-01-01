package dev.turboism.adapter.cubism.editor.physics.simulator;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Unified write coordinator for Physics Simulator preset-store, session-state, and window
 * mutations.
 *
 * <p>Encapsulates the full four-phase {@link PhysicsSimulatorLifecycleEvent} sequence
 * ({@code BeforeVeto} -> {@code Before} -> mutation -> {@code On} -> {@code After(succeeded)})
 * without requiring an active model, so app-global preset store mutations work even when no model
 * document is open. When a caller installs a deferred semantic scope via
 * {@link DeferredSemanticLifecycleScope#withDeferredSemantic}, the wrapper is entered only after
 * {@code BeforeVeto} admits the operation, ensuring a vetoed write emits zero derived semantic
 * lifecycle phases.</p>
 */
public final class PhysicsSimulatorWriteCoordinator {

    private PhysicsSimulatorWriteCoordinator() {}

    /**
     * Executes one Physics Simulator write where normal completion confirms the write.
     *
     * @param <T> return type of the write action
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed Physics Simulator operation kind
     * @param subjectId optional stable subject identifier
     * @param action mutation action executed only if {@code BeforeVeto} admits the write
     * @return the result returned by {@code action}
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    public static <T> T execute(
            final PhysicsSimulatorLifecycleEvents lifecycleEvents,
            final PhysicsSimulatorLifecycleEvent.Operation operation,
            final Optional<String> subjectId,
            final Supplier<T> action) {
        return execute(lifecycleEvents, operation, subjectId, action, ignored -> true);
    }

    /**
     * Executes one Physics Simulator write, emitting {@code On} and {@code After(succeeded=true)}
     * only when {@code reachedResult} confirms the outcome.
     *
     * @param <T> return type of the write action
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed Physics Simulator operation kind
     * @param subjectId optional stable subject identifier
     * @param action mutation action executed only if {@code BeforeVeto} admits the write
     * @param reachedResult predicate deciding whether the returned result confirms a real write
     * @return the result returned by {@code action}
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    public static <T> T execute(
            final PhysicsSimulatorLifecycleEvents lifecycleEvents,
            final PhysicsSimulatorLifecycleEvent.Operation operation,
            final Optional<String> subjectId,
            final Supplier<T> action,
            final Predicate<T> reachedResult) {
        Objects.requireNonNull(operation, "operation");
        final Optional<String> subject = Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(reachedResult, "reachedResult");
        final PhysicsSimulatorLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsSimulatorLifecycleEvents();

        final Optional<String> vetoReason = events.veto(operation, subject);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(vetoMessage(operation, vetoReason.orElseThrow()));
        }

        final boolean[] confirmed = {false};
        final Supplier<T> admittedExecution = () -> {
            events.before(operation, subject);
            boolean succeeded = false;
            try {
                final T result = action.get();
                succeeded = reachedResult.test(result);
                confirmed[0] = succeeded;
                if (succeeded) {
                    events.on(operation, subject);
                }
                return result;
            } finally {
                events.after(operation, succeeded, subject);
            }
        };
        return DeferredSemanticLifecycleScope.enterIfPresent(admittedExecution, ignored -> confirmed[0]);
    }

    /**
     * Executes one void Physics Simulator write where normal completion confirms the write.
     *
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed Physics Simulator operation kind
     * @param subjectId optional stable subject identifier
     * @param action mutation action executed only if {@code BeforeVeto} admits the write
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    public static void executeVoid(
            final PhysicsSimulatorLifecycleEvents lifecycleEvents,
            final PhysicsSimulatorLifecycleEvent.Operation operation,
            final Optional<String> subjectId,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        execute(
                lifecycleEvents,
                operation,
                subjectId,
                () -> {
                    action.run();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    /**
     * Normalizes an optional subject identifier string, returning empty for null or blank inputs.
     *
     * @param value raw subject identifier
     * @return trimmed non-blank identifier, or empty
     */
    public static Optional<String> optionalSubject(final String value) {
        if (value == null) {
            return Optional.empty();
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    private static String vetoMessage(final PhysicsSimulatorLifecycleEvent.Operation operation, final String reason) {
        return "Physics simulator operation " + operation.name() + " was vetoed: " + reason;
    }
}
