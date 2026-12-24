package dev.turboism.ui.toolbar;

import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import java.util.function.Consumer;

/**
 * Toolbar-facing subscription seam for project-file operation completion events.
 *
 * <p>Decouples {@code dev.turboism.ui.toolbar} from {@code dev.turboism.adapter.cubism.lifecycle}
 * so vertical-toolbar host operations can observe document close completions without reaching
 * upward into adapters.</p>
 */
public interface ProjectFileCompletionSource {

    /**
     * Registers a runtime-owned synchronous completion listener.
     *
     * @param listener the completion consumer to register
     */
    void registerCompletionListener(Consumer<ProjectFileOperationResult> listener);

    /**
     * Detaches a previously registered runtime completion listener.
     *
     * @param listener the completion consumer to unregister
     */
    void unregisterCompletionListener(Consumer<ProjectFileOperationResult> listener);
}
