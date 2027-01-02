package dev.turboism.adapter.cubism.editor.timeline.bake;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared range-scoped curve bake pipeline for MotionSync and LipSync baking.
 *
 * <p>Clears stale keyframes within {@code [bakeStart, bakeEnd]}, writes baked samples or splices
 * curve-fitted points from an isolated temporary {@code CMutableSequence}, and preserves all
 * out-of-range keyframes, exterior boundary Bezier handles, and right-boundary outgoing curve
 * types.
 */
public final class RangeScopedCurveBakeSupport {

    private RangeScopedCurveBakeSupport() {}

    /**
     * Summary of existing keyframes relative to a bake range {@code [minFrame, maxFrame]}.
     *
     * @param hasBefore whether at least one keyframe exists before {@code minFrame}
     * @param hasAfter whether at least one keyframe exists after {@code maxFrame}
     * @param preservedFrames immutable set of all keyframe indices strictly outside the bake range
     * @param inRangeExistingFrames unmodifiable set of existing keyframe indices within
     *     {@code [minFrame, maxFrame]}, or {@code null} when {@code attrKeyFrames} did not return
     *     an {@code int[]} array and callers must fall back to frame-by-frame clearing
     */
    public record OutOfRangeKeyframes(
            boolean hasBefore, boolean hasAfter, Set<Integer> preservedFrames, Set<Integer> inRangeExistingFrames) {
        /**
         * Creates a summary without sparse in-range keyframe data, forcing frame-by-frame fallback
         * during range clearing.
         *
         * @param hasBefore whether at least one keyframe exists before {@code minFrame}
         * @param hasAfter whether at least one keyframe exists after {@code maxFrame}
         * @param preservedFrames immutable set of all keyframe indices strictly outside the bake range
         */
        public OutOfRangeKeyframes(
                final boolean hasBefore, final boolean hasAfter, final Set<Integer> preservedFrames) {
            this(hasBefore, hasAfter, preservedFrames, null);
        }

        /**
         * Returns whether any keyframes exist strictly outside the bake range.
         *
         * @return {@code true} if {@link #hasBefore()} or {@link #hasAfter()} is {@code true}
         */
        public boolean hasAny() {
            return hasBefore || hasAfter;
        }
    }

    /**
     * Host-bridge seam supplied by the parent timeline package so range-scoped curve baking remains
     * decoupled from package-private members and generated call sites in {@code editor.timeline}.
     */
    public interface CurveBakeHost {
        /**
         * Reads the raw keyframe index array for {@code nativeAttr}.
         *
         * @param nativeAttr native attribute object
         * @return raw {@code int[]} array or {@code null}
         */
        Object attrKeyFrames(Object nativeAttr);

        /**
         * Returns whether {@code valueData} is a live {@code CMutableSequence} instance.
         *
         * @param valueData attribute value data object
         * @return {@code true} if {@code valueData} is a {@code CMutableSequence}
         */
        boolean isMutableSequence(Object valueData);

        /**
         * Returns whether {@code attr.removeValueAuto} is available.
         *
         * @return {@code true} if available
         */
        boolean hasAttrRemoveValueAuto();

        /**
         * Removes the keyframe at {@code frame} via {@code attr.removeValueAuto}.
         *
         * @param nativeAttr native attribute object
         * @param frame keyframe index
         */
        void attrRemoveValueAuto(Object nativeAttr, int frame);

        /**
         * Sets the keyframe value at {@code frame} via {@code attr.setValueAuto}.
         *
         * @param nativeAttr native attribute object
         * @param frame keyframe index
         * @param value keyframe value
         */
        void attrSetValueAuto(Object nativeAttr, int frame, double value);

        /**
         * Returns whether {@code CMutableSequence.removeDoubleValueAuto} is available.
         *
         * @return {@code true} if available
         */
        boolean hasMutableSequenceRemoveDoubleValueAuto();

        /**
         * Removes the keyframe at {@code frame} via {@code CMutableSequence.removeDoubleValueAuto}.
         *
         * @param sequence native {@code CMutableSequence}
         * @param frame keyframe index
         */
        void mutableSequenceRemoveDoubleValueAuto(Object sequence, int frame);

        /**
         * Returns whether {@code CMutableSequence.setDoubleValueAuto} is available.
         *
         * @return {@code true} if available
         */
        boolean hasMutableSequenceSetDoubleValueAuto();

