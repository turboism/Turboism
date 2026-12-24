package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Stable Editor parameter-group identifier.
 *
 * @param value the value
 */
@CubismEditor
public record ParameterGroupId(String value) {
    /**
     * Creates a new {@code ParameterGroupId} instance.
     *
     * @param value the value
     */
    public ParameterGroupId {
        value = Objects.requireNonNull(value, "value");
    }
}
