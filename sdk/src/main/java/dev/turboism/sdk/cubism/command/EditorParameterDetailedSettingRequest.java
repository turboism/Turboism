package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import java.util.Objects;

/**
 * Updates a modeling parameter's display name, value range, default value, repeat flag, decimal
 * precision, and description in one atomic undoable command without opening the parameter setting
 * dialog.
 *
 * @param parameterId identifier of the parameter to update
 * @param name new non-blank parameter display name
 * @param minValue finite minimum parameter value
 * @param defaultValue finite default value in {@code [minValue, maxValue]}
 * @param maxValue finite maximum parameter value ({@code maxValue > minValue})
 * @param repeat whether the parameter wraps around (repeat mode)
 * @param decimalPlaces decimal precision in {@code [0, 6]} with derived {@code snapEpsilon < maxValue - minValue}
 * @param description new description (may be empty, never {@code null})
 */
@CubismEditor
public record EditorParameterDetailedSettingRequest(
        String parameterId,
        String name,
        float minValue,
        float defaultValue,
        float maxValue,
        boolean repeat,
        int decimalPlaces,
        String description)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated detailed parameter setting request.
     *
     * @param parameterId identifier of the parameter to update
     * @param name new non-blank parameter display name
     * @param minValue finite minimum parameter value
     * @param defaultValue finite default value in {@code [minValue, maxValue]}
     * @param maxValue finite maximum parameter value ({@code maxValue > minValue})
     * @param repeat whether the parameter wraps around (repeat mode)
     * @param decimalPlaces decimal precision in {@code [0, 6]} with derived {@code snapEpsilon < maxValue - minValue}
     * @param description new description (may be empty, never {@code null})
     */
    public EditorParameterDetailedSettingRequest {
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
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
        ParameterMetadata.validateDecimalPlacesForRange(decimalPlaces, minValue, maxValue);
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.OPEN_PARAMETER_SETTING;
    }
}
