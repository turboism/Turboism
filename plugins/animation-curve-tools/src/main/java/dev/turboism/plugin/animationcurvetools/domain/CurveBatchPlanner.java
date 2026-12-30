package dev.turboism.plugin.animationcurvetools.domain;

import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure side-effect-free planner for {@link AnimationKeyframeBatchOperation.ApplyEasingPreset},
 * {@link AnimationKeyframeBatchOperation.TidyHandles}, and
 * {@link AnimationKeyframeBatchOperation.ApplyFrameStep} batches against an {@link AnimationScene}.
 */
public final class CurveBatchPlanner {

    private CurveBatchPlanner() {}

    /**
     * Summary of a planned keyframe batch before calling {@link AnimationScene#applyKeyframeBatch(List)}.
     *
     * @param operations ordered list of batch operations to commit
     * @param affectedAttributeCount number of distinct attributes included in the batch
     * @param intervalCount number of keyframe intervals covered
     * @param estimatedMaterializedKeyframes estimated total keyframe writes/updates materialized
     * @param outOfRangeHandleCount number of out-of-range Bezier handles detected (relevant for tidy)
     * @param lockedAttributeNames names of selected attributes skipped because they are locked
     * @param warnings human-readable warning codes/details (empty when valid)
     * @param budgetExceeded whether the operation or materialized keyframe count exceeds
     *        {@link AnimationScene#MAX_KEYFRAME_BATCH_OPERATIONS}
     */
    public record BatchPlan(
            List<AnimationKeyframeBatchOperation> operations,
            int affectedAttributeCount,
            int intervalCount,
            int estimatedMaterializedKeyframes,
            int outOfRangeHandleCount,
            List<String> lockedAttributeNames,
            List<String> warnings,
            boolean budgetExceeded) {

        /**
         * Validates and defensively copies plan lists.
         *
         * @param operations ordered batch operations
         * @param affectedAttributeCount number of affected attributes
         * @param intervalCount number of covered intervals
         * @param estimatedMaterializedKeyframes estimated keyframe writes
         * @param outOfRangeHandleCount out-of-range handles found
         * @param lockedAttributeNames locked attributes encountered
         * @param warnings diagnostic warnings
         * @param budgetExceeded whether the 4096 batch budget was exceeded
         */
        public BatchPlan {
            operations = List.copyOf(Objects.requireNonNull(operations, "operations"));
            lockedAttributeNames = List.copyOf(Objects.requireNonNull(lockedAttributeNames, "lockedAttributeNames"));
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }

        /**
         * Returns {@code true} when there is at least one operation and the batch budget is respected.
         *
         * @return whether the plan can be committed safely
         */
        public boolean canCommit() {
            return !operations.isEmpty() && !budgetExceeded;
        }
    }

    /**
     * Flattened descriptor of one animated attribute along with its owning track metadata.
     *
     * @param track owning track
     * @param attribute animated attribute
     */
    public record TrackAttributeRef(AnimationTrack track, AnimationAttribute attribute) {
        /**
         * Validates non-null track and attribute references.
         *
         * @param track owning track
         * @param attribute animated attribute
         */
        public TrackAttributeRef {
            Objects.requireNonNull(track, "track");
            Objects.requireNonNull(attribute, "attribute");
        }
    }

    /**
     * Collects all attributes across the scene track hierarchy in display order.
     *
     * @param scene source animation scene
     * @return immutable list of track/attribute pairs
     */
    public static List<TrackAttributeRef> collectAllAttributes(final AnimationScene scene) {
        Objects.requireNonNull(scene, "scene");
        final List<TrackAttributeRef> out = new ArrayList<>();
        for (final AnimationTrack track : scene.tracks()) {
            collectRecursive(track, out);
        }
        return List.copyOf(out);
    }

    private static void collectRecursive(final AnimationTrack track, final List<TrackAttributeRef> sink) {
        for (final AnimationAttribute attr : track.attributes()) {
            sink.add(new TrackAttributeRef(track, attr));
        }
        for (final AnimationTrack child : track.children()) {
            collectRecursive(child, sink);
        }
    }

    /**
     * Plans {@link AnimationKeyframeBatchOperation.ApplyEasingPreset} operations for every
     * consecutive keyframe pair inside {@code [startFrame, endFrame]} on each selected editable
     * float attribute.
     *
     * @param scene active animation scene
     * @param selectedAttributeGuids selected attribute GUIDs
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame ({@code > startFrame})
     * @param preset easing preset to apply
     * @return deterministic batch plan
     */
    public static BatchPlan planEasingPreset(
            final AnimationScene scene,
            final Set<String> selectedAttributeGuids,
            final int startFrame,
            final int endFrame,
            final AnimationEasingPreset preset) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(selectedAttributeGuids, "selectedAttributeGuids");
        Objects.requireNonNull(preset, "preset");
        if (startFrame >= endFrame) {
            return new BatchPlan(List.of(), 0, 0, 0, 0, List.of(), List.of("INVALID_RANGE"), false);
        }
        final Map<String, TrackAttributeRef> byGuid = indexByGuid(scene);
        final List<AnimationKeyframeBatchOperation> ops = new ArrayList<>();
        final List<String> locked = new ArrayList<>();
        int affectedAttrs = 0;
        int intervals = 0;
        int estimatedKeys = 0;
        boolean budgetExceeded = false;

