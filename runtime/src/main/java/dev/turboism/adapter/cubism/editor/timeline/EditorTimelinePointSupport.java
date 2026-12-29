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

    static Map<Integer, Boolean> pointCornersByFrame(final EditorTimelineAccessCore core, final Object sequence) {
        if (sequence == null) {
            return Map.of();
        }
        final List<?> points = core.list(
                core.handles().pointCurve().xyTnsSequencePoints().invoke(sequence), "Editor animation point keyframes");
        final Map<Integer, Boolean> corners = new HashMap<>(points.size());
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            core.requireInstance(
                    "cubism.editor-model.pt-tns.class", point, "Editor animation point keyframe is invalid.");
            final int pos = core.intValue(
                    core.handles().pointCurve().ptTnsPos().invoke(point), "Editor animation point keyframe frame");
            final boolean corner = core.flag(
                    core.handles().pointCurve().ptTnsCorner().invoke(point), "Editor animation point keyframe corner");
            corners.put(pos, corner);
        }
        return corners;
    }
}
