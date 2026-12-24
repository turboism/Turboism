package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import java.util.Set;

/**
 * Scoped source lookup: selected ArtMeshes and/or stable model-image anchors, never a full graph.
 *
 * @param artMeshes the art meshes
 * @param modelImages the model images
 */
@CubismEditor
public record TextureSourceQuery(Set<ArtMeshId> artMeshes, Set<ModelImageId> modelImages) {
    /**
     * Creates a new {@code TextureSourceQuery} instance.
     *
     * @param artMeshes the art meshes
     * @param modelImages the model images
     */
    public TextureSourceQuery {
        artMeshes = Set.copyOf(artMeshes);
        modelImages = Set.copyOf(modelImages);
    }
}