        /**
         * Sets the keyframe value at {@code frame} via {@code CMutableSequence.setDoubleValueAuto}.
         *
         * @param sequence native {@code CMutableSequence}
         * @param frame keyframe index
         * @param value keyframe value
         */
        void mutableSequenceSetDoubleValueAuto(Object sequence, int frame, double value);

        /**
         * Returns whether {@code CMutableSequence.clear} is available.
         *
         * @return {@code true} if available
         */
        boolean hasMutableSequenceClear();

        /**
         * Clears all keyframes on {@code sequence}.
         *
         * @param sequence native {@code CMutableSequence}
         */
        void mutableSequenceClear(Object sequence);

        /**
         * Returns whether {@code CMutableSequence.forceUpdate} is available.
         *
         * @return {@code true} if available
         */
        boolean hasMutableSequenceForceUpdate();

        /**
         * Invokes {@code CMutableSequence.forceUpdate} on {@code sequence}.
         *
         * @param sequence native {@code CMutableSequence}
         */
        void mutableSequenceForceUpdate(Object sequence);

        /**
         * Reads the {@code CMutableSequence.Companion} singleton if available.
         *
         * @return companion instance or {@code null}
         */
        Object readMutableSequenceCompanion();

        /**
         * Returns whether {@code CMutableSequence.Companion.optimizeCurve} is available.
         *
         * @return {@code true} if available
         */
        boolean hasMutableSequenceOptimizeCurve();

        /**
         * Invokes {@code CMutableSequence.Companion.optimizeCurve} on {@code sequence}.
         *
         * @param companion {@code CMutableSequence.Companion} instance
         * @param sequence native {@code CMutableSequence}
         */
        void mutableSequenceOptimizeCurve(Object companion, Object sequence);

        /**
         * Returns whether outgoing curve type get/set call sites are available.
         *
         * @return {@code true} if available
         */
        boolean hasOutgoingCurveTypeHandles();

        /**
         * Reads the outgoing curve type at {@code frame}.
         *
         * @param sequence native {@code CMutableSequence}
         * @param frame keyframe index
         * @return native curve type or {@code null}
         */
        Object mutableSequenceCurveType(Object sequence, int frame);

        /**
         * Sets the outgoing curve type at {@code frame}.
         *
         * @param sequence native {@code CMutableSequence}
         * @param frame keyframe index
         * @param curveType native curve type
         */
        void mutableSequenceSetCurveType(Object sequence, int frame, Object curveType);

        /**
         * Returns whether {@code CMutableSequence.getPoint} is available.
         *
         * @return {@code true} if available
         */
        boolean hasMutableSequencePoint();

        /**
         * Reads the Bezier point at {@code frame}.
         *
         * @param sequence native {@code CMutableSequence}
         * @param frame keyframe index
         * @return native Bezier point or {@code null}
         */
        Object mutableSequencePoint(Object sequence, int frame);

        /**
         * Returns whether all Bezier boundary handle snapshot/restore call sites are available.
         *
         * @return {@code true} if available
         */
        boolean hasBoundaryHandleHandles();

        /**
         * Returns whether all temporary sequence creation and point splicing call sites are
         * available.
         *
         * @return {@code true} if available
         */
        boolean hasPartialRangeSpliceHandles();

        /**
         * Constructs an isolated temporary {@code CMutableSequence}.
         *
         * @param nativeAttr owning native attribute
         * @param baseValue initial default value
         * @return temporary {@code CMutableSequence}
         */
        Object createMutableSequence(Object nativeAttr, double baseValue);

        /**
         * Reads all points on {@code sequence}.
         *
         * @param sequence native {@code CMutableSequence}
         * @return raw points array or {@code null}
         */
        Object mutableSequencePoints(Object sequence);

        /**
         * Reads the integer frame position of a Bezier point.
         *
         * @param point native Bezier point
         * @return frame index
         */
        int bezierPointPos(Object point);

        /**
         * Reads the double value of a Bezier point.
         *
         * @param point native Bezier point
         * @return keyframe value
         */
        double bezierPointValue(Object point);

        /**
         * Reads the incoming Bezier control point handle.
         *
         * @param point native Bezier point
         * @return incoming control point or {@code null}
         */
        Object bezierPointPrev(Object point);

