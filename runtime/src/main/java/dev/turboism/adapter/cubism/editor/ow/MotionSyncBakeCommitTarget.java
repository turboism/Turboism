package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Internal runtime commit target implemented by projected animation tracks so MotionSync baking can
 * atomically synchronize track/scene/work-area bounds and run native curve fitting or linear
 * simplification inside a single {@code ACEditMode} Undo transaction.
 */
public interface MotionSyncBakeCommitTarget {

    /**
     * Commits baked MotionSync keyframes into the target animation track using native Cubism Editor
     * curve post-processing and track/scene/work-area bounds synchronization.
     *
     * @param parameterKeyframes baked frame-to-value maps keyed by parameter ID
     * @param startFrame starting frame index of the baked audio
     * @param frameCount total baked frame count
     * @param options MotionSync bake options ({@code makingCurve}, {@code adjustTrackLength}, etc.)
     * @return number of persisted keyframes in the baked range across all written parameter tracks
     */
    int commitMotionSyncBake(
            Map<ParameterId, Map<Integer, Double>> parameterKeyframes,
            int startFrame,
            int frameCount,
            MotionSyncSettings.BakeOptions options);

    /**
     * Writes baked MotionSync keyframes to a {@link MotionSyncBakeCommitTarget} when supported,
     * falling back to {@link AnimationTrack#setParameterKeyframes} for generic track implementations.
     *
     * @param track target animation track
     * @param keyframesByParam baked keyframes keyed by parameter ID
     * @param startFrame starting frame index
     * @param frameCount total frame count
     * @param options bake write options
     * @return number of keyframes written
     */
    static int writeToTrack(
            final AnimationTrack track,
            final Map<ParameterId, List<MotionSyncSettings.BakedKeyframe>> keyframesByParam,
            final int startFrame,
            final int frameCount,
            final MotionSyncSettings.BakeOptions options) {
        final Map<ParameterId, Map<Integer, Double>> batchKeyframes = new LinkedHashMap<>(keyframesByParam.size());
        for (final Map.Entry<ParameterId, List<MotionSyncSettings.BakedKeyframe>> entry : keyframesByParam.entrySet()) {
            final List<MotionSyncSettings.BakedKeyframe> list = entry.getValue();
            if (list.isEmpty()) {
                continue;
            }
            final Map<Integer, Double> frameMap = new LinkedHashMap<>(list.size());
            for (final MotionSyncSettings.BakedKeyframe kf : list) {
                frameMap.put(kf.frame(), (double) kf.value());
            }
            batchKeyframes.put(entry.getKey(), frameMap);
        }

        if (track instanceof MotionSyncBakeCommitTarget nativeTarget) {
            return nativeTarget.commitMotionSyncBake(batchKeyframes, startFrame, frameCount, options);
        }

        OptionalInt updatedDuration = OptionalInt.empty();
        if (options.adjustTrackLength()) {
            final int currentStart = track.startFrame();
            final int currentDuration = track.durationFrames();
            final int currentEnd = currentStart + currentDuration;
            final int requiredEnd = startFrame + frameCount;
            final int targetStart = Math.min(currentStart, startFrame);
            final int targetEnd = Math.max(currentEnd, requiredEnd);
            if (targetStart < currentStart) {
                track.setStartFrame(targetStart);
            }
            final int targetDuration = targetEnd - targetStart;
            if (targetDuration > 0 && targetDuration != currentDuration) {
                updatedDuration = OptionalInt.of(targetDuration);
            }
        }

        return track.setParameterKeyframes(batchKeyframes, updatedDuration);
    }
}
