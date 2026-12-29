package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable node descriptor in the read-only model reference graph.
 *
 * @param kind the node family
 * @param id the stable identifier within the model
 * @param name the display name (falls back to {@code id} when absent)
 */
@CubismEditor(from = "5.0.00")
public record ModelReferenceNode(ModelReferenceNodeKind kind, String id, String name) {

    /**
     * Validates non-null fields and normalizes identifier and display name bounds.
     *
     * @param kind the node family
     * @param id the stable identifier within the model
     * @param name the display name
     */
    public ModelReferenceNode {
        kind = Objects.requireNonNull(kind, "kind");
        id = RelationContracts.requireStrippedText(id, "id", RelationContracts.MAX_IDENTIFIER_LENGTH);
        final String strippedName = name == null ? "" : name.strip();
        name = strippedName.isEmpty()
                ? id
                : RelationContracts.requireStrippedText(strippedName, "name", RelationContracts.MAX_IDENTIFIER_LENGTH);
    }

    /**
     * Creates a reference node from a {@link ModelObjectReference} and display name.
     *
     * @param reference the model object reference
     * @param name the display name
     * @return the corresponding reference node
     */
    public static ModelReferenceNode of(final ModelObjectReference reference, final String name) {
        Objects.requireNonNull(reference, "reference");
        return new ModelReferenceNode(
                ModelReferenceNodeKind.fromModelObjectKind(reference.kind()), reference.id(), name);
    }

    /**
     * Converts this node to a {@link ModelObjectReference} when its kind is a structural model
     * object.
     *
     * @return the model object reference, or empty for {@link ModelReferenceNodeKind#PARAMETER} and
     *     {@link ModelReferenceNodeKind#PHYSICS_GROUP}
     */
    public Optional<ModelObjectReference> toModelObjectReference() {
        return kind.toModelObjectKind().map(objectKind -> new ModelObjectReference(objectKind, id));
    }
}