        /**
         * Reads the outgoing Bezier control point handle.
         *
         * @param point native Bezier point
         * @return outgoing control point or {@code null}
         */
        Object bezierPointNext(Object point);

        /**
         * Reads a Bezier control point's frame position.
         *
         * @param ctrlPoint native control point
         * @return handle frame position
         */
        float bezierCtrlPointPos(Object ctrlPoint);

        /**
         * Reads a Bezier control point's value.
         *
         * @param ctrlPoint native control point
         * @return handle value
         */
        double bezierCtrlPointValue(Object ctrlPoint);

        /**
         * Reads a Bezier control point's corner flag.
         *
         * @param ctrlPoint native control point
         * @return corner flag
         */
        boolean bezierCtrlPointCorner(Object ctrlPoint);

        /**
         * Writes a Bezier control point's frame position, value, and corner flag.
         *
         * @param ctrlPoint native control point
         * @param pos handle frame position
         * @param value handle value
         * @param corner handle corner flag
         */
        void writeBezierCtrlPoint(Object ctrlPoint, float pos, double value, boolean corner);
    }

    /**
     * Inspects existing keyframes on {@code nativeAttr} and classifies those strictly outside and
     * inside {@code [minFrame, maxFrame]}.
     *
     * @param host host-bridge seam
     * @param nativeAttr native attribute object
     * @param minFrame inclusive start frame of the bake range
     * @param maxFrame inclusive end frame of the bake range
     * @return summary of out-of-range and in-range existing keyframes
     */
    public static OutOfRangeKeyframes inspectOutOfRangeKeyframesOnEdt(
            final CurveBakeHost host, final Object nativeAttr, final int minFrame, final int maxFrame) {
        boolean hasBefore = false;
        boolean hasAfter = false;
        final Set<Integer> preserved = new LinkedHashSet<>();
        final Set<Integer> inRange;
        final Object rawExistingFrames = host.attrKeyFrames(nativeAttr);
        if (rawExistingFrames instanceof int[] existingFrames) {
            final Set<Integer> collectedInRange = new LinkedHashSet<>();
            for (final int frame : existingFrames) {
                if (frame < minFrame) {
                    hasBefore = true;
                    preserved.add(frame);
                } else if (frame > maxFrame) {
                    hasAfter = true;
                    preserved.add(frame);
                } else {
                    collectedInRange.add(frame);
                }
            }
            inRange = Collections.unmodifiableSet(collectedInRange);
        } else {
            inRange = null;
        }
        return new OutOfRangeKeyframes(hasBefore, hasAfter, Set.copyOf(preserved), inRange);
    }

