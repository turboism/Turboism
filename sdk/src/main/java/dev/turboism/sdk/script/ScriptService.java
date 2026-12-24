package dev.turboism.sdk.script;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Runtime-managed, out-of-process Python script discovery and execution.
 *
 * <p>Scripts run inside a managed companion CPython worker process and interact with the host
 * through a permission-checked, EDT-marshaled binary IPC gateway and the generated Pythonic
 * {@code turboism} SDK. Prefer immutable snapshots, shared-memory numerical buffers, and atomic
 * authoring transactions; use a Java plugin when code requires install-time bytecode hooks, raw
 * JDK Swing/AWT/OpenGL components, or sub-microsecond per-frame in-JVM execution.</p>
 */
public interface ScriptService {

    /**
     * Returns every discovered script.
     *
     * @return the list
     */
    List<ScriptDescriptor> list();

    /**
     * Returns the descriptor for {@code id}, or empty when no such script exists.
     *
     * @param id the ID
     * @return an optional find
     */
    Optional<ScriptDescriptor> find(ScriptId id);

    /**
     * Starts {@code request} as an out-of-process execution and returns its handle.
     *
     * @param request the script and arguments to run
     * @return the run
     */
    ScriptRunHandle run(ScriptRunRequest request);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns a fail-closed service: no scripts are listed and runs are rejected.
     *
     * @return the unavailable
     */
    static ScriptService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements ScriptService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<ScriptDescriptor> list() {
            return List.of();
        }

        @Override
        public Optional<ScriptDescriptor> find(final ScriptId id) {
            return Optional.empty();
        }

        @Override
        public ScriptRunHandle run(final ScriptRunRequest request) {
            final ScriptExecutionId id = new ScriptExecutionId("unavailable");
            final ScriptRunResult result = ScriptRunResult.failure(
                    id, ScriptRunStatus.REJECTED, "SCRIPT_RUNTIME_UNAVAILABLE", "Script runtime is unavailable.", "");
            return new ScriptRunHandle() {
                @Override
                public ScriptExecutionId id() {
                    return id;
                }

                @Override
                public java.util.concurrent.CompletionStage<ScriptRunResult> completion() {
                    return CompletableFuture.completedFuture(result);
                }

                @Override
                public boolean cancel() {
                    return false;
                }
            };
        }
    }
}
