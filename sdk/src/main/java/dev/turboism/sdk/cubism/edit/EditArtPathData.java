package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/**
 * Read payload of an {@link EditObjectKind#ART_PATH} object returned by {@code GetObject} in
 * {@link EditSession}.
 *
 * <p>Official Live2D External API 1.1.0 defines no wire payload for ArtPath objects, so external
 * API routes still reject ArtPath targets while typed {@link EditSession} callers can inspect
 * verified ArtPath metadata.</p>
 */
@CubismEditor(from = "5.1.02", to = "5.3.99")
public record EditArtPathData(
        String name,
        Optional<PartId> parentId,
        Optional<DeformerId> parentDeformerId,
        int drawOrder,
        double opacity,
        Optional<String> brushGuid,
        Optional<String> curveType,
        int controlPointCount,
        EditLabelColor labelColor)
        implements EditObjectData {

    public EditArtPathData {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parentId, "parentId");
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        if (!Double.isFinite(opacity)) {
            throw new IllegalArgumentException("opacity must be finite");
        }
        Objects.requireNonNull(brushGuid, "brushGuid");
        Objects.requireNonNull(curveType, "curveType");
        if (controlPointCount < 0) {
            throw new IllegalArgumentException("controlPointCount must be non-negative");
        }
        Objects.requireNonNull(labelColor, "labelColor");
    }

    @Override
    public EditObjectKind kind() {
        return EditObjectKind.ART_PATH;
    }
}