    /**
     * Applies baked keyframes strictly within {@code [bakeStart, bakeEnd]}, preserving out-of-range
     * keyframes, exterior boundary Bezier handles, and right-boundary outgoing curve types.
     *
     * @param host host-bridge seam
     * @param nativeAttr target native attribute
     * @param valueData attribute's {@code CMutableSequence} or {@code null}
     * @param bakeStart inclusive start frame of the bake range
     * @param bakeEnd inclusive end frame of the bake range
     * @param bakedKeyframes ordered map of baked frame indices to values
     * @param fitCurve whether to run native Bezier curve optimization
     * @param seqCompanion optional pre-resolved {@code CMutableSequence.Companion}
     * @param outOfRange pre-inspected keyframe summary for {@code [bakeStart, bakeEnd]}, or
     *     {@code null} to assume no out-of-range keyframes and fall back to frame-by-frame clearing
     */
    public static void applyRangeScopedBakedCurveOnEdt(
            final CurveBakeHost host,
            final Object nativeAttr,
            final Object valueData,
            final int bakeStart,
            final int bakeEnd,
            final Map<Integer, Double> bakedKeyframes,
            final boolean fitCurve,
            final Object seqCompanion,
            final OutOfRangeKeyframes outOfRange) {
        final boolean hasOutOfRangeBefore = outOfRange != null && outOfRange.hasBefore();
        final boolean hasOutOfRangeAfter = outOfRange != null && outOfRange.hasAfter();
        final Set<Integer> inRangeExistingFrames = outOfRange != null ? outOfRange.inRangeExistingFrames() : null;
        if (!host.isMutableSequence(valueData)) {
            applyRangeScopedAttrFallbackOnEdt(
                    host, nativeAttr, bakeStart, bakeEnd, bakedKeyframes, inRangeExistingFrames);
            return;
        }
        if (!fitCurve) {
            applyRangeScopedRawSequenceOnEdt(
                    host,
                    nativeAttr,
                    valueData,
                    bakeStart,
                    bakeEnd,
                    bakedKeyframes,
                    hasOutOfRangeBefore,
                    hasOutOfRangeAfter,
                    inRangeExistingFrames);
            return;
        }
        final Object companion = seqCompanion != null ? seqCompanion : host.readMutableSequenceCompanion();
        if (companion == null || !host.hasMutableSequenceOptimizeCurve()) {
            applyRangeScopedRawSequenceOnEdt(
                    host,
                    nativeAttr,
                    valueData,
                    bakeStart,
                    bakeEnd,
                    bakedKeyframes,
                    hasOutOfRangeBefore,
                    hasOutOfRangeAfter,
                    inRangeExistingFrames);
            return;
        }
        if (hasOutOfRangeBefore || hasOutOfRangeAfter) {
            if (!host.hasPartialRangeSpliceHandles()) {
                applyRangeScopedRawSequenceOnEdt(
                        host,
                        nativeAttr,
                        valueData,
                        bakeStart,
                        bakeEnd,
                        bakedKeyframes,
                        hasOutOfRangeBefore,
                        hasOutOfRangeAfter,
                        inRangeExistingFrames);
                return;
            }
            final BoundaryHandleSnapshot startPrevSnapshot =
                    hasOutOfRangeBefore ? snapshotBezierHandleOnEdt(host, valueData, bakeStart, true) : null;
            final BoundaryHandleSnapshot endNextSnapshot =
                    hasOutOfRangeAfter ? snapshotBezierHandleOnEdt(host, valueData, bakeEnd, false) : null;
            final Object endOutgoingCurveType =
                    hasOutOfRangeAfter ? host.mutableSequenceCurveType(valueData, bakeEnd) : null;
            clearSequenceRangeOnEdt(host, nativeAttr, valueData, bakeStart, bakeEnd, inRangeExistingFrames);
            optimizeAndSplicePartialRangeOnEdt(
                    host,
                    nativeAttr,
                    valueData,
                    bakeStart,
                    bakeEnd,
                    bakedKeyframes,
                    companion,
                    hasOutOfRangeBefore,
                    hasOutOfRangeAfter);
            if (startPrevSnapshot != null) {
                restoreBezierHandleOnEdt(host, valueData, bakeStart, true, startPrevSnapshot);
            }
            if (endNextSnapshot != null) {
                restoreBezierHandleOnEdt(host, valueData, bakeEnd, false, endNextSnapshot);
            }
            if (endOutgoingCurveType != null && host.mutableSequencePoint(valueData, bakeEnd) != null) {
                host.mutableSequenceSetCurveType(valueData, bakeEnd, endOutgoingCurveType);
            }
            if (host.hasMutableSequenceForceUpdate()) {
                host.mutableSequenceForceUpdate(valueData);
            }
            return;
        }
        if (host.hasMutableSequenceClear()) {
            host.mutableSequenceClear(valueData);
        } else {
            clearSequenceRangeOnEdt(host, nativeAttr, valueData, bakeStart, bakeEnd, inRangeExistingFrames);
        }
        writeSequenceKeyframesOnEdt(host, nativeAttr, valueData, bakedKeyframes);
        host.mutableSequenceOptimizeCurve(companion, valueData);
        if (host.hasMutableSequenceForceUpdate()) {
            host.mutableSequenceForceUpdate(valueData);
        }
    }

