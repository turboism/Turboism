package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Facade entry helpers for animation timeline projections.
 *
 * <p>The concrete projection types live in {@link ProjectedScene}, {@link ProjectedTrack},
 * {@link ProjectedFormAnimation}, {@link ProjectedAttribute}, and {@link TimelineProjectionValues}.</p>
 */
final class EditorTimelineProjections {

    private EditorTimelineProjections() {}

    static TimelineProjectionValues.HandleData handleData(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        return TimelineProjectionValues.handleData(core, controlPoint);
    }

    static Optional<AnimationBezierHandle> bezierHandle(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        return TimelineProjectionValues.bezierHandle(core, controlPoint);
    }

    static List<AnimationKeyframe> keyframes(
            final EditorTimelineAccessCore core, final Object attribute, final AnimationAttributeKind kind) {
        final int[] keyFrames = TimelineProjectionValues.rawIntArray(
                core.handles().trackCurve().attrKeyFrames().invoke(attribute), "Editor animation attribute keyframes");
        final Object sequence = kind == AnimationAttributeKind.FLOAT
                ? core.handles().trackCurve().attrFValueData().invoke(attribute)
                : null;
        final boolean mutableSequence = sequence != null
                && core.handles().trackCurve().mutableSequenceClass().isInstance(sequence);
        final Map<Integer, Boolean> pointCorners = kind == AnimationAttributeKind.POINT
                ? EditorTimelinePointSupport.pointCornersByFrame(
                        core, EditorTimelinePointSupport.pointSequence(core, attribute))
                : Map.of();
        final List<AnimationKeyframe> keyframes = new ArrayList<>(keyFrames.length);
        for (int frame : keyFrames) {
            keyframes.add(keyframe(core, attribute, sequence, mutableSequence, pointCorners, kind, frame));
        }
        return keyframes;
    }

    static AnimationAttributeKind attributeKind(final EditorTimelineAccessCore core, final Object attribute) {
        if (core.handles().animation().attrFClass().isInstance(attribute)) {
            return AnimationAttributeKind.FLOAT;
        }
        if (core.handles().animation().attrIClass().isInstance(attribute)) {
            return AnimationAttributeKind.INTEGER;
        }
        if (core.handles().animation().attrPtClass().isInstance(attribute)) {
            return AnimationAttributeKind.POINT;
        }
        return AnimationAttributeKind.OTHER;
    }

    private static AnimationKeyframe keyframe(
            final EditorTimelineAccessCore core,
            final Object attribute,
            final Object sequence,
            final boolean mutableSequence,
            final Map<Integer, Boolean> pointCorners,
            final AnimationAttributeKind kind,
            final int frame) {
        final Object rawValue = core.handles().trackCurve().attrValue().invoke(attribute, frame);
        final OptionalDouble value;
        final Optional<Point2> pointValue;
        if (kind == AnimationAttributeKind.POINT
                && core.handles().sceneMovie().vector2Class().isInstance(rawValue)) {
            value = OptionalDouble.empty();
            pointValue = Optional.of(new Point2(
                    core.floatValue(core.handles().sceneMovie().vector2X().invoke(rawValue), "Editor point X"),
                    core.floatValue(core.handles().sceneMovie().vector2Y().invoke(rawValue), "Editor point Y")));
        } else if (rawValue instanceof Number number) {
            value = OptionalDouble.of(number.doubleValue());
            pointValue = Optional.empty();
        } else {
            value = OptionalDouble.empty();
            pointValue = Optional.empty();
        }
        final Optional<AnimationCurveType> curveType;
        final Optional<AnimationBezierHandle> inHandle;
        final Optional<AnimationBezierHandle> outHandle;
        final Optional<Boolean> forceFixSmoothHandle;
        if (mutableSequence) {
            curveType = Optional.of(core.curveType(
                    core.handles().trackCurve().mutableSequenceCurveType().invoke(sequence, frame)));
            final Object point =
                    core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
            if (point == null) {
                inHandle = Optional.empty();
                outHandle = Optional.empty();
                forceFixSmoothHandle = Optional.empty();
            } else {
                core.requireInstance(
                        "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
                inHandle = bezierHandle(
                        core, core.handles().trackCurve().bezierPointPrev().invoke(point));
                outHandle = bezierHandle(
                        core, core.handles().trackCurve().bezierPointNext().invoke(point));
                forceFixSmoothHandle = Optional.of(core.flag(
                        core.handles()
                                .trackCurve()
                                .bezierPointForceFixSmoothHandle()
                                .invoke(point),
                        "Editor animation bezier force-fix smooth handle"));
            }
        } else {
            curveType = Optional.empty();
            inHandle = Optional.empty();
            outHandle = Optional.empty();
            forceFixSmoothHandle = Optional.empty();
        }
        final Optional<Boolean> pointCorner =
                kind == AnimationAttributeKind.POINT ? Optional.ofNullable(pointCorners.get(frame)) : Optional.empty();
        return new TimelineProjectionValues.ProjectedKeyframe(
                frame, value, pointValue, curveType, inHandle, outHandle, forceFixSmoothHandle, pointCorner);
    }
}
