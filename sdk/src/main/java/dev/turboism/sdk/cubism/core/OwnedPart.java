package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable adapter-owned projection of one evaluated Core part.
 *
 * @param id the ID
 * @param opacity the opacity
 * @param parentIndex the parent index
 */
@CubismEditor
public record OwnedPart(String id, float opacity, int parentIndex) {

    /**
     * Creates a new {@code OwnedPart} instance.
     *
     * @param id the ID
     * @param opacity the opacity
     * @param parentIndex the parent index
     */
    public OwnedPart {
        Objects.requireNonNull(id, "id");
        if (id.isBlank() || !Float.isFinite(opacity) || parentIndex < -1) {
            throw new IllegalArgumentException("invalid OwnedPart definition");
        }
    }
}
