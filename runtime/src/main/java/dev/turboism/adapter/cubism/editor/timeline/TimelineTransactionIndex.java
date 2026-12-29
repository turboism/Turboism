package dev.turboism.adapter.cubism.editor.timeline;

import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Single-EDT-transaction-scoped local index for live attribute keyframe sets and point-sequence
 * ({@code CXY_TNSSequence} / {@code CPtTNS}) frame lookups.
 *
 * <p>Instances MUST stay strictly local to a single synchronous EDT transaction stack frame and
 * must never be retained across transactions or events.
 */
final class TimelineTransactionIndex {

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
