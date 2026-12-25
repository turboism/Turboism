package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.Objects;
import java.util.Optional;

/**
 * Read payload of a {@link EditObjectKind#ROTATION_DEFORMER} object, matching the official
 * {@code RotationDeformer} data block of {@code GetObject} (external API 1.1.0). The official
 * block reports a single {@code Position{X,Y}} pivot — it does not return a vertex list.
 *
 * @param name the name
 * @param parentId the parent ID
 * @param parentDeformerId the parent deformer ID
 * @param angle the angle
 * @param baseAngle the base angle
 * @param scale the scale
 * @param opacity the opacity
 * @param multiplyColor the multiply color
 * @param screenColor the screen color
 * @param labelColor the label color
 * @param position the position
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public record EditRotationDeformerData(
        String name,
        Optional<PartId> parentId,
        Optional<DeformerId> parentDeformerId,
        double angle,
        double baseAngle,
        double scale,
        double opacity,
        Optional<String> multiplyColor,
        Optional<String> screenColor,
        EditLabelColor labelColor,
        Point2 position)
        implements EditObjectData {

    /**
     * Creates a new {@code EditRotationDeformerData} instance.
     *
     * @param name the name
     * @param parentId the parent ID
     * @param parentDeformerId the parent deformer ID
     * @param angle the angle
     * @param baseAngle the base angle
     * @param scale the scale
     * @param opacity the opacity
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param labelColor the label color
     * @param position the position
     */
    public EditRotationDeformerData {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parentId, "parentId");
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        if (!Double.isFinite(angle)
                || !Double.isFinite(baseAngle)
                || !Double.isFinite(scale)
                || !Double.isFinite(opacity)) {
            throw new IllegalArgumentException("angle, baseAngle, scale, opacity must be finite");
        }
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        Objects.requireNonNull(labelColor, "labelColor");
        Objects.requireNonNull(position, "position");
    }

    @Override
    public EditObjectKind kind() {
        return EditObjectKind.ROTATION_DEFORMER;
    }
}
