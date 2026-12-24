package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Objects;

/**
 * Read-only evaluated parent-child containment report for one parent Warp Deformer.
 *
 * @param parentDeformerId the parent Warp Deformer ID
 * @param checkedChildCount the number of direct child objects inspected
 * @param checkedVertexCount the total number of child vertices or control points tested
 * @param outOfBoundsVertexCount the total number of child vertices outside the evaluated warp frame
 * @param violations the retained out-of-bounds vertex details
 */
@CubismEditor(from = "5.0.00")
public record DeformerContainmentReport(
        DeformerId parentDeformerId,
        int checkedChildCount,
        int checkedVertexCount,
        int outOfBoundsVertexCount,
        List<DeformerContainmentViolation> violations) {

    /**
     * Creates a new {@code DeformerContainmentReport} instance.
     *
     * @param parentDeformerId the parent Warp Deformer ID
     * @param checkedChildCount the number of direct child objects inspected
     * @param checkedVertexCount the total number of child vertices or control points tested
     * @param outOfBoundsVertexCount the total number of child vertices outside the evaluated warp frame
     * @param violations the retained out-of-bounds vertex details
     */
    public DeformerContainmentReport {
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        ModelContracts.requireNonNegative(checkedChildCount, "checkedChildCount");
        ModelContracts.requireNonNegative(checkedVertexCount, "checkedVertexCount");
        ModelContracts.requireNonNegative(outOfBoundsVertexCount, "outOfBoundsVertexCount");
        violations = List.copyOf(Objects.requireNonNull(violations, "violations"));
    }

    /**
     * Returns whether every checked child vertex stayed inside the evaluated parent Warp Deformer frame.
     *
     * @return {@code true} when {@code outOfBoundsVertexCount == 0}, otherwise {@code false}
     */
    public boolean contained() {
        return outOfBoundsVertexCount == 0;
    }
}
