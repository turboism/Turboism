package dev.turboism.adapter.cubism.editor.timeline;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Helpers for reading and looking up 2D point-sequence ({@code CXY_TNSSequence} / {@code CPtTNS}) keyframes. */
final class EditorTimelinePointSupport {

    private EditorTimelinePointSupport() {}

    static Object pointSequence(final EditorTimelineAccessCore core, final Object attribute) {
        final Object sequence = core.handles().pointCurve().attrPtValueData().invoke(attribute);
        return sequence != null
                        && core.handles().pointCurve().xyTnsSequenceClass().isInstance(sequence)
                ? sequence
                : null;
    }

    static Object findPointTns(final EditorTimelineAccessCore core, final Object sequence, final int frame) {
        for (final Object point : core.list(
                core.handles().pointCurve().xyTnsSequencePoints().invoke(sequence),
                "Editor animation point keyframes")) {
            if (point == null) {
                continue;
            }
            core.requireInstance(
                    "cubism.editor-model.pt-tns.class", point, "Editor animation point keyframe is invalid.");
            if (core.intValue(
                            core.handles().pointCurve().ptTnsPos().invoke(point),
                            "Editor animation point keyframe frame")
                    == frame) {
                return point;
            }
        }
        return null;
    }

    static Map<Integer, Object> pointTnsByFrame(final EditorTimelineAccessCore core, final Object sequence) {
        if (sequence == null) {
            return Map.of();
        }
        final List<?> points = core.list(
                core.handles().pointCurve().xyTnsSequencePoints().invoke(sequence), "Editor animation point keyframes");
        final Map<Integer, Object> byFrame = new HashMap<>(points.size());
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            core.requireInstance(
                    "cubism.editor-model.pt-tns.class", point, "Editor animation point keyframe is invalid.");
            final int pos = core.intValue(
                    core.handles().pointCurve().ptTnsPos().invoke(point), "Editor animation point keyframe frame");
            byFrame.putIfAbsent(pos, point);
        }
        return byFrame;
    }

    static boolean matchesPointCorner(
            final EditorTimelineAccessCore core,
            final Map<Integer, Object> pointTnsByFrame,
            final int frame,
            final boolean expected) {
        final Object point = pointTnsByFrame.get(frame);
        if (point == null) {
            return false;
        }
        return core.flag(
                        core.handles().pointCurve().ptTnsCorner().invoke(point),
                        "Editor animation point keyframe corner")
                == expected;
    }

    static Map<Integer, Boolean> pointCornersByFrame(final EditorTimelineAccessCore core, final Object sequence) {
        if (sequence == null) {
            return Map.of();
        }
        return pointCornersByFrame(core, pointTnsByFrame(core, sequence));
    }

    static Map<Integer, Boolean> pointCornersByFrame(
            final EditorTimelineAccessCore core, final Map<Integer, Object> pointTnsByFrame) {
        if (pointTnsByFrame.isEmpty()) {
            return Map.of();
        }
        final Map<Integer, Boolean> corners = new HashMap<>(pointTnsByFrame.size());
        for (final Map.Entry<Integer, Object> entry : pointTnsByFrame.entrySet()) {
            final boolean corner = core.flag(
                    core.handles().pointCurve().ptTnsCorner().invoke(entry.getValue()),
                    "Editor animation point keyframe corner");
            corners.put(entry.getKey(), corner);
        }
        return corners;
    }
}
