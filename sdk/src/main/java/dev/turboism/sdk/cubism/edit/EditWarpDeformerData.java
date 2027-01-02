package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/**
 * Read payload of a {@link EditObjectKind#WARP_DEFORMER} object, matching the official
 * {@code WarpDeformer} data block of {@code GetObject} (external API 1.1.0). The official
 * block reports a single bounding {@code Rectangle} (four named corner positions), not a
 * list of lattice cells; {@code BezierDivH}/{@code BezierDivV} are nullable and are absent
 * when the deformer has no bezier subdivision extension.
 *
 * <p>Direct construction enforces {@code opacity} in {@code [0.0, 100.0]} percent; runtime
 * {@code GetObject} reads clamp any out-of-range Cubism host form values into this bound with a
 * warning diagnostic.</p>
 *
 * @param name the name
 * @param parentId the parent ID
 * @param parentDeformerId the parent deformer ID
 * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
 * @param multiplyColor the multiply color
 * @param screenColor the screen color
 * @param warpDivH the warp div h
 * @param warpDivV the warp div v
 * @param bezierDivH the bezier div h
 * @param bezierDivV the bezier div v
 * @param labelColor the label color
 * @param rectangle the rectangle
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public record EditWarpDeformerData(
        String name,
        Optional<PartId> parentId,
        Optional<DeformerId> parentDeformerId,
        double opacity,
        Optional<String> multiplyColor,
        Optional<String> screenColor,
        int warpDivH,
        int warpDivV,
        Optional<Integer> bezierDivH,
        Optional<Integer> bezierDivV,
        EditLabelColor labelColor,
        EditRectangle rectangle)
        implements EditObjectData {

    /**
     * Creates a new {@code EditWarpDeformerData} instance.
     *
     * @param name the name
     * @param parentId the parent ID
     * @param parentDeformerId the parent deformer ID
     * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param warpDivH the warp div h
     * @param warpDivV the warp div v
     * @param bezierDivH the bezier div h
     * @param bezierDivV the bezier div v
     * @param labelColor the label color
     * @param rectangle the rectangle
     */
    public EditWarpDeformerData {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parentId, "parentId");
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        if (!Double.isFinite(opacity) || opacity < 0.0 || opacity > 100.0) {
            throw new IllegalArgumentException("opacity must be in [0.0, 100.0] percent, got: " + opacity);
        }
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        Objects.requireNonNull(bezierDivH, "bezierDivH");
        Objects.requireNonNull(bezierDivV, "bezierDivV");
        Objects.requireNonNull(labelColor, "labelColor");
        Objects.requireNonNull(rectangle, "rectangle");
    }

    @Override
    public EditObjectKind kind() {
        return EditObjectKind.WARP_DEFORMER;
    }
}
