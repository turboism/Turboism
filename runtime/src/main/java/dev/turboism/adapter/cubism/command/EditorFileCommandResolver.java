package dev.turboism.adapter.cubism.command;

import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;

/** Runtime-owned authorization seam that resolves an opaque SDK file grant. */
public interface EditorFileCommandResolver {
    /**
     * Resolves an opaque SDK file-grant request into the concrete command the adapter
     * executes.
     *
     * @param request the plugin-visible request
     * @return the resolved command, or {@code null} when the grant cannot be resolved and
     *         the caller must fail closed
     */
    ResolvedEditorFileCommand resolve(EditorFileCommandRequest request);

    /**
     * Resolves a single active READ {@link UserFileHandle} grant into its validated host path.
     *
     * @param handle opaque SDK user-file handle
     * @return validated host path, or {@code null} when the grant cannot be admitted
     */
    default Path resolveReadFile(final UserFileHandle handle) {
        return null;
    }

    /**
     * Resolves a write-mode {@link UserFileHandle} grant for file-backed parameterized export commands.
     *
     * @param file the opaque user-file grant
     * @param overwritePolicy overwrite policy enforced against existing targets
     * @return the validated target path, or {@code null} when the grant cannot be resolved
     */
    default Path resolveWriteTarget(final UserFileHandle file, final EditorOverwritePolicy overwritePolicy) {
        return null;
    }

    /**
     * A resolver for when no authorization seam is attached.
     *
     * @return a resolver that answers {@code null} for every request
     */
    static EditorFileCommandResolver unavailable() {
        return request -> null;
    }
}
