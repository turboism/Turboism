package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import java.util.Objects;

/**
 * One immutable coordinate in an Editor parameter binding.
 *
 * @param id the ID
 * @param value the value
 */
@CubismEditor
public record ParameterBindingPoint(ParameterBindingPointId id, float value) {
    /**
     * Creates a new {@code ParameterBindingPoint} instance.
     *
     * @param id the ID
     * @param value the value
     */
    public ParameterBindingPoint {
        id = Objects.requireNonNull(id, "id");
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
    }
}
