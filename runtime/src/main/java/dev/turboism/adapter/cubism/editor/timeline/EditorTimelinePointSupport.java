package dev.turboism.adapter.cubism.editor.timeline;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /**
     * Single-EDT-transaction-scoped local index for live attribute keyframe sets and point-sequence
     * ({@code CXY_TNSSequence} / {@code CPtTNS}) frame lookups.
     *
     * <p>Instances MUST stay strictly local to a single synchronous EDT transaction stack frame and must never be
     * retained across transactions or events.
     */
    static final class TimelineTransactionIndex {

        private final EditorTimelineAccessCore core;
        private final Map<Object, Set<Integer>> liveFramesByAttr = new IdentityHashMap<>();
        private final Map<Object, Map<Integer, Object>> pointTnsBySequence = new IdentityHashMap<>();

        TimelineTransactionIndex(final EditorTimelineAccessCore core) {
            this.core = core;
        }

        Set<Integer> liveFrames(final Object nativeAttr) {
            return liveFramesByAttr.computeIfAbsent(nativeAttr, attr -> new HashSet<>(core.keyframeFrames(attr)));
        }

        void seedLiveFrames(final Object nativeAttr, final Collection<Integer> frames) {
            liveFramesByAttr.put(nativeAttr, new HashSet<>(frames));
        }

        boolean containsFrame(final Object nativeAttr, final int frame) {
            return liveFrames(nativeAttr).contains(frame);
        }

        void recordFrameAdded(final Object nativeAttr, final int frame) {
            final Set<Integer> frames = liveFramesByAttr.get(nativeAttr);
            if (frames != null) {
                frames.add(frame);
            }
        }

        void recordFrameRemoved(final Object nativeAttr, final int frame) {
            final Set<Integer> frames = liveFramesByAttr.get(nativeAttr);
            if (frames != null) {
                frames.remove(frame);
            }
        }

        Map<Integer, Object> pointTnsByFrame(final Object pointSequence) {
            if (pointSequence == null) {
                return Map.of();
            }
            return pointTnsBySequence.computeIfAbsent(
                    pointSequence, seq -> EditorTimelinePointSupport.pointTnsByFrame(core, seq));
        }

        Object findPointTns(final Object pointSequence, final int frame) {
            return pointTnsByFrame(pointSequence).get(frame);
        }

        void invalidatePointSequence(final Object pointSequence) {
            if (pointSequence != null) {
                pointTnsBySequence.remove(pointSequence);
            }
        }
    }
}
