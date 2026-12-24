package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable adapter-owned projection of one evaluated Core glue.
 *
 * @param id the ID
 * @param drawableA the drawable a
 * @param drawableB the drawable b
 * @param parameters the parameters
 */
@CubismEditor
public record OwnedGlue(String id, int drawableA, int drawableB, List<Integer> parameters) {

    /**
     * Creates a new {@code OwnedGlue} instance.
     *
     * @param id the ID
     * @param drawableA the drawable a
     * @param drawableB the drawable b
     * @param parameters the parameters
     */
    public OwnedGlue {
        Objects.requireNonNull(id, "id");
        parameters = List.copyOf(parameters);
        if (id.isBlank() || drawableA < 0 || drawableB < 0) {
            throw new IllegalArgumentException("invalid OwnedGlue definition");
        }
    }
}
