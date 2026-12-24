package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable public description returned after a model-object operation.
 *
 * @param reference the reference
 * @param name the name
 * @param parent the parent
 */
@CubismEditor
public record ModelObjectDescriptor(
        ModelObjectReference reference, String name, Optional<ModelObjectReference> parent) {

    /**
     * Creates a new {@code ModelObjectDescriptor} instance.
     *
     * @param reference the reference
     * @param name the name
     * @param parent the parent
     */
    public ModelObjectDescriptor {
        reference = Objects.requireNonNull(reference, "reference");
        name = normalizeName(name);
        parent = Objects.requireNonNull(parent, "parent");
    }

    static String normalizeName(final String value) {
        return ModelContracts.requireStrippedText(value, "name", ModelContracts.MAX_IDENTIFIER_LENGTH);
    }
}
