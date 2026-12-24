package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed identity of one model object in the active document.
 *
 * @param kind the kind
 * @param id the ID
 */
@CubismEditor
public record ModelObjectReference(ModelObjectKind kind, String id) {

    /**
     * Creates a new {@code ModelObjectReference} instance.
     *
     * @param kind the kind
     * @param id the ID
     */
    public ModelObjectReference {
        kind = Objects.requireNonNull(kind, "kind");
        id = ModelContracts.requireStrippedText(id, "id", ModelContracts.MAX_IDENTIFIER_LENGTH);
    }
}
