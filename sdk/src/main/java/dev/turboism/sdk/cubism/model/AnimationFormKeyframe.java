package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One Form Animation keyframe at a timeline frame, holding the overridden target control-point
 * positions, optional original base control-point positions, and optional full channel snapshots
 * for both target and original forms.
 *
 * @param frame timeline frame index
 * @param points immutable ordered list of target control-point positions
 * @param originalPoints immutable ordered list of original base control-point positions (empty when unavailable)
 * @param targetState optional full target form channel snapshot
 * @param originalState optional full original base form channel snapshot
 */
@CubismEditor
public record AnimationFormKeyframe(
        int frame,
        List<AnimationFormPoint> points,
        List<AnimationFormPoint> originalPoints,
        Optional<AnimationFormState> targetState,
        Optional<AnimationFormState> originalState) {

    /**
     * Validates and defensively copies the keyframe target and original control-point lists and
     * optional channel snapshots.
     *
     * @param frame timeline frame index
     * @param points ordered list of target control-point positions
     * @param originalPoints ordered list of original base control-point positions
     * @param targetState optional full target form channel snapshot
     * @param originalState optional full original base form channel snapshot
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
        targetState = Objects.requireNonNull(targetState, "targetState");
        originalState = Objects.requireNonNull(originalState, "originalState");
    }

    /**
     * Creates a keyframe with target and original control-point positions and no extended channel
     * snapshots.
     *
     * @param frame timeline frame index
     * @param points ordered list of target control-point positions
     * @param originalPoints ordered list of original base control-point positions
     */
    public AnimationFormKeyframe(
            final int frame, final List<AnimationFormPoint> points, final List<AnimationFormPoint> originalPoints) {
        this(frame, points, originalPoints, Optional.empty(), Optional.empty());
    }

    /**
     * Creates a keyframe with target control-point positions and no original base form points or
     * extended channel snapshots.
     *
     * @param frame timeline frame index
     * @param points ordered list of target control-point positions
     */
    public AnimationFormKeyframe(final int frame, final List<AnimationFormPoint> points) {
        this(frame, points, List.of(), Optional.empty(), Optional.empty());
    }
}
