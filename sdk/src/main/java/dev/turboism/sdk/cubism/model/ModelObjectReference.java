package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/** Typed identity of one model object in the active document. */
@CubismEditor
public record ModelObjectReference(ModelObjectKind kind, String id) {

    public ModelObjectReference {
        kind = Objects.requireNonNull(kind, "kind");
        id = ModelContracts.requireStrippedText(id, "id", ModelContracts.MAX_IDENTIFIER_LENGTH);
    }
}
