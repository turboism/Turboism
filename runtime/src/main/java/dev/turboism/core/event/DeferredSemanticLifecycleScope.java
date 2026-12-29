package dev.turboism.core.event;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Thread-scoped coordination seam allowing a facade-level semantic lifecycle wrapper (such as
 * {@code CubismOperationLifecycleEvent}) to be deferred until a domain service's synchronous
 * {@code BeforeVeto} check admits the operation.
 *
 * <p>When a service implementing {@link VetoGuarded} is invoked inside
 * {@link #withDeferredSemantic}, {@code BeforeVeto} executes before any semantic {@code Before}
 * event is published. If {@code BeforeVeto} cancels the operation, {@link #enterIfPresent} is
 * never reached and zero semantic lifecycle phases are emitted. If {@code BeforeVeto} admits the
 * operation, {@link #enterIfPresent} claims the deferred runner once so semantic {@code Before},
 * {@code On}, and {@code After} wrap the admitted write cleanly.
 *
 * <p>Synchronous cross-thread dispatch boundaries (such as {@code EdtDispatch.call}) may capture
 * the calling thread's active scope with {@link #capture()} and install it around the target
 * thread's execution with {@link #callWithSnapshot} or {@link #runWithSnapshot}, restoring the
 * target thread's previous scope in {@code finally}.
 */
public final class DeferredSemanticLifecycleScope {

    private static final ThreadLocal<DeferredScope> CURRENT = new ThreadLocal<>();

    private DeferredSemanticLifecycleScope() {}

    /**
     * Opaque snapshot of the calling thread's active deferred semantic scope, captured before
     * handing synchronous work to another thread and restored around that execution.
     */
    public static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(null);

        private final DeferredScope scope;

        private Snapshot(final DeferredScope scope) {
            this.scope = scope;
        }
    }

    /**
     * Marker interface for service implementations whose write paths consult {@code BeforeVeto}
     * before entering {@link #enterIfPresent} or {@link #enterConfirmedIfPresent}.
     */
    public interface VetoGuarded {}

    /**
     * Callback invoked once an admitted write enters {@link #enterIfPresent} or
     * {@link #enterConfirmedIfPresent}.
     */
    @FunctionalInterface
    public interface ConfirmedRunner {
        /**
         * Wraps the admitted execution whose boolean return value indicates whether the semantic
         * operation was confirmed.
         *
         * @param admittedOutcome supplier executing the admitted write and returning {@code true}
         *     when confirmed
         */
        void run(BooleanSupplier admittedOutcome);
    }

    /**
     * Callback invoked once an admitted asynchronous write enters {@link #enterAsyncIfPresent}.
     */
    @FunctionalInterface
    public interface AsyncRunner {
        /**
         * Wraps an admitted asynchronous execution whose completed result is classified by
         * {@code confirmedPredicate}.
         *
         * @param <T> result type produced by the returned stage
         * @param admittedStage supplier initiating the admitted asynchronous write
         * @param confirmedPredicate predicate deciding whether the completed result confirms the
         *     operation
         * @return wrapped completion stage completing with the admitted write's outcome
         */
        <T> CompletionStage<T> run(
                Supplier<? extends CompletionStage<T>> admittedStage, Predicate<T> confirmedPredicate);
    }

    /**
     * Captures the current thread's active deferred semantic scope, or an empty snapshot when none
     * is active.
     *
     * @return opaque snapshot of the active scope
     */
    public static Snapshot capture() {
        final DeferredScope scope = CURRENT.get();
        return scope == null ? Snapshot.EMPTY : new Snapshot(scope);
    }

    /**
     * Returns an empty snapshot that isolates a dispatched task from any deferred semantic scope
     * active on the executing thread.
     *
     * @return empty scope snapshot
     */
    public static Snapshot emptySnapshot() {
        return Snapshot.EMPTY;
    }

    /**
     * Executes {@code action} with {@code snapshot} installed on the current thread, restoring any
     * previously active scope in {@code finally}.
     *
     * @param <T> return type of {@code action}
     * @param snapshot snapshot captured on the calling thread or {@link #emptySnapshot()}
     * @param action synchronous task to execute under {@code snapshot}
     * @return the result returned by {@code action}
     * @throws Exception if {@code action} throws a checked exception
     */
    public static <T> T callWithSnapshot(final Snapshot snapshot, final Callable<T> action) throws Exception {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        if (previous == snapshot.scope) {
            return action.call();
        }
        installScope(snapshot.scope);
        try {
            return action.call();
        } finally {
            installScope(previous);
        }
    }

    /**
     * Executes {@code action} with {@code snapshot} installed on the current thread, restoring any
     * previously active scope in {@code finally}.
     *
     * @param <T> return type of {@code action}
     * @param snapshot snapshot captured on the calling thread or {@link #emptySnapshot()}
     * @param action synchronous supplier to execute under {@code snapshot}
     * @return the result returned by {@code action}
     */
    public static <T> T runWithSnapshot(final Snapshot snapshot, final Supplier<T> action) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        if (previous == snapshot.scope) {
            return action.get();
        }
        installScope(snapshot.scope);
        try {
            return action.get();
        } finally {
            installScope(previous);
        }
    }

    /**
     * Executes {@code action} with {@code snapshot} installed on the current thread, restoring any
     * previously active scope in {@code finally}.
     *
     * @param snapshot snapshot captured on the calling thread or {@link #emptySnapshot()}
     * @param action runnable to execute under {@code snapshot}
     */
    public static void runWithSnapshot(final Snapshot snapshot, final Runnable action) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        if (previous == snapshot.scope) {
            action.run();
            return;
        }
        installScope(snapshot.scope);
        try {
            action.run();
        } finally {
            installScope(previous);
        }
    }

    /**
     * Installs a deferred semantic runner on the current thread for the duration of {@code action}.
     *
     * @param <T> return type of {@code action}
     * @param runner semantic wrapper invoked only if {@code action} is admitted past {@code
     *     BeforeVeto}
     * @param action veto-guarded service invocation
     * @return the result returned by {@code action}
     */
    public static <T> T withDeferredSemantic(final ConfirmedRunner runner, final Supplier<T> action) {
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        CURRENT.set(new DeferredScope(runner, null));
        try {
            return action.get();
        } finally {
            installScope(previous);
        }
    }

    /**
     * Installs a deferred asynchronous semantic runner on the current thread for the duration of
     * {@code action}.
     *
     * @param <T> result type produced by the returned stage
     * @param runner semantic wrapper invoked only if {@code action} is admitted past {@code
     *     BeforeVeto}
     * @param action veto-guarded asynchronous service invocation
     * @return the completion stage returned by {@code action}
     */
    public static <T> CompletionStage<T> withDeferredSemanticAsync(
            final AsyncRunner runner, final Supplier<? extends CompletionStage<T>> action) {
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        CURRENT.set(new DeferredScope(null, runner));
        try {
            return Objects.requireNonNull(action.get(), "stage");
        } finally {
            installScope(previous);
        }
    }

    /**
     * Claims the active deferred semantic runner (if present and unclaimed) and executes
     * {@code admittedExecution} inside it, using {@code confirmedPredicate} to report confirmation.
     *
     * @param <T> result type of {@code admittedExecution}
     * @param admittedExecution write execution running after {@code BeforeVeto} admission
     * @param confirmedPredicate predicate deciding whether the result confirms the operation
     * @return the result returned by {@code admittedExecution}
     */
    public static <T> T enterIfPresent(final Supplier<T> admittedExecution, final Predicate<T> confirmedPredicate) {
        Objects.requireNonNull(admittedExecution, "admittedExecution");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        final DeferredScope scope = CURRENT.get();
        if (scope == null || scope.runner == null || !scope.claim()) {
            return admittedExecution.get();
        }
        final AtomicReference<T> result = new AtomicReference<>();
        scope.run(() -> {
            final T value = admittedExecution.get();
            result.set(value);
            return confirmedPredicate.test(value);
        });
        return result.get();
    }

    /**
     * Claims the active deferred asynchronous semantic runner (if present and unclaimed) and
     * executes {@code admittedExecution} inside it, using {@code confirmedPredicate} to report
     * confirmation when the returned stage completes.
     *
     * @param <T> result type produced by the returned stage
     * @param admittedExecution asynchronous write execution running after {@code BeforeVeto}
     *     admission
     * @param confirmedPredicate predicate deciding whether the completed result confirms the
     *     operation
     * @return the completion stage returned by {@code admittedExecution} (wrapped when a deferred
     *     runner was claimed)
     */
    public static <T> CompletionStage<T> enterAsyncIfPresent(
            final Supplier<? extends CompletionStage<T>> admittedExecution, final Predicate<T> confirmedPredicate) {
        Objects.requireNonNull(admittedExecution, "admittedExecution");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        final DeferredScope scope = CURRENT.get();
        if (scope == null || scope.asyncRunner == null || !scope.claim()) {
            return Objects.requireNonNull(admittedExecution.get(), "stage");
        }
        return scope.runAsync(admittedExecution, confirmedPredicate);
    }

    /**
     * Claims the active deferred semantic runner (if present and unclaimed) and executes a void
     * write whose normal completion confirms the operation.
     *
     * @param admittedExecution write execution running after {@code BeforeVeto} admission
     */
    public static void enterConfirmedIfPresent(final Runnable admittedExecution) {
        Objects.requireNonNull(admittedExecution, "admittedExecution");
        enterIfPresent(
                () -> {
                    admittedExecution.run();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    private static void installScope(final DeferredScope scope) {
        if (scope == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(scope);
        }
    }

    private static final class DeferredScope {
        private final ConfirmedRunner runner;
        private final AsyncRunner asyncRunner;
        private final AtomicBoolean claimed = new AtomicBoolean(false);

        private DeferredScope(final ConfirmedRunner runner, final AsyncRunner asyncRunner) {
            this.runner = runner;
            this.asyncRunner = asyncRunner;
        }

        private boolean claim() {
            return claimed.compareAndSet(false, true);
        }

        private void run(final BooleanSupplier admittedOutcome) {
            runner.run(admittedOutcome);
        }

        private <T> CompletionStage<T> runAsync(
                final Supplier<? extends CompletionStage<T>> admittedStage, final Predicate<T> confirmedPredicate) {
            return asyncRunner.run(admittedStage, confirmedPredicate);
        }
    }
}
