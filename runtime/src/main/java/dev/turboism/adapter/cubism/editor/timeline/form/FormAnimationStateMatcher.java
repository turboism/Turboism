package dev.turboism.adapter.cubism.editor.timeline.form;

import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;

/**
 * Pure validation and state-matching helpers for projected Form Animation keyframes.
 */
public final class FormAnimationStateMatcher {

    private static final float FLOAT_CHANNEL_TOLERANCE = 1e-4f;
    private static final double POINT_COORDINATE_TOLERANCE = 1e-4;

    private FormAnimationStateMatcher() {}

    /**
     * Validates that all channels present in {@code patch} are supported by the target object type.
     *
     * @param patch sparse Form Animation patch to validate
     * @param isDrawable whether the target form represents a drawable (ArtMesh or ArtPath)
     * @param isDeformer whether the target form represents a deformer
     * @param isRotation whether the target form represents a rotation deformer
     * @param isArtPath whether the target form represents an ArtPath
     */
    public static void validatePatchCompatibility(
            final AnimationFormPatch patch,
            final boolean isDrawable,
            final boolean isDeformer,
            final boolean isRotation,
            final boolean isArtPath) {
        if (patch.drawOrder().isPresent() && !isDrawable) {
            throw new IllegalArgumentException(
                    "drawOrder is only supported on drawable Form Animation targets (ArtMesh/ArtPath).");
        }
        if (patch.opacity().isPresent() && !isDrawable && !isDeformer) {
            throw new IllegalArgumentException(
                    "opacity is only supported on drawable or deformer Form Animation targets.");
        }
        if (patch.multiplyColor().isPresent() && !isDrawable && !isDeformer) {
            throw new IllegalArgumentException(
                    "multiplyColor is only supported on drawable or deformer Form Animation targets.");
        }
        if (patch.screenColor().isPresent() && !isDrawable && !isDeformer) {
            throw new IllegalArgumentException(
                    "screenColor is only supported on drawable or deformer Form Animation targets.");
        }
        if (patch.rotation().isPresent() && !isRotation) {
            throw new IllegalArgumentException(
                    "rotation is only supported on RotationDeformer Form Animation targets.");
        }
        if (patch.artPathPoints().isPresent() && !isArtPath) {
            throw new IllegalArgumentException("artPathPoints is only supported on ArtPath Form Animation targets.");
        }
    }

    /**
     * Validates that explicitly supplied control points and ArtPath points agree in count and position.
     *
     * @param points control-point list supplied in the patch
     * @param artPathPoints ArtPath control-point list supplied in the patch
     */
    public static void validatePointsAndArtPathConsistency(
            final List<AnimationFormPoint> points, final List<ArtPathPoint> artPathPoints) {
        if (points.size() != artPathPoints.size()) {
            throw new IllegalArgumentException("points count (" + points.size()
                    + ") must match artPathPoints count (" + artPathPoints.size()
                    + ") when both are supplied.");
        }
        for (int i = 0; i < points.size(); i++) {
            final AnimationFormPoint point = points.get(i);
            final Point2 artPos = artPathPoints.get(i).position();
            if (Math.abs(point.x() - artPos.x()) > POINT_COORDINATE_TOLERANCE
                    || Math.abs(point.y() - artPos.y()) > POINT_COORDINATE_TOLERANCE) {
                throw new IllegalArgumentException(
                        "points and artPathPoints positions must match when both are supplied (mismatch at index " + i
                                + ").");
            }
        }
    }

    /**
     * Checks whether {@code actualOpt} reflects every channel requested by {@code patch} within tolerance.
     *
     * @param actualOpt observed form state after mutation
     * @param patch expected sparse patch
     * @return {@code true} if {@code actualOpt} is present and matches all channels in {@code patch}
     */
    public static boolean matchesFormPatch(
            final Optional<AnimationFormState> actualOpt, final AnimationFormPatch patch) {
        if (actualOpt.isEmpty()) {
            return false;
        }
        final AnimationFormState actual = actualOpt.orElseThrow();
        if (patch.points().isPresent()
                && !pointsClose(actual.points(), patch.points().orElseThrow())) {
            return false;
        }
        if (patch.drawOrder().isPresent() && !actual.drawOrder().equals(patch.drawOrder())) {
            return false;
        }
        if (patch.opacity().isPresent()
                && (actual.opacity().isEmpty()
                        || Math.abs(actual.opacity().orElseThrow()
                                        - patch.opacity().orElseThrow())
                                > FLOAT_CHANNEL_TOLERANCE)) {
            return false;
        }
        if (patch.multiplyColor().isPresent()
                && (actual.multiplyColor().isEmpty()
                        || !colorClose(
                                actual.multiplyColor().orElseThrow(),
                                patch.multiplyColor().orElseThrow()))) {
            return false;
        }
        if (patch.screenColor().isPresent()
                && (actual.screenColor().isEmpty()
                        || !colorClose(
                                actual.screenColor().orElseThrow(),
                                patch.screenColor().orElseThrow()))) {
            return false;
        }
        if (patch.rotation().isPresent()
                && (actual.rotation().isEmpty()
                        || !rotationClose(
                                actual.rotation().orElseThrow(),
                                patch.rotation().orElseThrow()))) {
            return false;
        }
        if (patch.artPathPoints().isPresent()
                && (actual.artPathPoints().isEmpty()
                        || !artPathPointsClose(
                                actual.artPathPoints().orElseThrow(),
                                patch.artPathPoints().orElseThrow()))) {
            return false;
        }
        return true;
    }

