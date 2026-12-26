package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Named cubic-Bezier easing presets across 8 standard families ({@code Basic}, {@code Cubic},
 * {@code Sine}, {@code Quad}, {@code Quart}, {@code Quint}, {@code Expo}, {@code Circ}).
 *
 * <p>Every preset defines normalized cubic-Bezier control points {@code (x1, y1, x2, y2)} with
 * {@code x1, x2} in {@code [0.0, 1.0]}, ensuring time-monotonic Bezier curves across any strictly
 * increasing keyframe interval {@code startFrame < endFrame}.</p>
 */
@CubismEditor
public enum AnimationEasingPreset {
    /** Standard CSS ease curve {@code (0.25, 0.1, 0.25, 1.0)}. */
    EASE("Basic", 0.25, 0.1, 0.25, 1.0),
    /** Standard CSS ease-in curve {@code (0.42, 0.0, 1.0, 1.0)}. */
    EASE_IN("Basic", 0.42, 0.0, 1.0, 1.0),
    /** Standard CSS ease-out curve {@code (0.0, 0.0, 0.58, 1.0)}. */
    EASE_OUT("Basic", 0.0, 0.0, 0.58, 1.0),
    /** Standard CSS ease-in-out curve {@code (0.42, 0.0, 0.58, 1.0)}. */
    EASE_IN_OUT("Basic", 0.42, 0.0, 0.58, 1.0),

    /** Cubic ease-in curve {@code (0.32, 0.0, 0.67, 0.0)}. */
    CUBIC_IN("Cubic", 0.32, 0.0, 0.67, 0.0),
    /** Cubic ease-out curve {@code (0.33, 1.0, 0.68, 1.0)}. */
    CUBIC_OUT("Cubic", 0.33, 1.0, 0.68, 1.0),
    /** Cubic ease-in-out curve {@code (0.65, 0.0, 0.35, 1.0)}. */
    CUBIC_IN_OUT("Cubic", 0.65, 0.0, 0.35, 1.0),

    /** Sine ease-in curve {@code (0.12, 0.0, 0.39, 0.0)}. */
    SINE_IN("Sine", 0.12, 0.0, 0.39, 0.0),
    /** Sine ease-out curve {@code (0.61, 1.0, 0.88, 1.0)}. */
    SINE_OUT("Sine", 0.61, 1.0, 0.88, 1.0),
    /** Sine ease-in-out curve {@code (0.37, 0.0, 0.63, 1.0)}. */
    SINE_IN_OUT("Sine", 0.37, 0.0, 0.63, 1.0),

    /** Quadratic ease-in curve {@code (0.11, 0.0, 0.5, 0.0)}. */
    QUAD_IN("Quad", 0.11, 0.0, 0.5, 0.0),
    /** Quadratic ease-out curve {@code (0.5, 1.0, 0.89, 1.0)}. */
    QUAD_OUT("Quad", 0.5, 1.0, 0.89, 1.0),
    /** Quadratic ease-in-out curve {@code (0.45, 0.0, 0.55, 1.0)}. */
    QUAD_IN_OUT("Quad", 0.45, 0.0, 0.55, 1.0),

    /** Quartic ease-in curve {@code (0.5, 0.0, 0.75, 0.0)}. */
    QUART_IN("Quart", 0.5, 0.0, 0.75, 0.0),
    /** Quartic ease-out curve {@code (0.25, 1.0, 0.5, 1.0)}. */
    QUART_OUT("Quart", 0.25, 1.0, 0.5, 1.0),
    /** Quartic ease-in-out curve {@code (0.76, 0.0, 0.24, 1.0)}. */
    QUART_IN_OUT("Quart", 0.76, 0.0, 0.24, 1.0),

    /** Quintic ease-in curve {@code (0.64, 0.0, 0.78, 0.0)}. */
    QUINT_IN("Quint", 0.64, 0.0, 0.78, 0.0),
    /** Quintic ease-out curve {@code (0.22, 1.0, 0.36, 1.0)}. */
    QUINT_OUT("Quint", 0.22, 1.0, 0.36, 1.0),
    /** Quintic ease-in-out curve {@code (0.83, 0.0, 0.17, 1.0)}. */
    QUINT_IN_OUT("Quint", 0.83, 0.0, 0.17, 1.0),

