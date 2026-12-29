package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Directed relationship edge between two nodes in the model reference graph.
 *
 * @param source the referencing node
 * @param target the referenced node
 * @param role the semantic role of the reference
 * @param detail concise machine-readable qualifier (for example {@code "parent_part"},
 *     {@code "parent_deformer"}, {@code "drawable_a"}, {@code "drawable_b"}, or empty string)
 */
@CubismEditor(from = "5.0.00")
public record ModelReferenceEdge(
        ModelReferenceNode source, ModelReferenceNode target, ModelReferenceRole role, String detail) {

    /**
     * Validates edge endpoints, role, and optional detail text.
     *
     * @param source the referencing node
     * @param target the referenced node
     * @param role the semantic role
     * @param detail concise qualifier text (may be empty, never null)
     */
    public ModelReferenceEdge {
        source = Objects.requireNonNull(source, "source");
        target = Objects.requireNonNull(target, "target");
        role = Objects.requireNonNull(role, "role");
        detail = detail == null ? "" : detail.strip();
        if (detail.length() > RelationContracts.MAX_IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException(
                    "detail must not exceed " + RelationContracts.MAX_IDENTIFIER_LENGTH + " characters");
        }
    }
}
