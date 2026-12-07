package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable evaluated Warp Deformer control points in canvas and direct-parent local space.
 * Captures live pose geometry independently of BlendShape bindings.
 */
@CubismEditor(from = "5.0.00")
public record WarpEvaluationSnapshot(
        DeformerId deformerId,
        String sourceGuid,
        int rows,
        int columns,
        boolean quadTransform,
        List<Point2> canvasControlPoints,
        List<Point2> localControlPoints,
        Optional<String> currentKeyformGuid,
        boolean currentKeyformStored,
        boolean currentKeyformIsDefault,
        boolean defaultKeyformLocked,
        boolean hasMorphTargets) {

    public WarpEvaluationSnapshot {
        Objects.requireNonNull(deformerId, "deformerId");
        sourceGuid = requireNonBlank(sourceGuid, "sourceGuid");
        if (rows < 1 || columns < 1) {
            throw new IllegalArgumentException("Warp grid dimensions must be positive");
        }
        final long expectedCount = ((long) rows + 1L) * ((long) columns + 1L);
        if (expectedCount > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES) {
            throw new IllegalArgumentException("Warp control count exceeds sample budget");
        }
        canvasControlPoints = copyFinitePoints(canvasControlPoints, expectedCount, "canvasControlPoints");
        localControlPoints = copyFinitePoints(localControlPoints, expectedCount, "localControlPoints");
        currentKeyformGuid = Objects.requireNonNull(currentKeyformGuid, "currentKeyformGuid")
                .map(value -> requireNonBlank(value, "currentKeyformGuid"));
    }

    private static String requireNonBlank(final String value, final String field) {
        if (Objects.requireNonNull(value, field).isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    private static List<Point2> copyFinitePoints(
            final List<Point2> points, final long expectedCount, final String field) {
        final List<Point2> copied = List.copyOf(Objects.requireNonNull(points, field));
        if (copied.size() != expectedCount) {
            throw new IllegalArgumentException(field + " count does not match grid dimensions");
        }
        for (Point2 point : copied) {
            if (!Float.isFinite(point.x()) || !Float.isFinite(point.y())) {
                throw new IllegalArgumentException(field + " contains non-finite coordinates");
            }
        }
        return copied;
    }
}
