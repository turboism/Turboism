package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic curve manipulation algorithms for animation intervals: handle tidying, scalar
 * segment evaluation, and frame-step materialization into native {@link AnimationCurveType#STEP}
 * keyframes.
 */
@CubismEditor
public final class AnimationCurveTools {

    private static final int BEZIER_BISECTION_ITERATIONS = 48;

    private AnimationCurveTools() {}

    /**
     * Clamps out-of-range Bezier handle frame coordinates into {@code [startFrame, endFrame]} so
     * the interval remains strictly time-monotonic. Missing handles default to one-third and
     * two-thirds linear points along the interval.
     *
     * @param startFrame start keyframe index (must be strictly less than {@code endFrame})
     * @param startValue finite scalar value at {@code startFrame}
     * @param endFrame end keyframe index (must be strictly greater than {@code startFrame})
     * @param endValue finite scalar value at {@code endFrame}
     * @param outHandle optional outgoing handle on {@code startFrame}, or {@code null}
     * @param inHandle optional incoming handle on {@code endFrame}, or {@code null}
     * @return tidied handle pair with frame positions within {@code [startFrame, endFrame]}
     * @throws IllegalArgumentException when {@code startFrame >= endFrame} or either value is non-finite
     */
    public static AnimationBezierHandlePair tidyHandles(
            final int startFrame,
            final double startValue,
            final int endFrame,
            final double endValue,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle) {
        if (startFrame >= endFrame) {
            throw new IllegalArgumentException(
                    "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
        }
        if (!Double.isFinite(startValue) || !Double.isFinite(endValue)) {
            throw new IllegalArgumentException("interval values must be finite");
        }
        final double dt = (double) endFrame - (double) startFrame;
        final double dv = endValue - startValue;
        final AnimationBezierHandle tidiedOut = outHandle == null
                ? new AnimationBezierHandle(
                        clampFrame(startFrame + dt / 3.0, startFrame, endFrame), startValue + dv / 3.0, false)
                : new AnimationBezierHandle(
                        clampFrame(outHandle.frame(), startFrame, endFrame), outHandle.value(), outHandle.corner());
        final AnimationBezierHandle tidiedIn = inHandle == null
                ? new AnimationBezierHandle(
                        clampFrame(startFrame + (2.0 * dt) / 3.0, startFrame, endFrame),
                        startValue + (2.0 * dv) / 3.0,
                        false)
                : new AnimationBezierHandle(
                        clampFrame(inHandle.frame(), startFrame, endFrame), inHandle.value(), inHandle.corner());
        return new AnimationBezierHandlePair(tidiedOut, tidiedIn);
    }

    /**
     * Evaluates a scalar animation segment defined by {@code start} and {@code end} at
     * {@code frame}.
     *
     * @param start start keyframe carrying a scalar value
     * @param end end keyframe carrying a scalar value with {@code end.frame() > start.frame()}
     * @param frame target frame position within {@code [start.frame(), end.frame()]}
     * @return evaluated scalar value at {@code frame}
     * @throws NullPointerException when {@code start} or {@code end} is {@code null}
     * @throws IllegalArgumentException when the interval or frame is invalid or scalar values are absent
     */
    public static double evaluateScalarSegment(
            final AnimationKeyframe start, final AnimationKeyframe end, final double frame) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (start.value().isEmpty() || end.value().isEmpty()) {
            throw new IllegalArgumentException("both start and end keyframes must carry scalar values");
        }
        return evaluateScalarSegment(
                start.frame(),
                start.value().getAsDouble(),
                end.frame(),
                end.value().getAsDouble(),
                start.curveType().orElse(AnimationCurveType.LINEAR),
                start.outHandle().orElse(null),
                end.inHandle().orElse(null),
                frame);
    }

    /**
     * Evaluates a scalar animation segment at {@code frame}.
     *
     * @param startFrame start keyframe index
     * @param startValue finite scalar value at {@code startFrame}
     * @param endFrame end keyframe index ({@code > startFrame})
     * @param endValue finite scalar value at {@code endFrame}
     * @param curveType outgoing segment curve type ({@code null} defaults to {@link AnimationCurveType#LINEAR})
     * @param outHandle optional outgoing Bezier handle at {@code startFrame}
     * @param inHandle optional incoming Bezier handle at {@code endFrame}
     * @param frame finite target frame within {@code [startFrame, endFrame]}
     * @return evaluated scalar value at {@code frame}
     * @throws IllegalArgumentException when arguments are non-finite or out of range
     */
    public static double evaluateScalarSegment(
            final int startFrame,
            final double startValue,
            final int endFrame,
            final double endValue,
            final AnimationCurveType curveType,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle,
            final double frame) {
        if (startFrame >= endFrame) {
            throw new IllegalArgumentException(
                    "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
        }
        if (!Double.isFinite(startValue) || !Double.isFinite(endValue) || !Double.isFinite(frame)) {
            throw new IllegalArgumentException("segment values and frame must be finite");
        }
        if (frame < startFrame || frame > endFrame) {
            throw new IllegalArgumentException(
                    "frame (" + frame + ") must lie within [" + startFrame + ", " + endFrame + "]");
        }
        if (frame == startFrame) {
            return startValue;
        }
        if (frame == endFrame) {
            return endValue;
        }
        final AnimationCurveType effectiveType = curveType == null ? AnimationCurveType.LINEAR : curveType;
        return switch (effectiveType) {
            case STEP -> startValue;
            case INVERSE_STEP -> endValue;
            case LINEAR -> {
                final double u = (frame - startFrame) / ((double) endFrame - (double) startFrame);
                yield startValue + u * (endValue - startValue);
            }
            case BEZIER, SMOOTH -> {
                final AnimationBezierHandlePair handles;
                if (effectiveType == AnimationCurveType.SMOOTH && outHandle == null && inHandle == null) {
                    final double dt = (double) endFrame - (double) startFrame;
                    handles = new AnimationBezierHandlePair(
                            new AnimationBezierHandle(
                                    clampFrame(startFrame + dt / 3.0, startFrame, endFrame), startValue, false),
                            new AnimationBezierHandle(
                                    clampFrame(startFrame + (2.0 * dt) / 3.0, startFrame, endFrame), endValue, false));
                } else {
                    handles = tidyHandles(startFrame, startValue, endFrame, endValue, outHandle, inHandle);
                }
                final double t = solveCubicBezierT(
                        startFrame,
                        handles.outHandle().frame(),
                        handles.inHandle().frame(),
                        endFrame,
                        frame);
                yield evalCubic(
                        startValue,
                        handles.outHandle().value(),
                        handles.inHandle().value(),
                        endValue,
                        t);
            }
        };
    }

    /**
     * Samples the interval {@code [start.frame(), end.frame())} every {@code stepFrames} frames
     * (with {@code stepFrames >= 2}) using the segment's underlying interpolation curve and
     * materializes the result as {@link AnimationCurveType#STEP} keyframes.
     *
     * @param start start keyframe carrying a scalar value
     * @param end end keyframe carrying a scalar value with {@code end.frame() > start.frame()}
     * @param stepFrames frame stepping stride (must be {@code >= 2})
     * @return ordered immutable list of materialized {@link AnimationCurveType#STEP} keyframes
     * @throws NullPointerException when {@code start} or {@code end} is {@code null}
     * @throws IllegalArgumentException when {@code stepFrames < 2}, {@code start.frame() >= end.frame()},
     *         or scalar values are missing
     */
    public static List<AnimationKeyframe> sampleFrameStep(
            final AnimationKeyframe start, final AnimationKeyframe end, final int stepFrames) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (start.value().isEmpty() || end.value().isEmpty()) {
            throw new IllegalArgumentException("both start and end keyframes must carry scalar values");
        }
        return sampleFrameStep(
                start.frame(),
                start.value().getAsDouble(),
                end.frame(),
                end.value().getAsDouble(),
                start.curveType().orElse(AnimationCurveType.LINEAR),
                start.outHandle().orElse(null),
                end.inHandle().orElse(null),
                stepFrames);
    }

    /**
     * Samples the interval {@code [startFrame, endFrame)} every {@code stepFrames} frames
     * (with {@code stepFrames >= 2}) using the segment's underlying interpolation curve and
     * materializes the result as {@link AnimationCurveType#STEP} keyframes.
     *
     * @param startFrame start keyframe index
     * @param startValue finite scalar value at {@code startFrame}
     * @param endFrame end keyframe index ({@code > startFrame})
     * @param endValue finite scalar value at {@code endFrame}
     * @param curveType outgoing segment curve type ({@code null} defaults to {@link AnimationCurveType#LINEAR})
     * @param outHandle optional outgoing Bezier handle at {@code startFrame}
     * @param inHandle optional incoming Bezier handle at {@code endFrame}
     * @param stepFrames frame stepping stride (must be {@code >= 2})
     * @return ordered immutable list of materialized {@link AnimationCurveType#STEP} keyframes
     * @throws IllegalArgumentException when {@code stepFrames < 2}, {@code startFrame >= endFrame},
     *         or values are non-finite
     */
    public static List<AnimationKeyframe> sampleFrameStep(
            final int startFrame,
            final double startValue,
            final int endFrame,
            final double endValue,
            final AnimationCurveType curveType,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle,
            final int stepFrames) {
        if (stepFrames < 2) {
            throw new IllegalArgumentException("stepFrames must be >= 2, got " + stepFrames);
        }
        if (startFrame >= endFrame) {
            throw new IllegalArgumentException(
                    "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
        }
        if (!Double.isFinite(startValue) || !Double.isFinite(endValue)) {
            throw new IllegalArgumentException("interval values must be finite");
        }
        final List<AnimationKeyframe> samples = new ArrayList<>();
        for (long f = startFrame; f < endFrame; f += stepFrames) {
            final int frame = (int) f;
            final double val = evaluateScalarSegment(
                    startFrame, startValue, endFrame, endValue, curveType, outHandle, inHandle, frame);
            samples.add(
                    AnimationKeyframe.scalar(frame, val, AnimationCurveType.STEP, Optional.empty(), Optional.empty()));
        }
        return List.copyOf(samples);
    }

    /**
     * Computes the exact number of {@link AnimationCurveType#STEP} keyframes that
     * {@link #sampleFrameStep(int, double, int, double, AnimationCurveType, AnimationBezierHandle, AnimationBezierHandle, int)}
     * will emit for the given interval and stride.
     *
     * @param startFrame start keyframe index
     * @param endFrame end keyframe index ({@code > startFrame})
     * @param stepFrames frame stepping stride ({@code >= 2})
     * @return count of sampled keyframes in {@code [startFrame, endFrame)}
     * @throws IllegalArgumentException when {@code startFrame >= endFrame} or {@code stepFrames < 2}
     */
    public static int frameStepSampleCount(final int startFrame, final int endFrame, final int stepFrames) {
        if (stepFrames < 2) {
            throw new IllegalArgumentException("stepFrames must be >= 2, got " + stepFrames);
        }
        if (startFrame >= endFrame) {
            throw new IllegalArgumentException(
                    "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
        }
        final long span = (long) endFrame - (long) startFrame;
        final long count = ((span - 1L) / stepFrames) + 1L;
        if (count > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("frame step sample count exceeds integer limit");
        }
        return (int) count;
    }

    private static double solveCubicBezierT(
            final double x0, final double x1, final double x2, final double x3, final double targetX) {
        double lo = 0.0;
        double hi = 1.0;
        for (int i = 0; i < BEZIER_BISECTION_ITERATIONS; i++) {
            final double mid = 0.5 * (lo + hi);
            final double x = evalCubic(x0, x1, x2, x3, mid);
            if (x < targetX) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    private static double evalCubic(
            final double p0, final double p1, final double p2, final double p3, final double t) {
        final double u = 1.0 - t;
        return (u * u * u * p0) + (3.0 * u * u * t * p1) + (3.0 * u * t * t * p2) + (t * t * t * p3);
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