    private static void applyRangeScopedAttrFallbackOnEdt(
            final CurveBakeHost host,
            final Object nativeAttr,
            final int bakeStart,
            final int bakeEnd,
            final Map<Integer, Double> bakedKeyframes,
            final Set<Integer> inRangeExistingFrames) {
        if (host.hasAttrRemoveValueAuto()) {
            if (inRangeExistingFrames != null) {
                for (final int frame : inRangeExistingFrames) {
                    if (frame >= bakeStart && frame <= bakeEnd) {
                        host.attrRemoveValueAuto(nativeAttr, frame);
                    }
                }
            } else {
                for (int frame = bakeStart; frame <= bakeEnd; frame++) {
                    host.attrRemoveValueAuto(nativeAttr, frame);
                }
            }
        }
        for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
            host.attrSetValueAuto(nativeAttr, entry.getKey(), entry.getValue());
        }
    }

    private static void applyRangeScopedRawSequenceOnEdt(
            final CurveBakeHost host,
            final Object nativeAttr,
            final Object valueData,
            final int bakeStart,
            final int bakeEnd,
            final Map<Integer, Double> bakedKeyframes,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter,
            final Set<Integer> inRangeExistingFrames) {
        final boolean canPreserveBoundaryHandles = host.hasBoundaryHandleHandles();
        final boolean canPreserveOutgoingCurveType = host.hasOutgoingCurveTypeHandles();
        final BoundaryHandleSnapshot startPrevSnapshot = hasOutOfRangeBefore && canPreserveBoundaryHandles
                ? snapshotBezierHandleOnEdt(host, valueData, bakeStart, true)
                : null;
        final BoundaryHandleSnapshot endNextSnapshot = hasOutOfRangeAfter && canPreserveBoundaryHandles
                ? snapshotBezierHandleOnEdt(host, valueData, bakeEnd, false)
                : null;
        final Object endOutgoingCurveType = hasOutOfRangeAfter && canPreserveOutgoingCurveType
                ? host.mutableSequenceCurveType(valueData, bakeEnd)
                : null;
        clearSequenceRangeOnEdt(host, nativeAttr, valueData, bakeStart, bakeEnd, inRangeExistingFrames);
        writeSequenceKeyframesOnEdt(host, nativeAttr, valueData, bakedKeyframes);
        if (startPrevSnapshot != null) {
            restoreBezierHandleOnEdt(host, valueData, bakeStart, true, startPrevSnapshot);
        }
        if (endNextSnapshot != null) {
            restoreBezierHandleOnEdt(host, valueData, bakeEnd, false, endNextSnapshot);
        }
        if (endOutgoingCurveType != null
                && (!host.hasMutableSequencePoint() || host.mutableSequencePoint(valueData, bakeEnd) != null)) {
            host.mutableSequenceSetCurveType(valueData, bakeEnd, endOutgoingCurveType);
        }
        if (host.hasMutableSequenceForceUpdate()) {
            host.mutableSequenceForceUpdate(valueData);
        }
    }

    private static void clearSequenceRangeOnEdt(
            final CurveBakeHost host,
            final Object nativeAttr,
            final Object valueData,
            final int bakeStart,
            final int bakeEnd,
            final Set<Integer> inRangeExistingFrames) {
        if (host.hasMutableSequenceRemoveDoubleValueAuto()) {
            if (inRangeExistingFrames != null) {
                for (final int frame : inRangeExistingFrames) {
                    if (frame >= bakeStart && frame <= bakeEnd) {
                        host.mutableSequenceRemoveDoubleValueAuto(valueData, frame);
                    }
                }
            } else {
                for (int frame = bakeStart; frame <= bakeEnd; frame++) {
                    host.mutableSequenceRemoveDoubleValueAuto(valueData, frame);
                }
            }
        } else if (host.hasAttrRemoveValueAuto()) {
            if (inRangeExistingFrames != null) {
                for (final int frame : inRangeExistingFrames) {
                    if (frame >= bakeStart && frame <= bakeEnd) {
                        host.attrRemoveValueAuto(nativeAttr, frame);
                    }
                }
            } else {
                for (int frame = bakeStart; frame <= bakeEnd; frame++) {
                    host.attrRemoveValueAuto(nativeAttr, frame);
                }
            }
        }
    }

    private static void writeSequenceKeyframesOnEdt(
            final CurveBakeHost host,
            final Object nativeAttr,
            final Object valueData,
            final Map<Integer, Double> bakedKeyframes) {
        if (host.hasMutableSequenceSetDoubleValueAuto()) {
            for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
                host.mutableSequenceSetDoubleValueAuto(valueData, entry.getKey(), entry.getValue());
            }
        } else {
            for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
                host.attrSetValueAuto(nativeAttr, entry.getKey(), entry.getValue());
            }
        }
    }

    private static void optimizeAndSplicePartialRangeOnEdt(
            final CurveBakeHost host,
            final Object nativeAttr,
            final Object targetSequence,
            final int fromFrame,
            final int toFrame,
            final Map<Integer, Double> bakedKeyframes,
            final Object seqCompanion,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter) {
        final double baseValue = bakedKeyframes.isEmpty()
                ? 0.0
                : bakedKeyframes.values().iterator().next();
        final Object tempSequence = host.createMutableSequence(nativeAttr, baseValue);
        for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
            host.mutableSequenceSetDoubleValueAuto(tempSequence, entry.getKey(), entry.getValue());
        }
        host.mutableSequenceOptimizeCurve(seqCompanion, tempSequence);
        final Object rawPoints = host.mutableSequencePoints(tempSequence);
        if (rawPoints instanceof Object[] optimizedPoints && optimizedPoints.length > 0) {
            final List<SplicedBezierPoint> splicedPoints = new ArrayList<>(optimizedPoints.length);
            for (final Object point : optimizedPoints) {
                if (point == null) {
                    continue;
                }
                final int frame = host.bezierPointPos(point);
                if (frame < fromFrame || frame > toFrame) {
                    continue;
                }
                final double value = host.bezierPointValue(point);
                host.mutableSequenceSetDoubleValueAuto(targetSequence, frame, value);
                if (frame < toFrame) {
                    final Object curveType = host.mutableSequenceCurveType(tempSequence, frame);
                    if (curveType != null) {
                        host.mutableSequenceSetCurveType(targetSequence, frame, curveType);
                    }
                }
                splicedPoints.add(new SplicedBezierPoint(frame, point));
            }
            for (final SplicedBezierPoint spliced : splicedPoints) {
                final Object targetPoint = host.mutableSequencePoint(targetSequence, spliced.frame());
                if (targetPoint == null) {
                    continue;
                }
                final boolean copyPrev = !(spliced.frame() == fromFrame && hasOutOfRangeBefore);
                final boolean copyNext = !(spliced.frame() == toFrame && hasOutOfRangeAfter);
                if (copyPrev) {
                    copyBezierHandleOnEdt(
                            host, host.bezierPointPrev(spliced.sourcePoint()), host.bezierPointPrev(targetPoint));
                }
                if (copyNext) {
                    copyBezierHandleOnEdt(
                            host, host.bezierPointNext(spliced.sourcePoint()), host.bezierPointNext(targetPoint));
                }
            }
        } else {
            for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
                host.mutableSequenceSetDoubleValueAuto(targetSequence, entry.getKey(), entry.getValue());
            }
        }
    }

    private static BoundaryHandleSnapshot snapshotBezierHandleOnEdt(
            final CurveBakeHost host, final Object sequence, final int frame, final boolean prev) {
        final Object point = host.mutableSequencePoint(sequence, frame);
        if (point == null) {
            return null;
        }
        final Object ctrlPoint = prev ? host.bezierPointPrev(point) : host.bezierPointNext(point);
        if (ctrlPoint == null) {
            return null;
        }
        return new BoundaryHandleSnapshot(
                host.bezierCtrlPointPos(ctrlPoint),
                host.bezierCtrlPointValue(ctrlPoint),
                host.bezierCtrlPointCorner(ctrlPoint));
    }

    private static void restoreBezierHandleOnEdt(
            final CurveBakeHost host,
            final Object sequence,
            final int frame,
            final boolean prev,
            final BoundaryHandleSnapshot snapshot) {
        final Object point = host.mutableSequencePoint(sequence, frame);
        if (point == null) {
            return;
        }
        final Object ctrlPoint = prev ? host.bezierPointPrev(point) : host.bezierPointNext(point);
        if (ctrlPoint == null) {
            return;
        }
        host.writeBezierCtrlPoint(ctrlPoint, snapshot.pos(), snapshot.value(), snapshot.corner());
    }

    private static void copyBezierHandleOnEdt(
            final CurveBakeHost host, final Object sourceCtrlPoint, final Object targetCtrlPoint) {
        if (sourceCtrlPoint == null || targetCtrlPoint == null) {
            return;
        }
        host.writeBezierCtrlPoint(
                targetCtrlPoint,
                host.bezierCtrlPointPos(sourceCtrlPoint),
                host.bezierCtrlPointValue(sourceCtrlPoint),
                host.bezierCtrlPointCorner(sourceCtrlPoint));
    }

    private record BoundaryHandleSnapshot(float pos, double value, boolean corner) {}

    private record SplicedBezierPoint(int frame, Object sourcePoint) {}
}
