package dev.turboism.adapter.cubism.editor.transaction;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Thread-local handoff for deferring a semantic lifecycle wrapper until after a veto-guarded
 * editor write coordinator admits the operation.
 *
 * <p>Facade entry points install a wrapper with {@link #withDeferredSemanticWrapper} and
 * veto-guarded write coordinators invoke {@link #invokeDeferredSemanticWrapper} only after
 * {@code BeforeVeto} admits the mutation, ensuring a vetoed write emits zero derived semantic
 * lifecycle phases.</p>
 */
public final class DeferredSemanticWrapper {

    private static final ThreadLocal<DeferredSemanticScope> DEFERRED_SEMANTIC_SCOPE = new ThreadLocal<>();

    private DeferredSemanticWrapper() {}

    /**
     * Installs a deferred semantic wrapper for the current thread so a veto-guarded write
     * coordinator can enter the semantic lifecycle only after {@code BeforeVeto} admits the
     * operation, ensuring a vetoed write emits zero derived semantic lifecycle phases.
     *
     * @param <T> return type of the wrapped action
     * @param wrapper operator that wraps the admitted execution supplier
     * @param action veto-guarded write entry point that will invoke
     *     {@link #invokeDeferredSemanticWrapper} after admission
     * @return the result returned by {@code action}
     */
    public static <T> T withDeferredSemanticWrapper(
            final Function<Supplier<Object>, Object> wrapper, final Supplier<T> action) {
        Objects.requireNonNull(wrapper, "wrapper");
        Objects.requireNonNull(action, "action");
        final DeferredSemanticScope previous = DEFERRED_SEMANTIC_SCOPE.get();
        DEFERRED_SEMANTIC_SCOPE.set(new DeferredSemanticScope(wrapper));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                DEFERRED_SEMANTIC_SCOPE.remove();
            } else {
                DEFERRED_SEMANTIC_SCOPE.set(previous);
            }
        }
    }

    /**
     * Claims any active thread-local deferred semantic wrapper installed by
     * {@link #withDeferredSemanticWrapper} and executes {@code admittedExecution} inside it, or
     * executes {@code admittedExecution} directly when no unclaimed wrapper is active.
     *
     * @param <T> return type of the admitted execution
     * @param admittedExecution write execution admitted by {@code BeforeVeto}
     * @return the result returned by {@code admittedExecution}
     */
    public static <T> T invokeDeferredSemanticWrapper(final Supplier<T> admittedExecution) {
        Objects.requireNonNull(admittedExecution, "admittedExecution");
        final DeferredSemanticScope scope = claimDeferredSemanticScope();
        if (scope == null) {
            return admittedExecution.get();
        }
        final AtomicReference<T> resultRef = new AtomicReference<>();
        scope.wrap(() -> {
            final T result = admittedExecution.get();
            resultRef.set(result);
            return result;
        });
        return resultRef.get();
    }

    private static DeferredSemanticScope claimDeferredSemanticScope() {
        final DeferredSemanticScope scope = DEFERRED_SEMANTIC_SCOPE.get();
        if (scope == null || !scope.claim()) {
            return null;
        }
        return scope;
    }

    private static final class DeferredSemanticScope {
        private final Function<Supplier<Object>, Object> wrapper;
        private boolean claimed;

        private DeferredSemanticScope(final Function<Supplier<Object>, Object> wrapper) {
            this.wrapper = wrapper;
        }

        private boolean claim() {
            if (claimed) {
                return false;
            }
            claimed = true;
            return true;
        }

        private void wrap(final Supplier<Object> action) {
            final Object unused = wrapper.apply(action);
            if (unused == null) {
                return;
            }
        }
    }
}
