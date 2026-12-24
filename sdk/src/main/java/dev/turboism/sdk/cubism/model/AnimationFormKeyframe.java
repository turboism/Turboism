package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * One Form Animation keyframe at a timeline frame, holding the overridden target control-point
 * positions and optional original base control-point positions.
 *
 * @param frame timeline frame index
 * @param points immutable ordered list of target control-point positions
 * @param originalPoints immutable ordered list of original base control-point positions (empty when unavailable)
 */
@CubismEditor
public record AnimationFormKeyframe(
        int frame, List<AnimationFormPoint> points, List<AnimationFormPoint> originalPoints) {

    /**
     * Validates and defensively copies the keyframe target and original control-point lists.
     *
     * @param frame timeline frame index
     * @param points ordered list of target control-point positions
     * @param originalPoints ordered list of original base control-point positions
     */
    public AnimationFormKeyframe {
        Objects.requireNonNull(points, "points");
        points = List.copyOf(points);
        for (AnimationFormPoint point : points) {
            Objects.requireNonNull(point, "points entry");
        }
        Objects.requireNonNull(originalPoints, "originalPoints");
        originalPoints = List.copyOf(originalPoints);
        for (AnimationFormPoint point : originalPoints) {
            Objects.requireNonNull(point, "originalPoints entry");
        }
    }

    /**
     * Creates a keyframe with target control-point positions and no original base form points.
     *
     * @param frame timeline frame index
     * @param points ordered list of target control-point positions
     */
    public AnimationFormKeyframe(final int frame, final List<AnimationFormPoint> points) {
        this(frame, points, List.of());
    }
}
