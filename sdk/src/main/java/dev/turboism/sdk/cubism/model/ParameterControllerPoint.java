package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable read-only projection of one Cubism 5.2+ Animation Parameter Controller control point
 * ({@code AObjectParamCtrlPoint}).
 *
 * @param pointGuid non-blank control point GUID
 * @param kind point implementation kind ({@link ParameterControllerPointKind#ART_MESH},
 *     {@link ParameterControllerPointKind#INSTANT_DRAG}, or {@link ParameterControllerPointKind#OTHER})
 * @param canUseEffector whether the host point allows effector creation ({@code true} for
 *     {@code ArtMeshParamCtrlPoint}, {@code false} for {@code InstantDragEditPoint})
 * @param drawableId owning ArtMesh drawable ID when {@code kind == ART_MESH}, otherwise {@code null}
 * @param triangle barycentric triangle binding when {@code kind == ART_MESH}, otherwise {@code null}
 * @param canvasPosition canvas position ({@code getCanvasPos} for {@code INSTANT_DRAG}, or
 *     {@code getRecoveryPoint} for {@code ART_MESH}); may be {@code null} for {@code OTHER}
 */
@CubismEditor(from = "5.2.00")
public record ParameterControllerPoint(
        String pointGuid,
        ParameterControllerPointKind kind,
        boolean canUseEffector,
        String drawableId,
        ParameterControllerTrianglePoint triangle,
        Point2 canvasPosition) {

    /**
     * Validates required fields.
     *
     * @param pointGuid control point GUID
     * @param kind point implementation kind
     * @param canUseEffector whether the host point allows effector creation
     * @param drawableId owning ArtMesh drawable ID, if applicable
     * @param triangle barycentric triangle binding, if applicable
     * @param canvasPosition canvas or recovery position, if available
     */
    public ParameterControllerPoint {
        if (pointGuid == null || pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must be non-blank");
        }
        Objects.requireNonNull(kind, "kind");
        if (drawableId != null && drawableId.isBlank()) {
            throw new IllegalArgumentException("drawableId must not be blank when provided");
        }
    }
}
