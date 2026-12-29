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

    /**
     * Whether this keyframe locks its Bezier handles to remain collinear/smooth
     * ({@code CBezierPt.getForceFixSmoothHandle()}). Empty when the backing sequence is not a
     * mutable Bezier sequence or smooth-handle lock metadata is absent.
     *
     * @return an optional smooth-handle lock flag
     */
    default Optional<Boolean> forceFixSmoothHandle() {
        return Optional.empty();
    }

    /**
     * Whether this two-dimensional point keyframe is a sharp spatial corner
     * ({@code CPtTNS.isCorner$cubism()}). Empty for non-point attributes or when point corner
     * metadata is absent.
     *
     * @return an optional spatial corner flag
     */
    default Optional<Boolean> pointCorner() {
        return Optional.empty();
    }

    /**
     * Creates an immutable scalar keyframe without curve type or bezier handles.
     *
     * @param frame frame position in scene frames
     * @param value finite scalar value
     * @return an immutable scalar keyframe
     */
    static AnimationKeyframe scalar(final int frame, final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
        return new AnimationKeyframe() {
            @Override
            public int frame() {
                return frame;
            }

            @Override
            public OptionalDouble value() {
                return OptionalDouble.of(value);
            }

            @Override
            public Optional<Point2> pointValue() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationCurveType> curveType() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationBezierHandle> inHandle() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationBezierHandle> outHandle() {
                return Optional.empty();
            }
        };
    }

    /**
     * Creates an immutable scalar keyframe with curve type and optional bezier handles.
     *
     * @param frame frame position in scene frames
     * @param value finite scalar value
     * @param curveType outgoing curve type
     * @param inHandle optional incoming bezier handle
     * @param outHandle optional outgoing bezier handle
     * @return an immutable scalar keyframe
     */
    static AnimationKeyframe scalar(
            final int frame,
            final double value,
            final AnimationCurveType curveType,
            final Optional<AnimationBezierHandle> inHandle,
            final Optional<AnimationBezierHandle> outHandle) {
        return scalar(frame, value, curveType, inHandle, outHandle, Optional.empty());
    }

    /**
     * Creates an immutable scalar keyframe with curve type, optional bezier handles, and optional
     * smooth-handle lock flag.
     *
     * @param frame frame position in scene frames
     * @param value finite scalar value
     * @param curveType outgoing curve type
     * @param inHandle optional incoming bezier handle
     * @param outHandle optional outgoing bezier handle
     * @param forceFixSmoothHandle optional smooth-handle lock flag
     * @return an immutable scalar keyframe
     */
    static AnimationKeyframe scalar(
            final int frame,
            final double value,
            final AnimationCurveType curveType,
            final Optional<AnimationBezierHandle> inHandle,
            final Optional<AnimationBezierHandle> outHandle,
            final Optional<Boolean> forceFixSmoothHandle) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
        java.util.Objects.requireNonNull(curveType, "curveType");
        java.util.Objects.requireNonNull(inHandle, "inHandle");
        java.util.Objects.requireNonNull(outHandle, "outHandle");
        java.util.Objects.requireNonNull(forceFixSmoothHandle, "forceFixSmoothHandle");
        return new AnimationKeyframe() {
            @Override
            public int frame() {
                return frame;
            }

            @Override
            public OptionalDouble value() {
                return OptionalDouble.of(value);
            }

            @Override
            public Optional<Point2> pointValue() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationCurveType> curveType() {
                return Optional.of(curveType);
            }

            @Override
            public Optional<AnimationBezierHandle> inHandle() {
                return inHandle;
            }

            @Override
            public Optional<AnimationBezierHandle> outHandle() {
                return outHandle;
            }

            @Override
            public Optional<Boolean> forceFixSmoothHandle() {
                return forceFixSmoothHandle;
            }
        };
    }

    /**
     * Creates an immutable two-dimensional point keyframe.
     *
     * @param frame frame position in scene frames
     * @param x finite X coordinate
     * @param y finite Y coordinate
     * @return an immutable point keyframe
     */
    static AnimationKeyframe point(final int frame, final float x, final float y) {
        return point(frame, x, y, Optional.empty());
    }

    /**
     * Creates an immutable two-dimensional point keyframe with an explicit spatial corner flag.
     *
     * @param frame frame position in scene frames
     * @param x finite X coordinate
     * @param y finite Y coordinate
     * @param corner {@code true} for a sharp spatial corner, {@code false} for a smooth path point
     * @return an immutable point keyframe
     */
    static AnimationKeyframe point(final int frame, final float x, final float y, final boolean corner) {
        return point(frame, x, y, Optional.of(corner));
    }

    /**
     * Creates an immutable two-dimensional point keyframe with an optional spatial corner flag.
     *
     * @param frame frame position in scene frames
     * @param x finite X coordinate
     * @param y finite Y coordinate
     * @param pointCorner optional spatial corner flag
     * @return an immutable point keyframe
     */
    static AnimationKeyframe point(final int frame, final float x, final float y, final Optional<Boolean> pointCorner) {
        final Point2 pt = new Point2(x, y);
        java.util.Objects.requireNonNull(pointCorner, "pointCorner");
        return new AnimationKeyframe() {
            @Override
            public int frame() {
                return frame;
            }

            @Override
            public OptionalDouble value() {
                return OptionalDouble.empty();
            }

            @Override
            public Optional<Point2> pointValue() {
                return Optional.of(pt);
            }

            @Override
            public Optional<AnimationCurveType> curveType() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationBezierHandle> inHandle() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationBezierHandle> outHandle() {
                return Optional.empty();
            }

            @Override
            public Optional<Boolean> pointCorner() {
                return pointCorner;
            }
        };
    }
}
