package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Paired outgoing and incoming Bezier control handles spanning one adjacent keyframe interval
 * {@code [startFrame, endFrame]}.
 *
 * @param outHandle outgoing Bezier handle attached to the interval's start keyframe
 * @param inHandle incoming Bezier handle attached to the interval's end keyframe
 */
@CubismEditor
public record AnimationBezierHandlePair(AnimationBezierHandle outHandle, AnimationBezierHandle inHandle) {

    /**
     * Validates that both handles are non-null.
     *
     * @param outHandle outgoing Bezier handle attached to the start keyframe
     * @param inHandle incoming Bezier handle attached to the end keyframe
     */
    public AnimationBezierHandlePair {
        Objects.requireNonNull(outHandle, "outHandle");
        Objects.requireNonNull(inHandle, "inHandle");
    }
}
