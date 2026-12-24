package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Inverts movement on a parameter for the currently selected modeling objects without opening a
 * dialog.
 *
 * @param parameterId non-blank target parameter identifier
 * @param invertHorizontal whether to invert horizontal movement
 * @param invertVertical whether to invert vertical movement
 */
@CubismEditor
public record EditorInversionOfMovementRequest(String parameterId, boolean invertHorizontal, boolean invertVertical)
        implements EditorParameterizedRequest {

    /**
     * Validates that the parameter identifier is non-blank and at least one axis is inverted.
     *
     * @param parameterId non-blank target parameter identifier
     * @param invertHorizontal whether to invert horizontal movement
     * @param invertVertical whether to invert vertical movement
     */
    public EditorInversionOfMovementRequest {
        Objects.requireNonNull(parameterId, "parameterId");
        parameterId = parameterId.trim();
        if (parameterId.isEmpty()) {
            throw new IllegalArgumentException("parameterId must not be blank");
        }
        if (!invertHorizontal && !invertVertical) {
            throw new IllegalArgumentException("at least one inversion axis must be true");
        }
    }

    /**
     * @return the parameterized command this request drives: inversion of movement
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.INVERSION_OF_MOVEMENT;
    }
}
