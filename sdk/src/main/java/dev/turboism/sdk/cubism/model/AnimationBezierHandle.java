package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * One bezier control handle attached to an {@link AnimationKeyframe}.
 *
 * @param frame the host-reported frame position of the control point
 * @param value the control point value
 * @param corner whether the handle is broken into a corner (non-continuous)
 */
@CubismEditor
public record AnimationBezierHandle(float frame, double value, boolean corner) {

    /**
     * Creates a new {@code AnimationBezierHandle} instance.
     *
     * @param frame the frame
     * @param value the value
     * @param corner the corner
     */
    public AnimationBezierHandle {
        if (!Float.isFinite(frame)) {
            throw new IllegalArgumentException("frame must be finite");
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
    }
}
