package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read payload of an {@link EditObjectKind#ART_MESH} object, matching the official
 * {@code ArtMesh} data block of {@code GetObject} (external API 1.1.0). The official
 * block reports the mesh's {@code Vertices} as a vertex <em>count</em> — it does not
 * return UVs, triangles, or per-vertex coordinates.
 *
 * <p>Direct construction enforces {@code drawOrder} in {@code [0, 1000]} and {@code opacity} in
 * {@code [0.0, 100.0]} percent; runtime {@code GetObject} reads clamp any out-of-range Cubism
 * host form values into these bounds with a warning diagnostic.</p>
 *
 * @param name the name
 * @param parentId the parent ID
 * @param parentDeformerId the parent deformer ID
 * @param clippingIds the clipping IDs
 * @param reverseMask the reverse mask
 * @param drawOrder the draw order in {@code [0, 1000]}
 * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
 * @param multiplyColor the multiply color
 * @param screenColor the screen color
 * @param colorBlend the color blend
 * @param alphaBlend the alpha blend
 * @param culling the culling
 * @param labelColor the label color
 * @param vertexCount the vertex count
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public record EditArtMeshData(
        String name,
        Optional<PartId> parentId,
        Optional<DeformerId> parentDeformerId,
        List<ModelObjectId> clippingIds,
        boolean reverseMask,
        int drawOrder,
        double opacity,
        Optional<String> multiplyColor,
        Optional<String> screenColor,
        EditColorBlend colorBlend,
        EditAlphaBlend alphaBlend,
        boolean culling,
        EditLabelColor labelColor,
        int vertexCount)
        implements EditObjectData {

    /**
     * Creates a new {@code EditArtMeshData} instance.
     *
     * @param name the name
     * @param parentId the parent ID
     * @param parentDeformerId the parent deformer ID
     * @param clippingIds the clipping IDs
     * @param reverseMask the reverse mask
     * @param drawOrder the draw order in {@code [0, 1000]}
     * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param colorBlend the color blend
     * @param alphaBlend the alpha blend
     * @param culling the culling
     * @param labelColor the label color
     * @param vertexCount the vertex count
     */
    public EditArtMeshData {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parentId, "parentId");
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        clippingIds = List.copyOf(Objects.requireNonNull(clippingIds, "clippingIds"));
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("drawOrder must be in [0, 1000], got: " + drawOrder);
        }
        if (!Double.isFinite(opacity) || opacity < 0.0 || opacity > 100.0) {
            throw new IllegalArgumentException("opacity must be in [0.0, 100.0] percent, got: " + opacity);
        }
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        Objects.requireNonNull(colorBlend, "colorBlend");
        Objects.requireNonNull(alphaBlend, "alphaBlend");
        Objects.requireNonNull(labelColor, "labelColor");
        if (vertexCount < 0) {
            throw new IllegalArgumentException("vertexCount must be non-negative");
        }
    }

    @Override
    public EditObjectKind kind() {
        return EditObjectKind.ART_MESH;
    }
}
