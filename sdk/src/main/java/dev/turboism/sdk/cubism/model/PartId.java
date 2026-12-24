package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Stable ID of one Cubism Part.
 *
 * @param value the value
 */
@CubismEditor
public record PartId(String value) {

    /**
     * Creates a new {@code PartId} instance.
     *
     * @param value the value
     */
    public PartId {
        value = ModelContracts.requireText(value, "value");
    }
}
