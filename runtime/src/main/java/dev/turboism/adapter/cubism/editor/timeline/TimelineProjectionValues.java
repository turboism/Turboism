package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.Optional;
import java.util.OptionalDouble;

/** Value records and Bezier handle projection helpers shared across timeline projections. */
final class TimelineProjectionValues {

    private TimelineProjectionValues() {}

    static HandleData handleData(final EditorTimelineAccessCore core, final Object controlPoint) {
        if (controlPoint == null) {
            return null;
        }
        core.requireInstance(
                "cubism.editor-model.bezier-ctrl-point.class",
                controlPoint,
                "Editor animation bezier control point is invalid.");
        return new HandleData(
                core.floatValue(
                        core.handles().trackCurve().bezierCtrlPointPos().invoke(controlPoint),
                        "Editor animation bezier handle frame"),
                core.doubleValue(
                        core.handles().trackCurve().bezierCtrlPointValue().invoke(controlPoint),
                        "Editor animation bezier handle value"),
                core.flag(
                        core.handles().trackCurve().bezierCtrlPointCorner().invoke(controlPoint),
                        "Editor animation bezier handle corner flag"));
    }

    static Optional<AnimationBezierHandle> bezierHandle(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        final HandleData handle = handleData(core, controlPoint);
        return handle == null
                ? Optional.empty()
                : Optional.of(new AnimationBezierHandle(handle.frame(), handle.value(), handle.corner()));
    }

    interface KeyframeRemap {
        KeyData apply(KeyData key, int newFrame);
    }

    /** Live keyframe snapshot used by move/copy transforms. */
    record KeyData(
            int frame,
            double value,
            float pointX,
            float pointY,
            AnimationCurveType curveType,
            HandleData inHandle,
            HandleData outHandle,
            Boolean forceFixSmoothHandle,
            Boolean pointCorner) {
        boolean hasHandles() {
            return inHandle != null || outHandle != null;
        }

        boolean hasBezierState() {
            return hasHandles() || forceFixSmoothHandle != null;
        }

        boolean hasPointCorner() {
            return pointCorner != null;
        }

        /** Translates the key and its handles by the same frame delta. */
        KeyData shiftedTo(final int newFrame) {
            final double delta = newFrame - (double) frame;
            return new KeyData(
                    newFrame,
                    value,
                    pointX,
                    pointY,
                    curveType,
                    inHandle == null ? null : inHandle.shifted(delta),
                    outHandle == null ? null : outHandle.shifted(delta),
                    forceFixSmoothHandle,
                    pointCorner);
        }

        /** Scales the key position and its handle times around the origin. */
        KeyData scaledTo(final int newFrame, final int originFrame, final double factor) {
            return new KeyData(
                    newFrame,
                    value,
                    pointX,
                    pointY,
                    curveType,
                    inHandle == null ? null : inHandle.scaled(originFrame, factor),
                    outHandle == null ? null : outHandle.scaled(originFrame, factor),
                    forceFixSmoothHandle,
                    pointCorner);
        }
    }

    /** Stored bezier handle pair, smooth-handle lock, and point corner flag used by template capture/decode. */
    record TemplateBezierState(
            HandleData inHandle, HandleData outHandle, Boolean forceFixSmoothHandle, Boolean pointCorner) {}

    /** Buffered sample captured during phase 1 of {@code bakeEvaluatedOnEdt}. */
    record BakedSample(int frame, double value) {}

    /** Projected immutable {@link AnimationKeyframe} view returned by timeline read access. */
    record ProjectedKeyframe(
            int frame,
            OptionalDouble value,
            Optional<Point2> pointValue,
            Optional<AnimationCurveType> curveType,
            Optional<AnimationBezierHandle> inHandle,
            Optional<AnimationBezierHandle> outHandle,
            Optional<Boolean> forceFixSmoothHandle,
            Optional<Boolean> pointCorner)
            implements AnimationKeyframe {}

    /** Stored bezier control point values used to rebuild handles. */
    record HandleData(float frame, double value, boolean corner) {
        HandleData shifted(final double delta) {
            return new HandleData((float) (frame + delta), value, corner);
        }

        HandleData scaled(final int originFrame, final double factor) {
            return new HandleData((float) (originFrame + ((double) frame - originFrame) * factor), value, corner);
        }
    }
}