    /** Exponential ease-in curve {@code (0.7, 0.0, 0.84, 0.0)}. */
    EXPO_IN("Expo", 0.7, 0.0, 0.84, 0.0),
    /** Exponential ease-out curve {@code (0.16, 1.0, 0.3, 1.0)}. */
    EXPO_OUT("Expo", 0.16, 1.0, 0.3, 1.0),
    /** Exponential ease-in-out curve {@code (0.87, 0.0, 0.13, 1.0)}. */
    EXPO_IN_OUT("Expo", 0.87, 0.0, 0.13, 1.0),

    /** Circular ease-in curve {@code (0.55, 0.0, 1.0, 0.45)}. */
    CIRC_IN("Circ", 0.55, 0.0, 1.0, 0.45),
    /** Circular ease-out curve {@code (0.0, 0.55, 0.45, 1.0)}. */
    CIRC_OUT("Circ", 0.0, 0.55, 0.45, 1.0),
    /** Circular ease-in-out curve {@code (0.85, 0.0, 0.15, 1.0)}. */
    CIRC_IN_OUT("Circ", 0.85, 0.0, 0.15, 1.0);

    private final String family;
    private final double x1;
    private final double y1;
    private final double x2;
    private final double y2;

    AnimationEasingPreset(final String family, final double x1, final double y1, final double x2, final double y2) {
        this.family = family;
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
    }

    /**
     * Easing family name ({@code Basic}, {@code Cubic}, {@code Sine}, {@code Quad}, {@code Quart},
     * {@code Quint}, {@code Expo}, or {@code Circ}).
     *
     * @return the easing family name
     */
    public String family() {
        return family;
    }

    /**
     * Normalized X coordinate of the first control point in {@code [0.0, 1.0]}.
     *
     * @return first control point normalized X
     */
    public double x1() {
        return x1;
    }

    /**
     * Normalized Y coordinate of the first control point.
     *
     * @return first control point normalized Y
     */
    public double y1() {
        return y1;
    }

    /**
     * Normalized X coordinate of the second control point in {@code [0.0, 1.0]}.
     *
     * @return second control point normalized X
     */
    public double x2() {
        return x2;
    }

    /**
     * Normalized Y coordinate of the second control point.
     *
     * @return second control point normalized Y
     */
    public double y2() {
        return y2;
    }

    /**
     * Maps this preset's normalized cubic-Bezier control points onto the keyframe interval
     * {@code [startFrame, endFrame]} and value span {@code [startValue, endValue]} using
     * {@code double} intermediate precision.
     *
     * @param startFrame start keyframe index (must be strictly less than {@code endFrame})
     * @param startValue finite scalar value at {@code startFrame}
     * @param endFrame end keyframe index (must be strictly greater than {@code startFrame})
     * @param endValue finite scalar value at {@code endFrame}
     * @return mapped outgoing and incoming Bezier handles guaranteed to stay within {@code [startFrame, endFrame]}
     * @throws IllegalArgumentException when {@code startFrame >= endFrame} or either value is non-finite
     */
    public AnimationBezierHandlePair mapHandles(
            final int startFrame, final double startValue, final int endFrame, final double endValue) {
        if (startFrame >= endFrame) {
            throw new IllegalArgumentException(
                    "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
        }
        if (!Double.isFinite(startValue) || !Double.isFinite(endValue)) {
            throw new IllegalArgumentException("interval values must be finite");
        }
        final double dt = (double) endFrame - (double) startFrame;
        final double dv = endValue - startValue;
        final float outFrame = clampFrame(startFrame + x1 * dt, startFrame, endFrame);
        final double outValue = startValue + y1 * dv;
        final float inFrame = clampFrame(startFrame + x2 * dt, startFrame, endFrame);
        final double inValue = startValue + y2 * dv;
        return new AnimationBezierHandlePair(
                new AnimationBezierHandle(outFrame, outValue, false),
                new AnimationBezierHandle(inFrame, inValue, false));
    }

    private static float clampFrame(final double frame, final int minFrame, final int maxFrame) {
        final double clamped = Math.max(minFrame, Math.min(maxFrame, frame));
        final float asFloat = (float) clamped;
        if (asFloat < minFrame) {
            return (float) minFrame;
        }
        if (asFloat > maxFrame) {
            return (float) maxFrame;
        }
        return asFloat;
    }
}
