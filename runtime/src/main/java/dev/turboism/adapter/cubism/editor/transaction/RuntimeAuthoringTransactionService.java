package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Runtime bridge from the public synchronous service to one current Editor binding. */
public final class RuntimeAuthoringTransactionService implements AuthoringTransactionService {

    private static final String BINDING_UNAVAILABLE = "cubism.authoring.transactions.binding-unavailable";

    private final EditorAuthoringTransactionCoordinator coordinator;
    private final Supplier<Optional<EditorAuthoringTransactionCoordinator.Binding>> binding;

    /**
     * Creates a service whose binding supplier is evaluated exactly once per root invocation.
     *
     * @param coordinator Runtime-owned ambient transaction coordinator
     * @param binding current plugin/document/model/thread binding supplier
     */
    public RuntimeAuthoringTransactionService(
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<Optional<EditorAuthoringTransactionCoordinator.Binding>> binding) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.binding = Objects.requireNonNull(binding, "binding");
    }

    /** Runs a source-only batch on the current transaction's host thread. */
    @Override
    public void batchStoredSourceWrites(final Runnable work) {
        Objects.requireNonNull(work, "work");
        EditorHostThread.requireHostThread("Cubism stored-source batch");
        coordinator.batchStoredSourceWrites(
                binding.get().orElseThrow(() -> new IllegalStateException("Authoring binding unavailable")), work);
    }

    /**
     * Executes one root authoring transaction entirely on the Cubism Editor host thread.
     *
     * <p>The binding supplier is evaluated inside the dispatch so the captured host thread,
     * ambient scope, work callback, native edit, refresh, and history verification are all
     * confined to the same Swing EDT.</p>
     */
    @Override
    public <T> AuthoringTransactionResult<T> execute(
            final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
        return dispatchRoot("Cubism authoring transaction", options, work, false);
    }

    @Override
    public <T> AuthoringTransactionResult<T> executeDryRun(
            final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
        return dispatchRoot("Cubism authoring dry-run transaction", options, work, true);
    }

    private <T> AuthoringTransactionResult<T> dispatchRoot(
            final String dispatchLabel,
            final AuthoringTransactionOptions options,
            final AuthoringTransactionWork<T> work,
            final boolean dryRun) {
        final AuthoringTransactionOptions checkedOptions = Objects.requireNonNull(options, "options");
        final AuthoringTransactionWork<T> checkedWork = Objects.requireNonNull(work, "work");
        return EditorHostThread.dispatch(dispatchLabel, () -> {
            final Optional<EditorAuthoringTransactionCoordinator.Binding> current;
            try {
                current = Objects.requireNonNull(binding.get(), "binding supplier result");
            } catch (RuntimeException failure) {
                return AuthoringTransactionResult.unavailable(BINDING_UNAVAILABLE);
            }
            if (current.isEmpty()) {
                return AuthoringTransactionResult.unavailable(BINDING_UNAVAILABLE);
            }
            return dryRun
                    ? coordinator.executeDryRun(current.orElseThrow(), checkedOptions, checkedWork)
                    : coordinator.execute(current.orElseThrow(), checkedOptions, checkedWork);
        });
    }
}
