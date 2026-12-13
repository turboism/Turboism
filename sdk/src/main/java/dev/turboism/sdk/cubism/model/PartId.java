package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Stable ID of one Cubism Part. */
@CubismEditor
public record PartId(String value) {

    public PartId {
        value = ModelContracts.requireText(value, "value");
    }
}
