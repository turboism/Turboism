package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.Objects;

/**
 * One child vertex or control point that crosses outside its parent Warp Deformer's evaluated frame.
 *
 * @param parentDeformerId the parent Warp Deformer ID
 * @param childKind the child object kind ({@code "art_mesh"}, {@code "warp_deformer"}, or {@code "rotation_deformer"})
 * @param childId the child object ID text
 * @param vertexIndex the 0-based vertex or control-point index on the child object
 * @param evaluatedPosition the evaluated canvas-space position of the out-of-bounds vertex
 * @param distanceOutside the Euclidean distance outside the parent Warp Deformer boundary in canvas units
 */
@CubismEditor(from = "5.0.00")
public record DeformerContainmentViolation(
        DeformerId parentDeformerId,
        String childKind,
        String childId,
        int vertexIndex,
        Point2 evaluatedPosition,
        double distanceOutside) {

    /**
     * Creates a new {@code DeformerContainmentViolation} instance.
     *
     * @param parentDeformerId the parent Warp Deformer ID
     * @param childKind the child object kind
     * @param childId the child object ID text
     * @param vertexIndex the 0-based vertex or control-point index
     * @param evaluatedPosition the evaluated canvas-space position
     * @param distanceOutside the Euclidean distance outside the parent boundary
     */
    public DeformerContainmentViolation {
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        childKind = ModelContracts.requireText(childKind, "childKind");
        childId = ModelContracts.requireText(childId, "childId");
        ModelContracts.requireNonNegative(vertexIndex, "vertexIndex");
        Objects.requireNonNull(evaluatedPosition, "evaluatedPosition");
        if (!Double.isFinite(distanceOutside) || distanceOutside < 0.0) {
            throw new IllegalArgumentException("distanceOutside must be finite and non-negative");
        }
    }
}
