package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Creates a parameter bound to the currently selected rotation deformers without opening a dialog.
 *
 * @param parameterName non-blank display name for the new parameter
 * @param parameterId non-blank identifier for the new parameter
 * @param angleRange positive finite rotation angle range in degrees
 * @param insertIndex non-negative insertion index in the parameter list
 */
@CubismEditor
public record EditorAddParameterForRotationDeformerRequest(
        String parameterName, String parameterId, float angleRange, int insertIndex)
        implements EditorParameterizedRequest {

    /**
     * Validates parameter name, parameter identifier, angle range, and insertion index.
     *
     * @param parameterName non-blank display name for the new parameter
     * @param parameterId non-blank identifier for the new parameter
     * @param angleRange positive finite rotation angle range in degrees
     * @param insertIndex non-negative insertion index in the parameter list
     */
    public EditorAddParameterForRotationDeformerRequest {
        Objects.requireNonNull(parameterName, "parameterName");
        parameterName = parameterName.trim();
        if (parameterName.isEmpty()) {
            throw new IllegalArgumentException("parameterName must not be blank");
        }
        Objects.requireNonNull(parameterId, "parameterId");
        parameterId = parameterId.trim();
        if (parameterId.isEmpty()) {
            throw new IllegalArgumentException("parameterId must not be blank");
        }
        if (!Float.isFinite(angleRange) || angleRange <= 0.0f) {
            throw new IllegalArgumentException("angleRange must be finite and > 0");
        }
        if (insertIndex < 0) {
            throw new IllegalArgumentException("insertIndex must be >= 0");
        }
    }

    /**
     * @return the parameterized command this request drives: add parameter for rotation deformer
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER;
    }
}