    /**
     * Checks whether {@code actualOpt} matches {@code expected} across all form channels within tolerance.
     *
     * @param actualOpt observed form state after mutation
     * @param expected expected full form state
     * @return {@code true} if {@code actualOpt} is present and matches {@code expected}
     */
    public static boolean matchesFormState(
            final Optional<AnimationFormState> actualOpt, final AnimationFormState expected) {
        if (actualOpt.isEmpty()) {
            return false;
        }
        final AnimationFormState actual = actualOpt.orElseThrow();
        if (!pointsClose(actual.points(), expected.points())) {
            return false;
        }
        if (!actual.drawOrder().equals(expected.drawOrder())) {
            return false;
        }
        if (!optionalClose(
                actual.opacity(), expected.opacity(), (a, b) -> Math.abs(a - b) <= FLOAT_CHANNEL_TOLERANCE)) {
            return false;
        }
        if (!optionalClose(actual.multiplyColor(), expected.multiplyColor(), FormAnimationStateMatcher::colorClose)) {
            return false;
        }
        if (!optionalClose(actual.screenColor(), expected.screenColor(), FormAnimationStateMatcher::colorClose)) {
            return false;
        }
        if (!optionalClose(actual.rotation(), expected.rotation(), FormAnimationStateMatcher::rotationClose)) {
            return false;
        }
        if (!optionalClose(
                actual.artPathPoints(), expected.artPathPoints(), FormAnimationStateMatcher::artPathPointsClose)) {
            return false;
        }
        return true;
    }

    private static <T> boolean optionalClose(
            final Optional<T> actual, final Optional<T> expected, final BiPredicate<T, T> eq) {
        if (actual.isPresent() != expected.isPresent()) {
            return false;
        }
        return actual.isEmpty() || eq.test(actual.orElseThrow(), expected.orElseThrow());
    }

    private static boolean pointsClose(
            final List<AnimationFormPoint> actualPoints, final List<AnimationFormPoint> expectedPoints) {
        if (actualPoints.size() != expectedPoints.size()) {
            return false;
        }
        for (int i = 0; i < expectedPoints.size(); i++) {
            final AnimationFormPoint expected = expectedPoints.get(i);
            final AnimationFormPoint actual = actualPoints.get(i);
            if (Math.abs(actual.x() - expected.x()) > POINT_COORDINATE_TOLERANCE
                    || Math.abs(actual.y() - expected.y()) > POINT_COORDINATE_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    private static boolean colorClose(final Color actual, final Color expected) {
        return Math.abs(actual.red() - expected.red()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.green() - expected.green()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.blue() - expected.blue()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.alpha() - expected.alpha()) <= FLOAT_CHANNEL_TOLERANCE;
    }

    private static boolean rotationClose(final RotationDeformerForm actual, final RotationDeformerForm expected) {
        return Math.abs(actual.angle() - expected.angle()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.originX() - expected.originX()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.originY() - expected.originY()) <= FLOAT_CHANNEL_TOLERANCE
                && Math.abs(actual.scale() - expected.scale()) <= FLOAT_CHANNEL_TOLERANCE
                && actual.reflectedX() == expected.reflectedX()
                && actual.reflectedY() == expected.reflectedY();
    }

    private static boolean artPathPointsClose(
            final List<ArtPathPoint> actualPoints, final List<ArtPathPoint> expectedPoints) {
        if (actualPoints.size() != expectedPoints.size()) {
            return false;
        }
        for (int i = 0; i < expectedPoints.size(); i++) {
            final ArtPathPoint actual = actualPoints.get(i);
            final ArtPathPoint expected = expectedPoints.get(i);
            if (Math.abs(actual.position().x() - expected.position().x()) > FLOAT_CHANNEL_TOLERANCE
                    || Math.abs(actual.position().y() - expected.position().y()) > FLOAT_CHANNEL_TOLERANCE
                    || Math.abs(actual.width() - expected.width()) > FLOAT_CHANNEL_TOLERANCE
                    || Math.abs(actual.opacity() - expected.opacity()) > FLOAT_CHANNEL_TOLERANCE
                    || !colorClose(actual.color(), expected.color())
                    || actual.corner() != expected.corner()) {
                return false;
            }
        }
        return true;
    }
}