        for (final String guid : selectedAttributeGuids) {
            final TrackAttributeRef ref = byGuid.get(guid);
            if (ref == null || ref.attribute().kind() != AnimationAttributeKind.FLOAT) {
                continue;
            }
            if (!ref.track().editable() || !ref.attribute().editable()) {
                locked.add(ref.track().name() + " / " + ref.attribute().name());
                continue;
            }
            final List<AnimationKeyframe> inRange = sortedKeyframesInRange(ref.attribute(), startFrame, endFrame);
            if (inRange.size() < 2) {
                continue;
            }
            affectedAttrs++;
            for (int i = 0; i < inRange.size() - 1; i++) {
                final int segStart = inRange.get(i).frame();
                final int segEnd = inRange.get(i + 1).frame();
                if (segStart >= segEnd) {
                    continue;
                }
                intervals++;
                estimatedKeys += 2;
                if (ops.size() < AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                    ops.add(new AnimationKeyframeBatchOperation.ApplyEasingPreset(guid, segStart, segEnd, preset));
                } else {
                    budgetExceeded = true;
                }
            }
        }
        if (ops.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS
                || intervals > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            budgetExceeded = true;
        }
        final List<String> warnings = new ArrayList<>();
        if (budgetExceeded) {
            warnings.add("BUDGET_EXCEEDED");
        }
        return new BatchPlan(ops, affectedAttrs, intervals, estimatedKeys, 0, locked, warnings, budgetExceeded);
    }

    /**
     * Plans {@link AnimationKeyframeBatchOperation.TidyHandles} operations for every consecutive
     * keyframe pair inside {@code [startFrame, endFrame]} on each selected editable float attribute,
     * counting out-of-range Bezier handles that will be clamped.
     *
     * @param scene active animation scene
     * @param selectedAttributeGuids selected attribute GUIDs
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame ({@code > startFrame})
     * @return deterministic batch plan
     */
    public static BatchPlan planTidyHandles(
            final AnimationScene scene,
            final Set<String> selectedAttributeGuids,
            final int startFrame,
            final int endFrame) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(selectedAttributeGuids, "selectedAttributeGuids");
        if (startFrame >= endFrame) {
            return new BatchPlan(List.of(), 0, 0, 0, 0, List.of(), List.of("INVALID_RANGE"), false);
        }
        final Map<String, TrackAttributeRef> byGuid = indexByGuid(scene);
        final List<AnimationKeyframeBatchOperation> ops = new ArrayList<>();
        final List<String> locked = new ArrayList<>();
        int affectedAttrs = 0;
        int intervals = 0;
        int estimatedKeys = 0;
        int outOfRangeHandles = 0;
        boolean budgetExceeded = false;

        for (final String guid : selectedAttributeGuids) {
            final TrackAttributeRef ref = byGuid.get(guid);
            if (ref == null || ref.attribute().kind() != AnimationAttributeKind.FLOAT) {
                continue;
            }
            if (!ref.track().editable() || !ref.attribute().editable()) {
                locked.add(ref.track().name() + " / " + ref.attribute().name());
                continue;
            }
            final List<AnimationKeyframe> inRange = sortedKeyframesInRange(ref.attribute(), startFrame, endFrame);
            if (inRange.size() < 2) {
                continue;
            }
            affectedAttrs++;
            for (int i = 0; i < inRange.size() - 1; i++) {
                final AnimationKeyframe left = inRange.get(i);
                final AnimationKeyframe right = inRange.get(i + 1);
                final int segStart = left.frame();
                final int segEnd = right.frame();
                if (segStart >= segEnd) {
                    continue;
                }
                if (isHandleOutOfRange(left.outHandle().orElse(null), segStart, segEnd)) {
                    outOfRangeHandles++;
                }
                if (isHandleOutOfRange(right.inHandle().orElse(null), segStart, segEnd)) {
                    outOfRangeHandles++;
                }
                intervals++;
                estimatedKeys += 2;
                if (ops.size() < AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                    ops.add(new AnimationKeyframeBatchOperation.TidyHandles(guid, segStart, segEnd));
                } else {
                    budgetExceeded = true;
                }
            }
        }
        if (ops.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS
                || intervals > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            budgetExceeded = true;
        }
        final List<String> warnings = new ArrayList<>();
        if (budgetExceeded) {
            warnings.add("BUDGET_EXCEEDED");
        }
        return new BatchPlan(
                ops, affectedAttrs, intervals, estimatedKeys, outOfRangeHandles, locked, warnings, budgetExceeded);
    }

    /**
     * Plans {@link AnimationKeyframeBatchOperation.ApplyFrameStep} operations across selected
     * editable float attributes for {@code [startFrame, endFrame)} with stride {@code stepFrames >= 2},
     * estimating materialized {@code STEP} keyframes and enforcing the 4096 batch ceiling.
     *
     * @param scene active animation scene
     * @param selectedAttributeGuids selected attribute GUIDs
     * @param startFrame inclusive start frame
     * @param endFrame exclusive/boundary end frame ({@code > startFrame})
     * @param stepFrames stepping stride ({@code >= 2})
     * @return deterministic batch plan
     */
    public static BatchPlan planFrameStep(
            final AnimationScene scene,
            final Set<String> selectedAttributeGuids,
            final int startFrame,
            final int endFrame,
            final int stepFrames) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(selectedAttributeGuids, "selectedAttributeGuids");
        if (startFrame >= endFrame) {
            return new BatchPlan(List.of(), 0, 0, 0, 0, List.of(), List.of("INVALID_RANGE"), false);
        }
        if (stepFrames < 2) {
            return new BatchPlan(List.of(), 0, 0, 0, 0, List.of(), List.of("INVALID_STEP"), false);
        }
        final Map<String, TrackAttributeRef> byGuid = indexByGuid(scene);
        final List<AnimationKeyframeBatchOperation> ops = new ArrayList<>();
        final List<String> locked = new ArrayList<>();
        final int stepsPerAttr = estimateStepSampleCount(startFrame, endFrame, stepFrames);
        int affectedAttrs = 0;
        int estimatedKeys = 0;
        boolean budgetExceeded = false;

        for (final String guid : selectedAttributeGuids) {
            final TrackAttributeRef ref = byGuid.get(guid);
            if (ref == null || ref.attribute().kind() != AnimationAttributeKind.FLOAT) {
                continue;
            }
            if (!ref.track().editable() || !ref.attribute().editable()) {
                locked.add(ref.track().name() + " / " + ref.attribute().name());
                continue;
            }
            affectedAttrs++;
            estimatedKeys += stepsPerAttr;
            if (ops.size() < AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                ops.add(new AnimationKeyframeBatchOperation.ApplyFrameStep(guid, startFrame, endFrame, stepFrames));
            } else {
                budgetExceeded = true;
            }
        }
        if (estimatedKeys > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS
                || ops.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            budgetExceeded = true;
        }
        final List<String> warnings = new ArrayList<>();
        if (budgetExceeded) {
            warnings.add("BUDGET_EXCEEDED");
        }
        return new BatchPlan(ops, affectedAttrs, affectedAttrs, estimatedKeys, 0, locked, warnings, budgetExceeded);
    }

    /**
     * Computes the number of sampled {@code STEP} keyframes produced on {@code [startFrame, endFrame)}
     * with stride {@code stepFrames}.
     *
     * @param startFrame inclusive start frame
     * @param endFrame end frame ({@code > startFrame})
     * @param stepFrames stride ({@code >= 2})
     * @return number of sampled keyframes
     */
    public static int estimateStepSampleCount(final int startFrame, final int endFrame, final int stepFrames) {
        if (startFrame >= endFrame || stepFrames < 2) {
            return 0;
        }
        final long span = (long) endFrame - (long) startFrame;
        return (int) Math.min(Integer.MAX_VALUE, (span + stepFrames - 1L) / stepFrames);
    }

    private static boolean isHandleOutOfRange(
            final AnimationBezierHandle handle, final int startFrame, final int endFrame) {
        if (handle == null) {
            return false;
        }
        return handle.frame() < startFrame || handle.frame() > endFrame;
    }

    private static Map<String, TrackAttributeRef> indexByGuid(final AnimationScene scene) {
        final Map<String, TrackAttributeRef> map = new LinkedHashMap<>();
        for (final TrackAttributeRef ref : collectAllAttributes(scene)) {
            map.put(ref.attribute().guid(), ref);
        }
        return map;
    }

    private static List<AnimationKeyframe> sortedKeyframesInRange(
            final AnimationAttribute attribute, final int startFrame, final int endFrame) {
        final List<AnimationKeyframe> keys = new ArrayList<>();
        for (final AnimationKeyframe kf : attribute.keyframes()) {
            if (kf.frame() >= startFrame && kf.frame() <= endFrame) {
                keys.add(kf);
            }
        }
        keys.sort(Comparator.comparingInt(AnimationKeyframe::frame));
        return keys;
    }
}
