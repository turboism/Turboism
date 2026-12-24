package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Stable identity for one parameter-binding point within a model generation.
 *
 * @param value the value
 */
@CubismEditor
public record ParameterBindingPointId(String value) {
    /**
     * Creates a new {@code ParameterBindingPointId} instance.
     *
     * @param value the value
     */
    public ParameterBindingPointId {
        value = Objects.requireNonNull(value, "value").trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("value must not be blank");
        }
    }
}
