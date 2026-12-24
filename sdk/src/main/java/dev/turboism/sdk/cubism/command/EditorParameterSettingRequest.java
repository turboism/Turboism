package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Updates a modeling parameter's display name, value range, default value, and repeat flag without
 * opening the parameter setting dialog.
 *
 * @param parameterId identifier of the parameter to update
 * @param name new non-blank parameter display name
 * @param minValue finite minimum parameter value
 * @param defaultValue finite default value in {@code [minValue, maxValue]}
 * @param maxValue finite maximum parameter value ({@code maxValue > minValue})
 * @param repeat whether the parameter wraps around (repeat mode)
 */
@CubismEditor
public record EditorParameterSettingRequest(
        String parameterId, String name, float minValue, float defaultValue, float maxValue, boolean repeat)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated parameter setting request.
     *
     * @param parameterId identifier of the parameter to update
     * @param name new non-blank parameter display name
     * @param minValue finite minimum parameter value
     * @param defaultValue finite default value in {@code [minValue, maxValue]}
     * @param maxValue finite maximum parameter value ({@code maxValue > minValue})
     * @param repeat whether the parameter wraps around (repeat mode)
     */
    public EditorParameterSettingRequest {
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(name, "name");
        if (parameterId.isBlank()) {
            throw new IllegalArgumentException("parameterId must not be blank");
        }
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (!Float.isFinite(minValue) || !Float.isFinite(defaultValue) || !Float.isFinite(maxValue)) {
            throw new IllegalArgumentException("Parameter bounds and default must be finite");
        }
        if (!(minValue < maxValue)) {
            throw new IllegalArgumentException(
                    "minValue (" + minValue + ") must be less than maxValue (" + maxValue + ")");
        }
        if (defaultValue < minValue || defaultValue > maxValue) {
            throw new IllegalArgumentException(
                    "defaultValue (" + defaultValue + ") must be within [" + minValue + ", " + maxValue + "]");
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.OPEN_PARAMETER_SETTING;
    }
}
