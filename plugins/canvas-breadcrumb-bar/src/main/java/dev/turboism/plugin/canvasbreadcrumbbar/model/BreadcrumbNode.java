package dev.turboism.plugin.canvasbreadcrumbbar.model;

import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Objects;

/**
 * One resolved node in a deformer hierarchy breadcrumb chain or child menu.
 *
 * @param id stable model object identifier
 * @param displayName user-facing display name (falling back to {@code id} when blank)
 * @param kind node classification (RotationDeformer, WarpDeformer, or ArtMesh)
 */
public record BreadcrumbNode(String id, String displayName, BreadcrumbNodeKind kind) {

    /**
     * Validates a breadcrumb node.
     *
     * @param id stable model object identifier
     * @param displayName user-facing display name
     * @param kind node classification
     */
    public BreadcrumbNode {
        id = Objects.requireNonNull(id, "id").strip();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        final String resolvedName = displayName == null ? "" : displayName.strip();
        displayName = resolvedName.isEmpty() ? id : resolvedName;
        kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * Converts this node into a {@link ModelObjectReference} for selection dispatch.
     *
     * @return the model object reference
     */
    public ModelObjectReference toReference() {
        return new ModelObjectReference(kind.modelObjectKind(), id);
    }

    /**
     * Encodes this node as an action value token.
     *
     * @return the encoded action token
     */
    public String actionToken() {
        return kind.encodeToken(id);
    }
}
