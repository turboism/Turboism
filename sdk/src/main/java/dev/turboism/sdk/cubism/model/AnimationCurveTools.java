package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Deterministic curve manipulation algorithms for animation intervals: handle tidying, scalar
 * segment evaluation, frame-step materialization into native {@link AnimationCurveType#STEP}
 * keyframes, seamless loop closure with cross-seam C1 tangent alignment, and loop seam continuity
 * assessment.
 */
@CubismEditor
public final class AnimationCurveTools {

    private static final int BEZIER_BISECTION_ITERATIONS = 48;
    private static final double MIN_HANDLE_FRAME_DELTA = 1e-4;

    /** Default absolute tolerance for loop boundary value continuity checks. */
    public static final double DEFAULT_LOOP_VALUE_TOLERANCE = 1e-4;

    /** Default absolute tolerance (value units per frame) for loop boundary tangent continuity checks. */
    public static final double DEFAULT_LOOP_TANGENT_TOLERANCE = 1e-3;

    private AnimationCurveTools() {}

    /**
     * Strategy selecting how start and end boundary values (and tangent slopes) are unified when
     * closing an animation loop across {@code [loopStartFrame, loopEndFrame]}.
     */
    @CubismEditor
    public enum LoopAnchor {
        /** Keep the start boundary value and outgoing tangent slope, matching the end to the start. */
        MATCH_START,
        /** Keep the end boundary value and incoming tangent slope, matching the start to the end. */
        MATCH_END,
        /** Average the start and end boundary values and tangent slopes symmetrically. */
        AVERAGE
    }

    /**
     * Deterministic scalar loop closure plan produced by
     * {@link #closeScalarLoop(List, int, int, LoopAnchor, boolean)}.
     *
     * @param closedValue unified finite scalar value to write at both loop boundaries
     * @param startOutHandle optional C1-aligned outgoing Bezier handle at {@code loopStartFrame}
     * @param endInHandle optional C1-aligned incoming Bezier handle at {@code loopEndFrame}
     * @param tangentAligned {@code true} when cross-seam C1 tangent handles were computed
     */
    @CubismEditor
    public record ScalarLoopClosure(
            double closedValue,
            Optional<AnimationBezierHandle> startOutHandle,
            Optional<AnimationBezierHandle> endInHandle,
            boolean tangentAligned) {

        /**
         * Validates scalar loop closure fields.
         *
         * @param closedValue finite unified boundary scalar value
         * @param startOutHandle non-null optional outgoing handle at {@code loopStartFrame}
         * @param endInHandle non-null optional incoming handle at {@code loopEndFrame}
         * @param tangentAligned whether C1 tangent alignment was computed
         */
        public ScalarLoopClosure {
            if (!Double.isFinite(closedValue)) {
                throw new IllegalArgumentException("closedValue must be finite");
            }
            Objects.requireNonNull(startOutHandle, "startOutHandle");
            Objects.requireNonNull(endInHandle, "endInHandle");
        }
    }

    /**
     * Zero-side-effect loop seam continuity assessment across {@code [loopStartFrame, loopEndFrame]}.
     *
     * @param startValue evaluated curve value at {@code loopStartFrame}
     * @param endValue evaluated curve value at {@code loopEndFrame}
     * @param valueDiscontinuity absolute difference {@code |endValue - startValue|}
     * @param startOutSlope outgoing first derivative ({@code dv/df}) at {@code loopStartFrame}, when differentiable
     * @param endInSlope incoming first derivative ({@code dv/df}) at {@code loopEndFrame}, when differentiable
     * @param tangentDiscontinuity absolute slope difference {@code |endInSlope - startOutSlope|}, when both slopes exist
     * @param valueContinuous {@code true} when {@code valueDiscontinuity <= valueTolerance}
     * @param tangentContinuous {@code true} when tangents are within tolerance or not applicable (e.g. {@link AnimationCurveType#STEP})
     */
    @CubismEditor
    public record LoopSeamContinuity(
            double startValue,
            double endValue,
            double valueDiscontinuity,
            OptionalDouble startOutSlope,
            OptionalDouble endInSlope,
            OptionalDouble tangentDiscontinuity,
            boolean valueContinuous,
            boolean tangentContinuous) {

        /**
         * Validates loop seam continuity fields.
         *
         * @param startValue finite start boundary value
         * @param endValue finite end boundary value
         * @param valueDiscontinuity non-negative finite value difference
         * @param startOutSlope non-null optional outgoing slope
         * @param endInSlope non-null optional incoming slope
         * @param tangentDiscontinuity non-null optional tangent slope difference
         * @param valueContinuous whether value continuity holds
         * @param tangentContinuous whether tangent continuity holds
         */
        public LoopSeamContinuity {
            if (!Double.isFinite(startValue)
                    || !Double.isFinite(endValue)
                    || !Double.isFinite(valueDiscontinuity)
                    || valueDiscontinuity < 0.0) {
                throw new IllegalArgumentException("seam values and discontinuity must be finite and non-negative");
            }
            Objects.requireNonNull(startOutSlope, "startOutSlope");
            Objects.requireNonNull(endInSlope, "endInSlope");
            Objects.requireNonNull(tangentDiscontinuity, "tangentDiscontinuity");
        }
    }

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

    /**
     * Unifies start and end scalar values according to {@code anchor}.
     *
     * @param startValue finite scalar value at the loop start boundary
     * @param endValue finite scalar value at the loop end boundary
     * @param anchor anchoring strategy
     * @return unified finite scalar boundary value
     * @throws NullPointerException when {@code anchor} is {@code null}
     * @throws IllegalArgumentException when either value is non-finite
     */
    public static double closeScalarValue(final double startValue, final double endValue, final LoopAnchor anchor) {
        Objects.requireNonNull(anchor, "anchor");
        if (!Double.isFinite(startValue) || !Double.isFinite(endValue)) {
            throw new IllegalArgumentException("loop boundary values must be finite");
        }
        return switch (anchor) {
            case MATCH_START -> startValue;
            case MATCH_END -> endValue;
            case AVERAGE -> 0.5 * (startValue + endValue);
        };
    }

    /**
     * Unifies start and end two-dimensional point values according to {@code anchor}.
     *
     * @param startPoint point value at the loop start boundary
     * @param endPoint point value at the loop end boundary
     * @param anchor anchoring strategy
     * @return unified point value to write at both loop boundaries
     * @throws NullPointerException when any argument is {@code null}
     * @throws IllegalArgumentException when any coordinate is non-finite
     */
    public static Point2 closePointLoop(final Point2 startPoint, final Point2 endPoint, final LoopAnchor anchor) {
        Objects.requireNonNull(startPoint, "startPoint");
        Objects.requireNonNull(endPoint, "endPoint");
        Objects.requireNonNull(anchor, "anchor");
        if (!Float.isFinite(startPoint.x())
                || !Float.isFinite(startPoint.y())
                || !Float.isFinite(endPoint.x())
                || !Float.isFinite(endPoint.y())) {
            throw new IllegalArgumentException("loop boundary point coordinates must be finite");
        }
        return switch (anchor) {
            case MATCH_START -> startPoint;
            case MATCH_END -> endPoint;
            case AVERAGE ->
                new Point2((float) (0.5 * ((double) startPoint.x() + (double) endPoint.x())), (float)
                        (0.5 * ((double) startPoint.y() + (double) endPoint.y())));
        };
    }

    /**
     * Evaluates a scalar keyframe track at {@code frame}, holding the first keyframe's value before
     * the earliest keyframe and the last keyframe's value after the latest keyframe.
     *
     * @param keyframes non-empty list of keyframes carrying scalar values
     * @param frame finite timeline frame to evaluate
     * @return evaluated scalar value at {@code frame}
     * @throws NullPointerException when {@code keyframes} or any element is {@code null}
     * @throws IllegalArgumentException when {@code keyframes} is empty, {@code frame} is non-finite,
     *         or any keyframe lacks a scalar value
     */
    public static double evaluateScalarTrack(final List<AnimationKeyframe> keyframes, final double frame) {
        if (!Double.isFinite(frame)) {
            throw new IllegalArgumentException("frame must be finite");
        }
        final List<AnimationKeyframe> sorted = sortScalarKeyframes(keyframes);
        return evaluateSortedScalarTrack(sorted, frame);
    }

    /**
     * Computes a deterministic loop closure plan over {@code [loopStartFrame, loopEndFrame]},
     * unifying boundary scalar values according to {@code anchor} and optionally aligning
     * cross-seam {@link AnimationCurveType#BEZIER} / {@link AnimationCurveType#SMOOTH} handles to a
     * unified C1 tangent slope while keeping handle frame coordinates time-monotonic via
     * {@link #tidyHandles(int, double, int, double, AnimationBezierHandle, AnimationBezierHandle)}.
     *
     * @param keyframes non-empty list of scalar keyframes on the attribute
     * @param loopStartFrame inclusive loop start frame ({@code < loopEndFrame})
     * @param loopEndFrame inclusive loop end frame ({@code > loopStartFrame})
     * @param anchor boundary anchoring strategy
     * @param alignTangents {@code true} to compute C1-aligned Bezier handles across the seam
     * @return deterministic scalar loop closure plan
     * @throws NullPointerException when {@code keyframes} or {@code anchor} is {@code null}
     * @throws IllegalArgumentException when {@code loopStartFrame >= loopEndFrame} or keyframes are invalid
     */
    public static ScalarLoopClosure closeScalarLoop(
            final List<AnimationKeyframe> keyframes,
            final int loopStartFrame,
            final int loopEndFrame,
            final LoopAnchor anchor,
            final boolean alignTangents) {
        Objects.requireNonNull(anchor, "anchor");
        if (loopStartFrame >= loopEndFrame) {
            throw new IllegalArgumentException("loopStartFrame (" + loopStartFrame
                    + ") must be strictly less than loopEndFrame (" + loopEndFrame + ")");
        }
        final List<AnimationKeyframe> sorted = sortScalarKeyframes(keyframes);
        final double origStartValue = evaluateSortedScalarTrack(sorted, loopStartFrame);
        final double origEndValue = evaluateSortedScalarTrack(sorted, loopEndFrame);
        final double closedValue = closeScalarValue(origStartValue, origEndValue, anchor);

        if (!alignTangents) {
            return new ScalarLoopClosure(closedValue, Optional.empty(), Optional.empty(), false);
        }

        final AnimationKeyframe exactStart = findKeyframeAt(sorted, loopStartFrame);
        final AnimationKeyframe exactEnd = findKeyframeAt(sorted, loopEndFrame);
        final AnimationKeyframe nextAfterStart = findFirstKeyframeAfter(sorted, loopStartFrame, loopEndFrame);
        final AnimationKeyframe prevBeforeEnd = findLastKeyframeBefore(sorted, loopStartFrame, loopEndFrame);

        final int firstEndFrame = nextAfterStart != null ? nextAfterStart.frame() : loopEndFrame;
        final double firstEndOrigValue =
                nextAfterStart != null ? nextAfterStart.value().orElseThrow() : origEndValue;
        final double firstEndClosedValue = firstEndFrame == loopEndFrame ? closedValue : firstEndOrigValue;
        final AnimationCurveType firstCurveType = resolveStartSegmentCurveType(sorted, exactStart, loopStartFrame);

        final int lastStartFrame = prevBeforeEnd != null ? prevBeforeEnd.frame() : loopStartFrame;
        final double lastStartOrigValue =
                prevBeforeEnd != null ? prevBeforeEnd.value().orElseThrow() : origStartValue;
        final double lastStartClosedValue = lastStartFrame == loopStartFrame ? closedValue : lastStartOrigValue;
        final AnimationCurveType lastCurveType = resolveEndSegmentCurveType(sorted, prevBeforeEnd, loopEndFrame);

        final boolean firstSmooth = isSmoothCurveType(firstCurveType);
        final boolean lastSmooth = isSmoothCurveType(lastCurveType);
        if ((!firstSmooth && !lastSmooth) || isSteppedCurveType(firstCurveType) || isSteppedCurveType(lastCurveType)) {
            return new ScalarLoopClosure(closedValue, Optional.empty(), Optional.empty(), false);
        }

        final AnimationBezierHandle origOutHandle =
                exactStart != null ? exactStart.outHandle().orElse(null) : null;
        final AnimationBezierHandle firstInHandle =
                nextAfterStart != null ? nextAfterStart.inHandle().orElse(null) : null;
        final AnimationBezierHandle lastOutHandle =
                prevBeforeEnd != null ? prevBeforeEnd.outHandle().orElse(null) : null;
        final AnimationBezierHandle origInHandle =
                exactEnd != null ? exactEnd.inHandle().orElse(null) : null;

        final double startSlope = firstSmooth
                ? computeBoundaryOutSlope(
                        loopStartFrame,
                        origStartValue,
                        firstEndFrame,
                        firstEndOrigValue,
                        firstCurveType,
                        origOutHandle,
                        firstInHandle)
                : (firstEndClosedValue - closedValue) / ((double) firstEndFrame - (double) loopStartFrame);

        final double endSlope = lastSmooth
                ? computeBoundaryInSlope(
                        lastStartFrame,
                        lastStartOrigValue,
                        loopEndFrame,
                        origEndValue,
                        lastCurveType,
                        lastOutHandle,
                        origInHandle)
                : (closedValue - lastStartClosedValue) / ((double) loopEndFrame - (double) lastStartFrame);

        final double seamSlope;
        if (firstSmooth && lastSmooth) {
            seamSlope = switch (anchor) {
                case MATCH_START -> startSlope;
                case MATCH_END -> endSlope;
                case AVERAGE -> 0.5 * (startSlope + endSlope);
            };
        } else if (firstSmooth) {
            seamSlope = endSlope;
        } else {
            seamSlope = startSlope;
        }

        AnimationBezierHandle alignedOut = null;
        if (firstSmooth) {
            final double firstDt = (double) firstEndFrame - (double) loopStartFrame;
            final double preferredDx =
                    (origOutHandle != null && origOutHandle.frame() > loopStartFrame + MIN_HANDLE_FRAME_DELTA)
                            ? ((double) origOutHandle.frame() - (double) loopStartFrame)
                            : firstDt / 3.0;
            final AnimationBezierHandle candidateOut = new AnimationBezierHandle(
                    clampFrame(loopStartFrame + preferredDx, loopStartFrame, firstEndFrame),
                    closedValue + seamSlope * preferredDx,
                    false);
            final AnimationBezierHandlePair tidiedFirst = tidyHandles(
                    loopStartFrame, closedValue, firstEndFrame, firstEndClosedValue, candidateOut, firstInHandle);
            float outFrame = tidiedFirst.outHandle().frame();
            double actualDx = (double) outFrame - (double) loopStartFrame;
            if (actualDx <= MIN_HANDLE_FRAME_DELTA) {
                outFrame = clampFrame(loopStartFrame + firstDt / 3.0, loopStartFrame, firstEndFrame);
                actualDx = (double) outFrame - (double) loopStartFrame;
            }
            alignedOut = new AnimationBezierHandle(outFrame, closedValue + seamSlope * actualDx, false);
        }

        AnimationBezierHandle alignedIn = null;
        if (lastSmooth) {
            final double lastDt = (double) loopEndFrame - (double) lastStartFrame;
            final double preferredDx =
                    (origInHandle != null && origInHandle.frame() < loopEndFrame - MIN_HANDLE_FRAME_DELTA)
                            ? ((double) loopEndFrame - (double) origInHandle.frame())
                            : lastDt / 3.0;
            final AnimationBezierHandle candidateIn = new AnimationBezierHandle(
                    clampFrame(loopEndFrame - preferredDx, lastStartFrame, loopEndFrame),
                    closedValue - seamSlope * preferredDx,
                    false);
            final AnimationBezierHandlePair tidiedLast = tidyHandles(
                    lastStartFrame, lastStartClosedValue, loopEndFrame, closedValue, lastOutHandle, candidateIn);
            float inFrame = tidiedLast.inHandle().frame();
            double actualDx = (double) loopEndFrame - (double) inFrame;
            if (actualDx <= MIN_HANDLE_FRAME_DELTA) {
                inFrame = clampFrame(loopEndFrame - lastDt / 3.0, lastStartFrame, loopEndFrame);
                actualDx = (double) loopEndFrame - (double) inFrame;
            }
            alignedIn = new AnimationBezierHandle(inFrame, closedValue - seamSlope * actualDx, false);
        }

        return new ScalarLoopClosure(
                closedValue,
                Optional.ofNullable(alignedOut),
                Optional.ofNullable(alignedIn),
                alignedOut != null || alignedIn != null);
    }

    /**
     * Assesses loop seam value and first-derivative tangent continuity across
     * {@code [loopStartFrame, loopEndFrame]} using {@link #DEFAULT_LOOP_VALUE_TOLERANCE} and
     * {@link #DEFAULT_LOOP_TANGENT_TOLERANCE}.
     *
     * @param keyframes non-empty list of scalar keyframes
     * @param loopStartFrame loop start frame ({@code < loopEndFrame})
     * @param loopEndFrame loop end frame ({@code > loopStartFrame})
     * @return zero-side-effect loop seam continuity assessment
     */
    public static LoopSeamContinuity assessLoopSeamContinuity(
            final List<AnimationKeyframe> keyframes, final int loopStartFrame, final int loopEndFrame) {
        return assessLoopSeamContinuity(
                keyframes, loopStartFrame, loopEndFrame, DEFAULT_LOOP_VALUE_TOLERANCE, DEFAULT_LOOP_TANGENT_TOLERANCE);
    }

    /**
     * Assesses loop seam value and first-derivative tangent continuity across
     * {@code [loopStartFrame, loopEndFrame]} with explicit tolerances.
     *
     * @param keyframes non-empty list of scalar keyframes
     * @param loopStartFrame loop start frame ({@code < loopEndFrame})
     * @param loopEndFrame loop end frame ({@code > loopStartFrame})
     * @param valueTolerance non-negative finite value discontinuity tolerance
     * @param tangentTolerance non-negative finite tangent slope discontinuity tolerance (value units per frame)
     * @return zero-side-effect loop seam continuity assessment
     * @throws NullPointerException when {@code keyframes} is {@code null}
     * @throws IllegalArgumentException when interval or tolerances are invalid
     */
    public static LoopSeamContinuity assessLoopSeamContinuity(
            final List<AnimationKeyframe> keyframes,
            final int loopStartFrame,
            final int loopEndFrame,
            final double valueTolerance,
            final double tangentTolerance) {
        if (loopStartFrame >= loopEndFrame) {
            throw new IllegalArgumentException("loopStartFrame (" + loopStartFrame
                    + ") must be strictly less than loopEndFrame (" + loopEndFrame + ")");
        }
        if (!Double.isFinite(valueTolerance) || valueTolerance < 0.0) {
            throw new IllegalArgumentException("valueTolerance must be finite and >= 0");
        }
        if (!Double.isFinite(tangentTolerance) || tangentTolerance < 0.0) {
            throw new IllegalArgumentException("tangentTolerance must be finite and >= 0");
        }
        final List<AnimationKeyframe> sorted = sortScalarKeyframes(keyframes);
        final double startValue = evaluateSortedScalarTrack(sorted, loopStartFrame);
        final double endValue = evaluateSortedScalarTrack(sorted, loopEndFrame);
        final double valueDiff = Math.abs(endValue - startValue);
        final boolean valueContinuous = valueDiff <= valueTolerance;

        final OptionalDouble startSlope = evaluateOutgoingSlopeAt(sorted, loopStartFrame);
        final OptionalDouble endSlope = evaluateIncomingSlopeAt(sorted, loopEndFrame);
        final OptionalDouble tangentDiff;
        final boolean tangentContinuous;
        if (startSlope.isPresent() && endSlope.isPresent()) {
            final double diff = Math.abs(endSlope.getAsDouble() - startSlope.getAsDouble());
            tangentDiff = OptionalDouble.of(diff);
            tangentContinuous = diff <= tangentTolerance;
        } else {
            tangentDiff = OptionalDouble.empty();
            tangentContinuous = true;
        }
        return new LoopSeamContinuity(
                startValue, endValue, valueDiff, startSlope, endSlope, tangentDiff, valueContinuous, tangentContinuous);
    }

    /**
     * Computes a side-effect-free, EDT-independent affine retiming plan for an explicit multi-track
     * selection of keyframes, scene markers, and track user-data events.
     *
     * <p>Performs full atomic preflight validation before any host edit mode is opened: scene and
     * track bounds, track/attribute/marker locks, strict chronological collision rejection (no
     * silent frame collapse), and Bezier handle time-monotonicity verification across both interior
     * and splice-boundary segments.</p>
     *
     * @param request non-null selection retime planning snapshot
     * @return deterministic plan with planned mutations and any preflight validation issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    public static AnimationSelectionRetimePlan planSelectionRetime(final AnimationSelectionRetimePlanRequest request) {
        return AnimationSelectionRetimePlanner.plan(request);
    }

    /**
     * Computes a side-effect-free, EDT-independent offset paste plan for keyframes carrying
     * incoming Bezier segments or {@link AnimationEasingPreset} metadata.
     *
     * <p>Recomputes preset handles across new interval endpoints, enforces restricted-thirds
     * placement when enabled, or translates free Bezier handles by {@code offsetFrame}, while
     * validating scene/track duration bounds, target parameter/attribute value ranges, missing
     * parameter policy, and Bezier handle time monotonicity across splice boundaries.</p>
     *
     * @param request non-null Bezier key paste planning snapshot
     * @return deterministic paste plan with planned mutations, unmatched parameters, and any issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    public static AnimationBezierKeyPastePlan planBezierKeyPaste(final AnimationBezierKeyPastePlanRequest request) {
        return AnimationBezierKeyPastePlanner.plan(request);
    }

    /**
     * Computes a side-effect-free, EDT-independent cyclic loop phase-wrapping offset plan across
     * {@code [loopStartFrame, loopEndFrame]} with optional multi-attribute cascade offsets.
     *
     * <p>Performs full preflight validation (loop range, scene/track bounds, track/attribute locks,
     * seam closure policy, Bezier handle time monotonicity, and batch budget) before any write
     * transaction is opened. Segments crossing the cyclic wrap boundary are split analytically
     * using de Casteljau subdivision for {@link AnimationCurveType#BEZIER} and
     * {@link AnimationCurveType#SMOOTH} curves, preserving cross-seam C1 continuity and reporting
     * before/after {@link LoopSeamContinuity} metrics.</p>
     *
     * @param request non-null cyclic phase offset planning snapshot
     * @return deterministic plan with per-attribute mutations, continuity reports, and any issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    public static AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(
            final AnimationCyclicPhaseOffsetPlanRequest request) {
        return AnimationCyclicPhaseOffsetPlanner.plan(request);
    }

    private static List<AnimationKeyframe> sortScalarKeyframes(final List<AnimationKeyframe> keyframes) {
        Objects.requireNonNull(keyframes, "keyframes");
        if (keyframes.isEmpty()) {
            throw new IllegalArgumentException("keyframes must not be empty");
        }
        final List<AnimationKeyframe> copy = new ArrayList<>(keyframes.size());
        for (final AnimationKeyframe kf : keyframes) {
            Objects.requireNonNull(kf, "keyframe");
            if (kf.value().isEmpty() || !Double.isFinite(kf.value().getAsDouble())) {
                throw new IllegalArgumentException(
                        "every keyframe must carry a finite scalar value (frame=" + kf.frame() + ")");
            }
            copy.add(kf);
        }
        copy.sort(Comparator.comparingInt(AnimationKeyframe::frame));
        return copy;
    }

    private static double evaluateSortedScalarTrack(final List<AnimationKeyframe> sorted, final double frame) {
        final AnimationKeyframe first = sorted.get(0);
        if (frame <= first.frame()) {
            return first.value().orElseThrow();
        }
        final AnimationKeyframe last = sorted.get(sorted.size() - 1);
        if (frame >= last.frame()) {
            return last.value().orElseThrow();
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            final AnimationKeyframe k0 = sorted.get(i);
            final AnimationKeyframe k1 = sorted.get(i + 1);
            if (frame == k0.frame()) {
                return k0.value().orElseThrow();
            }
            if (frame == k1.frame()) {
                return k1.value().orElseThrow();
            }
            if (frame > k0.frame() && frame < k1.frame()) {
                return evaluateScalarSegment(k0, k1, frame);
            }
        }
        return last.value().orElseThrow();
    }

    private static OptionalDouble evaluateOutgoingSlopeAt(final List<AnimationKeyframe> sorted, final int frame) {
        if (sorted.size() < 2) {
            return OptionalDouble.of(0.0);
        }
        final AnimationKeyframe first = sorted.get(0);
        final AnimationKeyframe last = sorted.get(sorted.size() - 1);
        if (frame < first.frame() || frame >= last.frame()) {
            return OptionalDouble.of(0.0);
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            final AnimationKeyframe k0 = sorted.get(i);
            final AnimationKeyframe k1 = sorted.get(i + 1);
            if (frame >= k0.frame() && frame < k1.frame()) {
                return segmentSlopeAt(k0, k1, frame, true);
            }
        }
        return OptionalDouble.of(0.0);
    }

    private static OptionalDouble evaluateIncomingSlopeAt(final List<AnimationKeyframe> sorted, final int frame) {
        if (sorted.size() < 2) {
            return OptionalDouble.of(0.0);
        }
        final AnimationKeyframe first = sorted.get(0);
        final AnimationKeyframe last = sorted.get(sorted.size() - 1);
        if (frame <= first.frame() || frame > last.frame()) {
            return OptionalDouble.of(0.0);
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            final AnimationKeyframe k0 = sorted.get(i);
            final AnimationKeyframe k1 = sorted.get(i + 1);
            if (frame > k0.frame() && frame <= k1.frame()) {
                return segmentSlopeAt(k0, k1, frame, false);
            }
        }
        return OptionalDouble.of(0.0);
    }

    private static OptionalDouble segmentSlopeAt(
            final AnimationKeyframe k0, final AnimationKeyframe k1, final int frame, final boolean outgoingAtStart) {
        final int f0 = k0.frame();
        final int f1 = k1.frame();
        if (f1 <= f0) {
            return OptionalDouble.empty();
        }
        final double v0 = k0.value().orElseThrow();
        final double v1 = k1.value().orElseThrow();
        final AnimationCurveType curveType = k0.curveType().orElse(AnimationCurveType.LINEAR);
        return switch (curveType) {
            case STEP, INVERSE_STEP -> OptionalDouble.empty();
            case LINEAR -> OptionalDouble.of((v1 - v0) / ((double) f1 - (double) f0));
            case BEZIER, SMOOTH -> {
                final AnimationBezierHandle out = k0.outHandle().orElse(null);
                final AnimationBezierHandle in = k1.inHandle().orElse(null);
                if (outgoingAtStart && frame == f0) {
                    yield OptionalDouble.of(computeBoundaryOutSlope(f0, v0, f1, v1, curveType, out, in));
                }
                if (!outgoingAtStart && frame == f1) {
                    yield OptionalDouble.of(computeBoundaryInSlope(f0, v0, f1, v1, curveType, out, in));
                }
                final AnimationBezierHandlePair handles = effectiveBezierHandles(f0, v0, f1, v1, curveType, out, in);
                final double t = solveCubicBezierT(
                        f0, handles.outHandle().frame(), handles.inHandle().frame(), f1, frame);
                final double dx = evalCubicDerivative(
                        f0, handles.outHandle().frame(), handles.inHandle().frame(), f1, t);
                final double dv = evalCubicDerivative(
                        v0, handles.outHandle().value(), handles.inHandle().value(), v1, t);
                if (Math.abs(dx) <= MIN_HANDLE_FRAME_DELTA) {
                    yield OptionalDouble.of((v1 - v0) / ((double) f1 - (double) f0));
                }
                yield OptionalDouble.of(dv / dx);
            }
        };
    }

    private static double computeBoundaryOutSlope(
            final int f0,
            final double v0,
            final int f1,
            final double v1,
            final AnimationCurveType curveType,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle) {
        final AnimationBezierHandlePair handles =
                effectiveBezierHandles(f0, v0, f1, v1, curveType, outHandle, inHandle);
        final double dx = (double) handles.outHandle().frame() - (double) f0;
        if (dx <= MIN_HANDLE_FRAME_DELTA) {
            return (v1 - v0) / ((double) f1 - (double) f0);
        }
        return (handles.outHandle().value() - v0) / dx;
    }

    private static double computeBoundaryInSlope(
            final int f0,
            final double v0,
            final int f1,
            final double v1,
            final AnimationCurveType curveType,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle) {
        final AnimationBezierHandlePair handles =
                effectiveBezierHandles(f0, v0, f1, v1, curveType, outHandle, inHandle);
        final double dx = (double) f1 - (double) handles.inHandle().frame();
        if (dx <= MIN_HANDLE_FRAME_DELTA) {
            return (v1 - v0) / ((double) f1 - (double) f0);
        }
        return (v1 - handles.inHandle().value()) / dx;
    }

    static AnimationBezierHandlePair effectiveBezierHandles(
            final int startFrame,
            final double startValue,
            final int endFrame,
            final double endValue,
            final AnimationCurveType curveType,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle) {
        if (curveType == AnimationCurveType.SMOOTH && outHandle == null && inHandle == null) {
            final double dt = (double) endFrame - (double) startFrame;
            return new AnimationBezierHandlePair(
                    new AnimationBezierHandle(
                            clampFrame(startFrame + dt / 3.0, startFrame, endFrame), startValue, false),
                    new AnimationBezierHandle(
                            clampFrame(startFrame + (2.0 * dt) / 3.0, startFrame, endFrame), endValue, false));
        }
        return tidyHandles(startFrame, startValue, endFrame, endValue, outHandle, inHandle);
    }

    private static AnimationKeyframe findKeyframeAt(final List<AnimationKeyframe> sorted, final int frame) {
        for (final AnimationKeyframe kf : sorted) {
            if (kf.frame() == frame) {
                return kf;
            }
        }
        return null;
    }

    private static AnimationKeyframe findFirstKeyframeAfter(
            final List<AnimationKeyframe> sorted, final int startFrame, final int endFrame) {
        for (final AnimationKeyframe kf : sorted) {
            if (kf.frame() > startFrame && kf.frame() <= endFrame) {
                return kf;
            }
        }
        return null;
    }

    private static AnimationKeyframe findLastKeyframeBefore(
            final List<AnimationKeyframe> sorted, final int startFrame, final int endFrame) {
        for (int i = sorted.size() - 1; i >= 0; i--) {
            final AnimationKeyframe kf = sorted.get(i);
            if (kf.frame() >= startFrame && kf.frame() < endFrame) {
                return kf;
            }
        }
        return null;
    }

    private static AnimationCurveType resolveStartSegmentCurveType(
            final List<AnimationKeyframe> sorted, final AnimationKeyframe exactStart, final int loopStartFrame) {
        if (exactStart != null) {
            return exactStart.curveType().orElse(AnimationCurveType.LINEAR);
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            final AnimationKeyframe k0 = sorted.get(i);
            final AnimationKeyframe k1 = sorted.get(i + 1);
            if (loopStartFrame > k0.frame() && loopStartFrame < k1.frame()) {
                return k0.curveType().orElse(AnimationCurveType.LINEAR);
            }
        }
        return AnimationCurveType.LINEAR;
    }

    private static AnimationCurveType resolveEndSegmentCurveType(
            final List<AnimationKeyframe> sorted, final AnimationKeyframe prevBeforeEnd, final int loopEndFrame) {
        if (prevBeforeEnd != null) {
            return prevBeforeEnd.curveType().orElse(AnimationCurveType.LINEAR);
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            final AnimationKeyframe k0 = sorted.get(i);
            final AnimationKeyframe k1 = sorted.get(i + 1);
            if (loopEndFrame > k0.frame() && loopEndFrame < k1.frame()) {
                return k0.curveType().orElse(AnimationCurveType.LINEAR);
            }
        }
        return AnimationCurveType.LINEAR;
    }

    private static boolean isSmoothCurveType(final AnimationCurveType curveType) {
        return curveType == AnimationCurveType.BEZIER || curveType == AnimationCurveType.SMOOTH;
    }

    private static boolean isSteppedCurveType(final AnimationCurveType curveType) {
        return curveType == AnimationCurveType.STEP || curveType == AnimationCurveType.INVERSE_STEP;
    }

    private static double evalCubicDerivative(
            final double p0, final double p1, final double p2, final double p3, final double t) {
        final double u = 1.0 - t;
        return (3.0 * u * u * (p1 - p0)) + (6.0 * u * t * (p2 - p1)) + (3.0 * t * t * (p3 - p2));
    }

    static double solveCubicBezierT(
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
