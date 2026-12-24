package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * One Form Animation keyframe at a timeline frame, holding the overridden control-point positions.
 *
 * @param frame timeline frame index
 * @param points immutable ordered list of control-point positions
 */
@CubismEditor
public record AnimationFormKeyframe(int frame, List<AnimationFormPoint> points) {

    /**
     * Validates and defensively copies the keyframe control-point list.
     *
     * @param frame timeline frame index
     * @param points ordered list of control-point positions
     */
    public AnimationFormKeyframe {
        Objects.requireNonNull(points, "points");
        points = List.copyOf(points);
        for (AnimationFormPoint point : points) {
            Objects.requireNonNull(point, "points entry");
        }
    }
}
