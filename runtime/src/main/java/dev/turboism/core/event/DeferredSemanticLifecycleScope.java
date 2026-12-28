package dev.turboism.core.event;

import java.util.Objects;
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
 */
public final class DeferredSemanticLifecycleScope {

    private static final ThreadLocal<DeferredScope> CURRENT = new ThreadLocal<>();

    private DeferredSemanticLifecycleScope() {}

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
        CURRENT.set(new DeferredScope(runner));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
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
        if (scope == null || !scope.claim()) {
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

    private static final class DeferredScope {
        private final ConfirmedRunner runner;
        private boolean claimed;

        private DeferredScope(final ConfirmedRunner runner) {
            this.runner = runner;
        }

        private boolean claim() {
            if (claimed) {
                return false;
            }
            claimed = true;
            return true;
        }

        private void run(final BooleanSupplier admittedOutcome) {
            runner.run(admittedOutcome);
        }
    }
}
