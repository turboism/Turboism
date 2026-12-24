package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Configures and runs auto-yure generation for the active modeling selection without opening a dialog.
 *
 * @param syncLeftRight whether left and right swing parameters are synchronized
 * @param rootDirection root direction mode name (e.g., {@code "TOP"}, {@code "BOTTOM"}, {@code "LEFT"}, {@code "RIGHT"})
 * @param flip whether to invert the swing direction
 */
@CubismEditor(from = "5.1.00")
public record EditorCreateYureRequest(boolean syncLeftRight, String rootDirection, boolean flip)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated auto-yure request.
     *
     * @param syncLeftRight whether left and right swing parameters are synchronized
     * @param rootDirection root direction mode name (e.g., {@code "TOP"}, {@code "BOTTOM"}, {@code "LEFT"}, {@code "RIGHT"})
     * @param flip whether to invert the swing direction
     */
    public EditorCreateYureRequest {
        Objects.requireNonNull(rootDirection, "rootDirection");
        if (rootDirection.isBlank()) {
            throw new IllegalArgumentException("rootDirection must not be blank");
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CREATE_YURE;
    }
}
