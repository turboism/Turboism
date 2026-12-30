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
     * Pure marker interface for service implementations whose write paths consult {@code BeforeVeto}
     * before entering {@link #enterIfPresent}, {@link #enterConfirmedIfPresent}, or
     * {@link #enterAsyncIfPresent}.
     *
     * <p>This interface intentionally defines no methods so JDK dynamic proxies and existing
     * marker-only implementations remain unaffected. Delegating wrappers whose veto-guarded status
     * depends on their underlying target should implement {@link ConditionalVetoGuarded} instead.
     */
    public interface VetoGuarded {}

    /**
     * Sub-interface of {@link VetoGuarded} for delegating wrappers (such as {@code SessionModel}
     * or {@code SessionDrawable}) whose veto-guarded status depends on their underlying target so
     * non-veto-guarded implementations (such as {@code CoreBackedCubismModelAccess} or test stubs)
     * fall back to eager semantic wrapping.
     */
    public interface ConditionalVetoGuarded extends VetoGuarded {
        /**
         * Returns whether this wrapper's underlying target guards writes with {@code BeforeVeto}
         * and claims a deferred semantic scope upon admission.
         *
         * @return {@code true} if veto-guarded, {@code false} to fall back to eager semantics
         */
        boolean isVetoGuarded();
    }

    /**
     * Returns whether {@code candidate} is a veto-guarded delegate, respecting wrapper chains
     * implementing {@link ConditionalVetoGuarded} without invoking methods on pure
     * {@link VetoGuarded} markers or dynamic proxies.
     *
     * @param candidate delegate object to inspect, may be {@code null}
     * @return {@code true} if {@code candidate} is veto-guarded
     */
    public static boolean isVetoGuarded(final Object candidate) {
        if (candidate instanceof ConditionalVetoGuarded conditional) {
            return conditional.isVetoGuarded();
        }
        return candidate instanceof VetoGuarded;
    }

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
     * Callback invoked once an admitted asynchronous write enters {@link #enterAsyncIfPresent} or
     * {@link #enterAsyncConfirmedIfPresent}.
     */
    @FunctionalInterface
    public interface AsyncConfirmedRunner {
        /**
         * Wraps the admitted asynchronous execution and returns a {@link CompletionStage}
         * coordinating semantic lifecycle events and upstream cancellation.
         *
         * @param <T> completion value type
         * @param admittedInvocation supplier initiating the admitted async operation
         * @param confirmedPredicate predicate deciding whether the completed result confirms the
         *     operation
         * @return wrapped completion stage
         */
        <T> CompletionStage<T> run(
                Supplier<? extends CompletionStage<T>> admittedInvocation, Predicate<T> confirmedPredicate);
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
        CURRENT.set(new DeferredScope(runner, null, null));
        try {
            return action.get();
        } finally {
            installScope(previous);
        }
    }

    /**
     * Installs a deferred semantic runner with staged {@code Before} activation support on the
     * current thread for the duration of {@code action}.
     *
     * <p>Downstream veto-guarded paths may either claim the scope via {@link #enterIfPresent} (which
     * runs {@code runner}) or activate only the semantic {@code Before} phase via
     * {@link #activateBeforeIfPresent()} (which runs {@code beforeActivator} at most once and lets
     * the outer caller settle {@code On}/{@code After} when {@code action} returns).</p>
     *
     * @param <T> return type of {@code action}
     * @param runner semantic wrapper invoked if {@code action} claims the scope via {@link #enterIfPresent}
     * @param beforeActivator staged callback publishing only semantic {@code Before} upon admission
     * @param operationKey optional operation identifier exposed via {@link #isActivatedOperation} once
     *     {@code beforeActivator} has been activated
     * @param action veto-guarded service invocation
     * @return the result returned by {@code action}
     */
    public static <T> T withDeferredSemantic(
            final ConfirmedRunner runner,
            final Runnable beforeActivator,
            final Object operationKey,
            final Supplier<T> action) {
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(beforeActivator, "beforeActivator");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        CURRENT.set(new DeferredScope(runner, beforeActivator, operationKey));
        try {
            return action.get();
        } finally {
            installScope(previous);
        }
    }

    /**
     * Installs an asynchronous deferred semantic runner on the current thread for the duration of
     * {@code action}.
     *
     * @param <T> completion value type of the returned stage
     * @param runner async semantic wrapper invoked only if {@code action} is admitted past {@code
     *     BeforeVeto}
     * @param action veto-guarded async service invocation
     * @return the completion stage returned by {@code action}
     */
    public static <T> CompletionStage<T> withDeferredSemanticAsync(
            final AsyncConfirmedRunner runner, final Supplier<? extends CompletionStage<T>> action) {
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(action, "action");
        final DeferredScope previous = CURRENT.get();
        CURRENT.set(DeferredScope.async(runner));
        try {
            return action.get();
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
        if (scope == null || !scope.claimSync()) {
            return admittedExecution.get();
        }
        final AtomicReference<T> result = new AtomicReference<>();
        scope.runSync(() -> {
            final T value = admittedExecution.get();
            result.set(value);
            return confirmedPredicate.test(value);
        });
        return result.get();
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

    /**
     * Claims the active asynchronous deferred semantic runner (if present and unclaimed) and
     * executes {@code admittedInvocation} inside it, using {@code confirmedPredicate} to report
     * confirmation upon stage completion.
     *
     * @param <T> completion value type
     * @param admittedInvocation async write invocation running after {@code BeforeVeto} admission
     * @param confirmedPredicate predicate deciding whether the completed result confirms the
     *     operation
     * @return completion stage for the admitted operation
     */
    public static <T> CompletionStage<T> enterAsyncIfPresent(
            final Supplier<? extends CompletionStage<T>> admittedInvocation, final Predicate<T> confirmedPredicate) {
        Objects.requireNonNull(admittedInvocation, "admittedInvocation");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        final DeferredScope scope = CURRENT.get();
        if (scope == null || !scope.claimAsync()) {
            return admittedInvocation.get();
        }
        return scope.runAsync(admittedInvocation, confirmedPredicate);
    }

    /**
     * Claims the active asynchronous deferred semantic runner (if present and unclaimed) and
     * executes {@code admittedInvocation} inside it, confirming the operation upon normal
     * completion.
     *
     * @param <T> completion value type
     * @param admittedInvocation async write invocation running after {@code BeforeVeto} admission
     * @return completion stage for the admitted operation
     */
    public static <T> CompletionStage<T> enterAsyncConfirmedIfPresent(
            final Supplier<? extends CompletionStage<T>> admittedInvocation) {
        return enterAsyncIfPresent(admittedInvocation, ignored -> true);
    }

    /**
     * Idempotently activates the staged semantic {@code Before} callback on the current thread's
     * deferred scope, if one is present, supports staged activation, and has not yet been claimed.
     *
     * @return {@code true} if this call claimed the scope and activated {@code Before}
     */
    public static boolean activateBeforeIfPresent() {
        final DeferredScope scope = CURRENT.get();
        return scope != null && scope.activateBefore();
    }

    /**
     * Records that a downstream synchronous {@code BeforeVeto} check cancelled the operation
     * executing under the current thread's deferred semantic scope, if one is active.
     */
    public static void recordVeto() {
        final DeferredScope scope = CURRENT.get();
        if (scope != null) {
            scope.recordVeto();
        }
    }

    /**
     * Returns whether a downstream synchronous {@code BeforeVeto} check recorded a veto against the
     * current thread's active deferred semantic scope.
     *
     * @return {@code true} if a veto was recorded on the active scope, {@code false} otherwise
     */
    public static boolean wasVetoed() {
        final DeferredScope scope = CURRENT.get();
        return scope != null && scope.wasVetoed();
    }

    /**
     * Returns whether the current thread's deferred semantic scope has activated staged
     * {@code Before} publication for the given operation key.
     *
     * @param operationKey operation identifier to match against the active scope
     * @return {@code true} if the active scope was activated for {@code operationKey}
     */
    public static boolean isActivatedOperation(final Object operationKey) {
        Objects.requireNonNull(operationKey, "operationKey");
        final DeferredScope scope = CURRENT.get();
        return scope != null && scope.isActivatedOperation(operationKey);
    }

    private static void installScope(final DeferredScope scope) {
        if (scope == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(scope);
        }
    }

    private static final class DeferredScope {
        private final ConfirmedRunner syncRunner;
        private final AsyncConfirmedRunner asyncRunner;
        private final Runnable beforeActivator;
        private final Object operationKey;
        private final AtomicBoolean claimed = new AtomicBoolean(false);
        private final AtomicBoolean activated = new AtomicBoolean(false);
        private final AtomicBoolean vetoed = new AtomicBoolean(false);

        private DeferredScope(
                final ConfirmedRunner syncRunner, final Runnable beforeActivator, final Object operationKey) {
            this.syncRunner = syncRunner;
            this.asyncRunner = null;
            this.beforeActivator = beforeActivator;
            this.operationKey = operationKey;
        }

        private DeferredScope(final AsyncConfirmedRunner asyncRunner) {
            this.syncRunner = null;
            this.asyncRunner = asyncRunner;
            this.beforeActivator = null;
            this.operationKey = null;
        }

        private static DeferredScope async(final AsyncConfirmedRunner runner) {
            return new DeferredScope(runner);
        }

        private boolean claimSync() {
            return syncRunner != null && claimed.compareAndSet(false, true);
        }

        private boolean claimAsync() {
            return asyncRunner != null && claimed.compareAndSet(false, true);
        }

        private boolean activateBefore() {
            if (beforeActivator == null || !claimed.compareAndSet(false, true)) {
                return false;
            }
            activated.set(true);
            beforeActivator.run();
            return true;
        }

        private void recordVeto() {
            vetoed.set(true);
        }

        private boolean wasVetoed() {
            return vetoed.get();
        }

        private boolean isActivatedOperation(final Object key) {
            return activated.get() && Objects.equals(operationKey, key);
        }

        private void runSync(final BooleanSupplier admittedOutcome) {
            syncRunner.run(admittedOutcome);
        }

        private <T> CompletionStage<T> runAsync(
                final Supplier<? extends CompletionStage<T>> admittedInvocation,
                final Predicate<T> confirmedPredicate) {
            return asyncRunner.run(admittedInvocation, confirmedPredicate);
        }
    }
}
