package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.modeling.EditorCommandLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link EditorCommandLifecycleEvent} states emitted by no-argument
 * write {@link EditorCommand} invocations not owned by a more specific domain lifecycle family.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and coordinates with {@link DeferredSemanticLifecycleScope} so vetoed commands
 * suppress outer {@code CubismOperationLifecycleEvent} emission.</p>
 */
public final class EditorCommandLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Editor command lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned editor command observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /** Disconnects the currently attached session broker on session close or detach. */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Reports whether the current thread is already inside an active editor-command lifecycle
     * scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested editor command
     * writes on the same thread do not double-publish {@link EditorCommandLifecycleEvent} phases.
     *
     * @param <T> return type of {@code action}
     * @param action work to execute inside the active scope
     * @return value returned by {@code action}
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
     * Consults the synchronous {@link EditorCommandLifecycleEvent.BeforeVeto} state.
     *
     * @param command the editor command
     * @param category the command category
     * @param detail optional summary of command scope
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final EditorCommand command,
            final EditorCommandLifecycleEvent.Category category,
            final Optional<String> detail) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(EditorCommandLifecycleEvent.BeforeVeto.class, () -> {
            final EditorCommandLifecycleEvent.BeforeVeto.Callback callback =
                    EditorCommandLifecycleEvent.BeforeVeto.openCallback(command, category, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public EditorCommandLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted editor command write is starting.
     *
     * @param command the editor command
     * @param category the command category
     * @param detail optional summary of command scope
     */
    public void before(
            final EditorCommand command,
            final EditorCommandLifecycleEvent.Category category,
            final Optional<String> detail) {
        publisher.publishSync(new EditorCommandLifecycleEvent.Before(
                Objects.requireNonNull(command, "command"),
                Objects.requireNonNull(category, "category"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that an editor command write succeeded on the host.
     *
     * @param command the editor command
     * @param category the command category
     * @param detail optional summary of command scope
     */
    public void on(
            final EditorCommand command,
            final EditorCommandLifecycleEvent.Category category,
            final Optional<String> detail) {
        publisher.publish(new EditorCommandLifecycleEvent.On(
                Objects.requireNonNull(command, "command"),
                Objects.requireNonNull(category, "category"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that an editor command write settled.
     *
     * @param command the editor command
     * @param category the command category
     * @param detail optional summary of command scope
     * @param succeeded whether the command completed successfully
     */
    public void after(
            final EditorCommand command,
            final EditorCommandLifecycleEvent.Category category,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new EditorCommandLifecycleEvent.After(
                Objects.requireNonNull(command, "command"),
                Objects.requireNonNull(category, "category"),
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Executes a command write inside the full {@link EditorCommandLifecycleEvent} lifecycle
     * ({@code BeforeVeto} -> {@code Before} -> action -> {@code On} -> {@code After}), coordinating
     * with any ambient {@link DeferredSemanticLifecycleScope}.
     *
     * @param <T> command result type
     * @param command the editor command
     * @param category the command category
     * @param detail optional detail summary
     * @param onVetoed supplier producing the rejected result when vetoed
     * @param action the host write action to execute when admitted
     * @param succeededPredicate predicate classifying whether the action result succeeded
     * @return the vetoed or executed result
     */
    public <T> T runLifecycle(
            final EditorCommand command,
            final EditorCommandLifecycleEvent.Category category,
            final Optional<String> detail,
            final Supplier<T> onVetoed,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(onVetoed, "onVetoed");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> vetoReason = veto(command, category, detail);
        if (vetoReason.isPresent()) {
            return onVetoed.get();
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(command, category, detail);
                    boolean succeeded = false;
                    try {
                        final T result = runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (succeeded) {
                            on(command, category, detail);
                        }
                        return result;
                    } finally {
                        after(command, category, detail, succeeded);
                    }
                },
                succeededPredicate);
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session
     * broker.
     *
     * @return a detached publisher
     */
    public static EditorCommandLifecycleEvents disabled() {
        return new EditorCommandLifecycleEvents();
    }
}
