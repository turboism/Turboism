package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of Cubism's exit request before process shutdown.
 *
 * @param editor the editor
 * @param accepted the accepted
 * @param failureType the failure type
 */
@CubismEditor
public record EditorExitResult(EditorLifecycleSnapshot editor, boolean accepted, Optional<String> failureType) {
    /**
     * Creates a new {@code EditorExitResult} instance.
     *
     * @param editor the editor
     * @param accepted the accepted
     * @param failureType the failure type
     */
    public EditorExitResult {
        editor = Objects.requireNonNull(editor, "editor");
        failureType = Objects.requireNonNull(failureType, "failureType");
        if (accepted && failureType.isPresent()) {
            throw new IllegalArgumentException("accepted exit cannot have failureType");
        }
    }
}
