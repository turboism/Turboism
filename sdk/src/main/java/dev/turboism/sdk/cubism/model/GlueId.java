package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Stable ID of one Cubism Glue.
 *
 * @param value the value
 */
@CubismEditor
public record GlueId(String value) {

    /**
     * Creates a new {@code GlueId} instance.
     *
     * @param value the value
     */
    public GlueId {
        value = ModelContracts.requireText(value, "value");
    }
}
