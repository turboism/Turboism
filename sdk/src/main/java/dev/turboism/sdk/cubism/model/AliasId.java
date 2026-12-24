package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Stable ID of one Cubism 5.3+ Model Alias ({@code CAliasId}).
 *
 * @param value the alias ID text
 */
@CubismEditor(from = "5.3.00")
public record AliasId(String value) {

    /**
     * Creates a new {@code AliasId} instance.
     *
     * @param value the alias ID text
     */
    public AliasId {
        value = ModelContracts.requireText(value, "value");
    }
}
