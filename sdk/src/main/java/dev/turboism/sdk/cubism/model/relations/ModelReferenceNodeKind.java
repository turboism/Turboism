package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import java.util.Objects;
import java.util.Optional;

/**
 * Node families participating in the read-only bidirectional model reference graph.
 *
 * <p>Extends {@link ModelObjectKind} with {@link #PARAMETER} and {@link #PHYSICS_GROUP} so callers
 * can traverse parameter bindings and physics input/output relationships alongside structural model
 * objects.
 */
@CubismEditor(from = "5.0.00")
public enum ModelReferenceNodeKind {
    /** Cubism Part container node. */
    PART,
    /** Cubism ArtMesh drawable node. */
    ART_MESH,
    /** Cubism Warp Deformer node. */
    WARP_DEFORMER,
    /** Cubism Rotation Deformer node. */
    ROTATION_DEFORMER,
    /** Cubism Glue seam node. */
    GLUE,
    /** Cubism ArtPath drawable node. */
    ART_PATH,
    /** Cubism 5.3+ Model Alias reference node. */
    ALIAS,
    /** Cubism Parameter node. */
    PARAMETER,
    /** Cubism Physics settings group node. */
    PHYSICS_GROUP;

    /**
     * Converts a {@link ModelObjectKind} to its matching {@link ModelReferenceNodeKind}.
     *
     * @param kind the model object kind
     * @return the corresponding reference node kind
     */
    public static ModelReferenceNodeKind fromModelObjectKind(final ModelObjectKind kind) {
        return switch (Objects.requireNonNull(kind, "kind")) {
            case PART -> PART;
            case ART_MESH -> ART_MESH;
            case WARP_DEFORMER -> WARP_DEFORMER;
            case ROTATION_DEFORMER -> ROTATION_DEFORMER;
            case GLUE -> GLUE;
            case ART_PATH -> ART_PATH;
            case ALIAS -> ALIAS;
        };
    }

    /**
     * Converts this reference node kind to a {@link ModelObjectKind}, or empty for non-object nodes
     * such as {@link #PARAMETER} and {@link #PHYSICS_GROUP}.
     *
     * @return the corresponding model object kind, or empty when this kind is not a model object
     */
    public Optional<ModelObjectKind> toModelObjectKind() {
        return switch (this) {
            case PART -> Optional.of(ModelObjectKind.PART);
            case ART_MESH -> Optional.of(ModelObjectKind.ART_MESH);
            case WARP_DEFORMER -> Optional.of(ModelObjectKind.WARP_DEFORMER);
            case ROTATION_DEFORMER -> Optional.of(ModelObjectKind.ROTATION_DEFORMER);
            case GLUE -> Optional.of(ModelObjectKind.GLUE);
            case ART_PATH -> Optional.of(ModelObjectKind.ART_PATH);
            case ALIAS -> Optional.of(ModelObjectKind.ALIAS);
            case PARAMETER, PHYSICS_GROUP -> Optional.empty();
        };
    }
}
