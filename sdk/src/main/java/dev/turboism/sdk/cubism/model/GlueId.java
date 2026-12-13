package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Stable ID of one Cubism Glue. */
@CubismEditor
public record GlueId(String value) {

    public GlueId {
        value = ModelContracts.requireText(value, "value");
    }
}
