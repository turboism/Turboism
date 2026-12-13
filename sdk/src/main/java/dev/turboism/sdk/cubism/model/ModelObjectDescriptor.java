package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/** Immutable public description returned after a model-object operation. */
@CubismEditor
public record ModelObjectDescriptor(
        ModelObjectReference reference, String name, Optional<ModelObjectReference> parent) {

    public ModelObjectDescriptor {
        reference = Objects.requireNonNull(reference, "reference");
        name = normalizeName(name);
        parent = Objects.requireNonNull(parent, "parent");
    }

    static String normalizeName(final String value) {
        return ModelContracts.requireStrippedText(value, "name", ModelContracts.MAX_IDENTIFIER_LENGTH);
    }
}
