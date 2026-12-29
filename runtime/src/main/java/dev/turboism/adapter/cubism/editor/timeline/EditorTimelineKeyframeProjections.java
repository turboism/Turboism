package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Package-private projection helpers for reading animation attribute kinds and keyframes.
 */
final class EditorTimelineKeyframeProjections {

    private EditorTimelineKeyframeProjections() {}

    static List<AnimationKeyframe> keyframes(
            final EditorTimelineAccessCore core, final Object attribute, final AnimationAttributeKind kind) {
        final int[] keyFrames = core.rawIntArray(
                core.handles().invoke("cubism.editor-model.attr.key-frames", attribute),
                "Editor animation attribute keyframes");
        final Object sequence = kind == AnimationAttributeKind.FLOAT
                ? core.handles().invoke("cubism.editor-model.attr-f.value-data", attribute)
                : null;
        final boolean mutableSequence =
                sequence != null && core.handles().isInstance("cubism.editor-model.mutable-sequence.class", sequence);
        final List<AnimationKeyframe> keyframes = new ArrayList<>(keyFrames.length);
        for (int frame : keyFrames) {
            keyframes.add(keyframe(core, attribute, sequence, mutableSequence, kind, frame));
        }
        return keyframes;
    }

    static AnimationAttributeKind attributeKind(final EditorTimelineAccessCore core, final Object attribute) {
        if (core.handles().isInstance("cubism.editor-model.attr-f.class", attribute)) {
            return AnimationAttributeKind.FLOAT;
        }
        if (core.handles().isInstance("cubism.editor-model.attr-i.class", attribute)) {
            return AnimationAttributeKind.INTEGER;
        }
        if (core.handles().isInstance("cubism.editor-model.attr-pt.class", attribute)) {
            return AnimationAttributeKind.POINT;
        }
        return AnimationAttributeKind.OTHER;
    }

    private static AnimationKeyframe keyframe(
            final EditorTimelineAccessCore core,
            final Object attribute,
            final Object sequence,
            final boolean mutableSequence,
            final AnimationAttributeKind kind,
            final int frame) {
        final Object rawValue = core.handles().invoke("cubism.editor-model.attr.value", attribute, frame);
        final OptionalDouble value;
        final Optional<Point2> pointValue;
        if (kind == AnimationAttributeKind.POINT
                && core.handles().isInstance("cubism.editor-model.vector2.class", rawValue)) {
            value = OptionalDouble.empty();
            pointValue = Optional.of(new Point2(
                    core.floatValue(core.handles().invoke("cubism.editor-model.vector2.x", rawValue), "Editor point X"),
                    core.floatValue(
                            core.handles().invoke("cubism.editor-model.vector2.y", rawValue), "Editor point Y")));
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
                    core.handles().invoke("cubism.editor-model.mutable-sequence.curve-type", sequence, frame)));
            final Object point = core.handles().invoke("cubism.editor-model.mutable-sequence.point", sequence, frame);
            if (point == null) {
                inHandle = Optional.empty();
                outHandle = Optional.empty();
                forceFixSmoothHandle = Optional.empty();
            } else {
                core.requireInstance(
                        "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
                inHandle = EditorTimelineProjections.bezierHandle(
                        core, core.handles().invoke("cubism.editor-model.bezier-point.prev", point));
                outHandle = EditorTimelineProjections.bezierHandle(
                        core, core.handles().invoke("cubism.editor-model.bezier-point.next", point));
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
        return new AnimationKeyframe() {
            @Override
            public int frame() {
                return frame;
            }

            @Override
            public OptionalDouble value() {
                return value;
            }

            @Override
            public Optional<Point2> pointValue() {
                return pointValue;
            }

            @Override
            public Optional<AnimationCurveType> curveType() {
                return curveType;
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
}
