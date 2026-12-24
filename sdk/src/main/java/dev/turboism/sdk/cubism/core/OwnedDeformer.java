package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable adapter-owned projection of one evaluated Core deformer.
 *
 * @param id the ID
 * @param parentDeformerIndex the parent deformer index
 * @param parameters the parameters
 */
@CubismEditor
public record OwnedDeformer(String id, int parentDeformerIndex, List<Integer> parameters) {

    /**
     * Creates a new {@code OwnedDeformer} instance.
     *
     * @param id the ID
     * @param parentDeformerIndex the parent deformer index
     * @param parameters the parameters
     */
    public OwnedDeformer {
        Objects.requireNonNull(id, "id");
        parameters = List.copyOf(parameters);
        if (id.isBlank() || parentDeformerIndex < -1) {
            throw new IllegalArgumentException("invalid OwnedDeformer definition");
        }
    }
}
