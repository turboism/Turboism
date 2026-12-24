package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Optional;
import java.util.OptionalDouble;

/** One keyframe on an {@link AnimationAttribute} curve. */
@CubismEditor
public interface AnimationKeyframe {

    /**
     * Frame position of this key in scene frames.
     *
     * @return the frame
     */
    int frame();

    /**
     * Scalar value at this key. Present for {@link AnimationAttributeKind#FLOAT}
     * and {@link AnimationAttributeKind#INTEGER} attributes.
     *
     * @return the value
     */
    OptionalDouble value();

    /**
     * Two-dimensional value at this key. Present for
     * {@link AnimationAttributeKind#POINT} attributes.
     *
     * @return an optional point value
     */
    Optional<Point2> pointValue();

    /**
     * Curve type recorded for this key's outgoing segment. Empty when the
     * backing sequence does not carry per-key curve types.
     *
     * @return an optional curve type
     */
    Optional<AnimationCurveType> curveType();

    /**
     * Incoming bezier handle, when the attribute sequence stores bezier
     * control points.
     *
     * @return an optional in handle
     */
    Optional<AnimationBezierHandle> inHandle();

    /**
     * Outgoing bezier handle, when stored.
     *
     * @return an optional out handle
     */
    Optional<AnimationBezierHandle> outHandle();
}
