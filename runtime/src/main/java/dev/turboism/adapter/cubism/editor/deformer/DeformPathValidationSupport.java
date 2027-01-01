package dev.turboism.adapter.cubism.editor.deformer;

import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Objects;

/** Package-private validation and point comparison helpers for {@link NativeDeformPathBridge}. */
final class DeformPathValidationSupport {

    private static final int MIN_CURVE_POINTS = 2;
    private static final int MAX_CURVE_POINTS = 64;
    private static final float POINT_EPSILON = 1e-3f;

    private DeformPathValidationSupport() {}

    static void validateTarget(final DeformPathService.Target target) {
        Objects.requireNonNull(target, "target");
        if (target.id().isBlank()) {
            throw new IllegalArgumentException("target id is required");
        }
    }

    static void validatePoints(final List<Point2> points) {
        if (points.size() < MIN_CURVE_POINTS || points.size() > MAX_CURVE_POINTS) {
            throw new IllegalArgumentException(
                    "points must contain between " + MIN_CURVE_POINTS + " and " + MAX_CURVE_POINTS + " entries");
        }
        for (final Point2 pt : points) {
            if (pt == null || !Float.isFinite(pt.x()) || !Float.isFinite(pt.y())) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
        }
    }

    static void validateCoordinates(final List<DeformPathService.KeyformCoordinate> coordinates) {
        for (final DeformPathService.KeyformCoordinate coord : coordinates) {
            if (coord == null || coord.parameterIdOrGuid().isBlank() || !Float.isFinite(coord.value())) {
                throw new IllegalArgumentException(
                        "Keyform coordinates must have non-blank parameter and finite value");
            }
        }
    }

    static List<Point2> toPoint2List(final List<DeformPathService.ControlPoint> points) {
        return points.stream().map(pt -> new Point2(pt.x(), pt.y())).toList();
    }

    static boolean pointsMatch(final List<Point2> actual, final List<Point2> expected) {
        if (actual.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < actual.size(); i++) {
            final Point2 a = actual.get(i);
            final Point2 b = expected.get(i);
            if (Math.abs(a.x() - b.x()) > POINT_EPSILON || Math.abs(a.y() - b.y()) > POINT_EPSILON) {
                return false;
            }
        }
        return true;
    }

    static String subjectId(final DeformPathService.Target target) {
        return (target.type() == DeformPathService.TargetType.ART_MESH ? "art-mesh:" : "warp-deformer:") + target.id();
    }
}
