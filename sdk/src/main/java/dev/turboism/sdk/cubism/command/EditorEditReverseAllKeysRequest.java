package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Reverses all keyforms along a target parameter for the currently selected modeling objects
 * without opening a dialog.
 *
 * @param parameterId non-blank target parameter identifier
 */
@CubismEditor
public record EditorEditReverseAllKeysRequest(String parameterId) implements EditorParameterizedRequest {

    /**
     * Validates that the parameter identifier is non-blank.
     *
     * @param parameterId non-blank target parameter identifier
     */
    public EditorEditReverseAllKeysRequest {
        Objects.requireNonNull(parameterId, "parameterId");
        parameterId = parameterId.trim();
        if (parameterId.isEmpty()) {
            throw new IllegalArgumentException("parameterId must not be blank");
        }
    }

    /**
     * @return the parameterized command this request drives: reverse all keys on a parameter
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS;
    }
}
