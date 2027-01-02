package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierHandlePair;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Pure, side-effect-free, EDT-independent planner for
 * {@link AnimationCurveTools#planCyclicPhaseOffset(AnimationCyclicPhaseOffsetPlanRequest)}.
 *
 * <p>Implements analytical de Casteljau cubic Bezier subdivision at the cyclic wrap cut point
 * {@code splitFrame = loopStartFrame + floorMod(-appliedOffset, loopPeriod)} so that
 * {@code LINEAR}, {@code BEZIER}, {@code SMOOTH}, {@code STEP}, and {@code INVERSE_STEP} curves
 * wrap across {@code [loopStartFrame, loopEndFrame]} with preserved cross-seam C1 continuity and
 * time-monotonic Bezier handles.</p>
 */
final class AnimationCyclicPhaseOffsetPlanner {

    private static final float MONOTONIC_EPS = 1e-4f;

    private AnimationCyclicPhaseOffsetPlanner() {}

    static AnimationCyclicPhaseOffsetPlan plan(final AnimationCyclicPhaseOffsetPlanRequest request) {
        Objects.requireNonNull(request, "request");

        final List<AnimationTimelineEditIssue> issues = new ArrayList<>();
        final int sceneStart = request.sceneStartFrame();
        final int sceneEnd = sceneStart + request.sceneDurationFrames();
        final int loopStart = request.loopStartFrame();
        final int loopEnd = request.loopEndFrame();

        if (loopStart >= loopEnd) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.INVALID_LOOP_RANGE,
                    Optional.empty(),
                    Optional.empty(),
                    OptionalInt.of(loopStart),
                    OptionalInt.of(loopEnd),
                    "Loop start frame (" + loopStart + ") must be strictly less than loop end frame (" + loopEnd
                            + ")"));
            return new AnimationCyclicPhaseOffsetPlan(
                    loopStart,
                    loopEnd,
                    request.basePhaseOffsetFrames(),
                    request.cascadeStepFrames(),
                    List.of(),
                    issues);
        }

        if (loopStart < sceneStart || loopEnd > sceneEnd) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                    Optional.empty(),
                    Optional.empty(),
                    OptionalInt.of(loopStart),
                    OptionalInt.of(loopEnd),
                    "Loop interval [" + loopStart + ", " + loopEnd + "] falls outside scene bounds [" + sceneStart
                            + ", " + sceneEnd + "]"));
        }

        if (request.targets().isEmpty()) {
            return new AnimationCyclicPhaseOffsetPlan(
                    loopStart,
                    loopEnd,
                    request.basePhaseOffsetFrames(),
                    request.cascadeStepFrames(),
                    List.of(),
                    issues);
        }

        final List<AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan> attrPlans = new ArrayList<>();
        int totalBudgetOps = 0;

        for (int index = 0; index < request.targets().size(); index++) {
            final AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute target =
                    request.targets().get(index);
            final long offsetLong =
                    (long) request.basePhaseOffsetFrames() + ((long) index * (long) request.cascadeStepFrames());
            final int appliedOffset = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, offsetLong));

            final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan attrPlan = planTarget(
                    target,
                    loopStart,
                    loopEnd,
                    appliedOffset,
                    request.unclosedLoopPolicy(),
                    request.autoCloseAnchor(),
                    issues);
            if (attrPlan != null) {
                attrPlans.add(attrPlan);
                totalBudgetOps += attrPlan.framesToRemove().size()
                        + attrPlan.resultingKeyframes().size();
            }
        }

        if (totalBudgetOps > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.BUDGET_EXCEEDED,
                    Optional.empty(),
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Cyclic phase offset operation count (" + totalBudgetOps + ") exceeds maximum of "
                            + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS));
        }

        return new AnimationCyclicPhaseOffsetPlan(
                loopStart, loopEnd, request.basePhaseOffsetFrames(), request.cascadeStepFrames(), attrPlans, issues);
    }

    private static AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan planTarget(
            final AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute target,
            final int loopStart,
            final int loopEnd,
            final int appliedOffset,
            final AnimationLoopUnclosedPolicy unclosedLoopPolicy,
            final AnimationCurveTools.LoopAnchor autoCloseAnchor,
            final List<AnimationTimelineEditIssue> issues) {
        final Optional<String> trackOpt = Optional.of(target.trackGuid());
        final Optional<String> attrOpt = Optional.of(target.attributeGuid());
        boolean hasBlockingIssue = false;

        if (!target.trackEditable()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.TRACK_LOCKED,
                    trackOpt,
                    attrOpt,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Track is locked (not editable): " + target.trackGuid()));
            hasBlockingIssue = true;
        }
        if (!target.attributeEditable()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_LOCKED,
                    trackOpt,
                    attrOpt,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Attribute is locked (not editable): " + target.attributeGuid()));
            hasBlockingIssue = true;
        }
        final int trackStart = target.trackStartFrame();
        final int trackEnd = trackStart + target.trackDurationFrames();
        if (loopStart < trackStart || loopEnd > trackEnd) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.OUT_OF_TRACK_BOUNDS,
                    trackOpt,
                    attrOpt,
                    OptionalInt.of(loopStart),
                    OptionalInt.of(loopEnd),
                    "Loop interval [" + loopStart + ", " + loopEnd + "] falls outside track bounds [" + trackStart
                            + ", " + trackEnd + "]"));
            hasBlockingIssue = true;
        }
        if (target.kind() != AnimationAttributeKind.FLOAT && target.kind() != AnimationAttributeKind.INTEGER) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.UNSUPPORTED_ATTRIBUTE_KIND,
                    trackOpt,
                    attrOpt,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Cyclic phase offset requires a scalar FLOAT or INTEGER attribute, got " + target.kind()));
            return null;
        }

        final List<AnimationKeyframe> sorted = new ArrayList<>(target.keyframes());
        sorted.sort(Comparator.comparingInt(AnimationKeyframe::frame));

        if (sorted.isEmpty()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.EMPTY_LOOP_RANGE,
                    trackOpt,
                    attrOpt,
                    OptionalInt.of(loopStart),
                    OptionalInt.of(loopEnd),
                    "Attribute has no keyframes in loop interval [" + loopStart + ", " + loopEnd + "]"));
            return null;
        }

        // Reject duplicate source frames or missing scalar values
        boolean anyKeyInLoop = false;
        for (int i = 0; i < sorted.size(); i++) {
            final AnimationKeyframe kf = sorted.get(i);
            if (kf.value().isEmpty() || !Double.isFinite(kf.value().getAsDouble())) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.UNSUPPORTED_ATTRIBUTE_KIND,
                        trackOpt,
                        attrOpt,
                        OptionalInt.of(kf.frame()),
                        OptionalInt.empty(),
                        "Keyframe at frame " + kf.frame() + " lacks a finite scalar value"));
                return null;
            }
            if (kf.frame() >= loopStart && kf.frame() <= loopEnd) {
                anyKeyInLoop = true;
            }
            if (i > 0 && sorted.get(i - 1).frame() == kf.frame()) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION,
                        trackOpt,
                        attrOpt,
                        OptionalInt.of(kf.frame()),
                        OptionalInt.of(kf.frame()),
                        "Duplicate keyframe detected at frame " + kf.frame()));
                hasBlockingIssue = true;
            }
        }
        if (!anyKeyInLoop) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.EMPTY_LOOP_RANGE,
                    trackOpt,
                    attrOpt,
                    OptionalInt.of(loopStart),
                    OptionalInt.of(loopEnd),
                    "Attribute has no keyframes within loop interval [" + loopStart + ", " + loopEnd + "]"));
            return null;
        }

        // Validate input Bezier handle time monotonicity on segments overlapping [loopStart, loopEnd]
        if (target.kind() == AnimationAttributeKind.FLOAT) {
            for (int i = 0; i < sorted.size() - 1; i++) {
                final AnimationKeyframe k0 = sorted.get(i);
                final AnimationKeyframe k1 = sorted.get(i + 1);
                if (k1.frame() < loopStart || k0.frame() > loopEnd) {
                    continue;
                }
                final AnimationCurveType ct = k0.curveType().orElse(AnimationCurveType.LINEAR);
                if (ct == AnimationCurveType.BEZIER || ct == AnimationCurveType.SMOOTH) {
                    if (k0.outHandle().isPresent()) {
                        final float hf = k0.outHandle().get().frame();
                        if (hf < k0.frame() - MONOTONIC_EPS || hf > k1.frame() + MONOTONIC_EPS) {
                            issues.add(new AnimationTimelineEditIssue(
                                    AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                                    trackOpt,
                                    attrOpt,
                                    OptionalInt.of(k0.frame()),
                                    OptionalInt.of(k0.frame()),
                                    "Outgoing Bezier handle frame " + hf + " is outside segment [" + k0.frame() + ", "
                                            + k1.frame() + "]"));
                            hasBlockingIssue = true;
                        }
                    }
                    if (k1.inHandle().isPresent()) {
                        final float hf = k1.inHandle().get().frame();
                        if (hf < k0.frame() - MONOTONIC_EPS || hf > k1.frame() + MONOTONIC_EPS) {
                            issues.add(new AnimationTimelineEditIssue(
                                    AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                                    trackOpt,
                                    attrOpt,
                                    OptionalInt.of(k1.frame()),
                                    OptionalInt.of(k1.frame()),
                                    "Incoming Bezier handle frame " + hf + " is outside segment [" + k0.frame() + ", "
                                            + k1.frame() + "]"));
                            hasBlockingIssue = true;
                        }
                    }
                }
            }
        }

        final AnimationCurveTools.LoopSeamContinuity beforeContinuity =
                AnimationCurveTools.assessLoopSeamContinuity(sorted, loopStart, loopEnd);

        AnimationCurveTools.ScalarLoopClosure autoClosure = null;
        if (!beforeContinuity.valueContinuous()) {
            if (unclosedLoopPolicy == AnimationLoopUnclosedPolicy.FAIL) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.LOOP_NOT_CLOSED,
                        trackOpt,
                        attrOpt,
                        OptionalInt.of(loopStart),
                        OptionalInt.of(loopEnd),
                        "Loop seam is not closed on [" + loopStart + ", " + loopEnd + "] (start="
                                + beforeContinuity.startValue() + ", end=" + beforeContinuity.endValue()
                                + ", diff=" + beforeContinuity.valueDiscontinuity()
                                + "). Close the loop with closeScalarLoop or set unclosedLoopPolicy=AUTO_CLOSE."));
                hasBlockingIssue = true;
            } else {
                autoClosure = AnimationCurveTools.closeScalarLoop(
                        sorted, loopStart, loopEnd, autoCloseAnchor, target.kind() == AnimationAttributeKind.FLOAT);
            }
        }

        if (hasBlockingIssue) {
            return new AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan(
                    target.trackGuid(),
                    target.attributeGuid(),
                    target.kind(),
                    appliedOffset,
                    0,
                    0,
                    List.of(),
                    sorted,
                    Optional.of(beforeContinuity),
                    Optional.empty());
        }

        final int period = loopEnd - loopStart;
        final int effectiveShift = Math.floorMod(appliedOffset, period);
        final int splitFrame = loopStart + Math.floorMod(-appliedOffset, period);

        // Separate keys strictly outside [loopStart, loopEnd] (kept in place)
        final List<AnimationKeyframe> beforeLoop = new ArrayList<>();
        final List<AnimationKeyframe> afterLoop = new ArrayList<>();
        final Set<Integer> origLoopFrames = new LinkedHashSet<>();
        for (final AnimationKeyframe kf : sorted) {
            if (kf.frame() < loopStart) {
                beforeLoop.add(kf);
            } else if (kf.frame() > loopEnd) {
                afterLoop.add(kf);
            } else {
                origLoopFrames.add(kf.frame());
            }
        }

        // Build exact segments partitioning [loopStart, loopEnd]
        final List<Segment> loopSegments = extractLoopSegments(sorted, loopStart, loopEnd, target.kind(), autoClosure);

        // Preserve outer boundary curve metadata
        final AnimationKeyframe origStartKey = findAt(sorted, loopStart);
        final AnimationKeyframe origEndKey = findAt(sorted, loopEnd);
        final AnimationBezierHandle preservedStartInHandle =
                origStartKey != null ? origStartKey.inHandle().orElse(null) : null;
        final AnimationBezierHandle preservedEndOutHandle =
                origEndKey != null ? origEndKey.outHandle().orElse(null) : null;
        final AnimationCurveType preservedEndCurveType =
                origEndKey != null ? origEndKey.curveType().orElse(null) : null;

        final List<Segment> wrappedSegments;
        int boundaryInserted = 0;
        if (effectiveShift == 0) {
            wrappedSegments = loopSegments;
            if (!origLoopFrames.contains(loopStart)) {
                boundaryInserted++;
            }
            if (!origLoopFrames.contains(loopEnd)) {
                boundaryInserted++;
            }
        } else {
            final boolean splitOnExistingKey = origLoopFrames.contains(splitFrame);
            final SplitResult split = splitSegmentsAt(loopSegments, splitFrame, target.kind());
            final int shiftTail = loopStart
                    - splitFrame; // negative: maps [splitFrame, loopEnd] -> [loopStart, loopStart + effectiveShift]
            final int shiftHead =
                    effectiveShift; // positive: maps [loopStart, splitFrame] -> [loopStart + effectiveShift, loopEnd]

            wrappedSegments = new ArrayList<>(split.tail.size() + split.head.size());
            for (final Segment seg : split.tail) {
                wrappedSegments.add(seg.translate(shiftTail));
            }
            for (final Segment seg : split.head) {
                wrappedSegments.add(seg.translate(shiftHead));
            }
            if (!splitOnExistingKey) {
                boundaryInserted = 2;
            }
        }

        // Materialize keyframes inside [loopStart, loopEnd] from wrappedSegments
        final List<AnimationKeyframe> wrappedLoopKeys = materializeLoopKeyframes(
                wrappedSegments,
                target.kind(),
                beforeLoop.isEmpty() ? null : preservedStartInHandle,
                preservedEndCurveType,
                afterLoop.isEmpty() ? null : preservedEndOutHandle);

        // Assemble full track keyframe list, clamping outer splice handles if needed for monotonicity
        final List<AnimationKeyframe> resulting =
                new ArrayList<>(beforeLoop.size() + wrappedLoopKeys.size() + afterLoop.size());
        for (int i = 0; i < beforeLoop.size(); i++) {
            AnimationKeyframe kf = beforeLoop.get(i);
            if (i == beforeLoop.size() - 1
                    && target.kind() == AnimationAttributeKind.FLOAT
                    && kf.outHandle().isPresent()) {
                final AnimationBezierHandle oh = kf.outHandle().get();
                if (oh.frame() > loopStart) {
                    kf = withHandles(
                            kf,
                            kf.inHandle().orElse(null),
                            new AnimationBezierHandle((float) loopStart, oh.value(), oh.corner()));
                }
            }
            resulting.add(kf);
        }
        resulting.addAll(wrappedLoopKeys);
        for (int i = 0; i < afterLoop.size(); i++) {
            AnimationKeyframe kf = afterLoop.get(i);
            if (i == 0
                    && target.kind() == AnimationAttributeKind.FLOAT
                    && kf.inHandle().isPresent()) {
                final AnimationBezierHandle ih = kf.inHandle().get();
                if (ih.frame() < loopEnd) {
                    kf = withHandles(
                            kf,
                            new AnimationBezierHandle((float) loopEnd, ih.value(), ih.corner()),
                            kf.outHandle().orElse(null));
                }
            }
            resulting.add(kf);
        }

        // Verify strict chronological order and post-wrap Bezier handle monotonicity
        for (int i = 0; i < resulting.size() - 1; i++) {
            final AnimationKeyframe k0 = resulting.get(i);
            final AnimationKeyframe k1 = resulting.get(i + 1);
            if (k0.frame() >= k1.frame()) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION,
                        trackOpt,
                        attrOpt,
                        OptionalInt.of(k0.frame()),
                        OptionalInt.of(k1.frame()),
                        "Post-wrap keyframe collision at frame " + k0.frame()));
            } else if (target.kind() == AnimationAttributeKind.FLOAT) {
                final AnimationCurveType ct = k0.curveType().orElse(AnimationCurveType.LINEAR);
                if (ct == AnimationCurveType.BEZIER || ct == AnimationCurveType.SMOOTH) {
                    if (k0.outHandle().isPresent()) {
                        final float hf = k0.outHandle().get().frame();
                        if (hf < k0.frame() - MONOTONIC_EPS || hf > k1.frame() + MONOTONIC_EPS) {
                            issues.add(new AnimationTimelineEditIssue(
                                    AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                                    trackOpt,
                                    attrOpt,
                                    OptionalInt.of(k0.frame()),
                                    OptionalInt.of(k0.frame()),
                                    "Post-wrap outgoing handle frame " + hf + " outside [" + k0.frame() + ", "
                                            + k1.frame() + "]"));
                        }
                    }
                    if (k1.inHandle().isPresent()) {
                        final float hf = k1.inHandle().get().frame();
                        if (hf < k0.frame() - MONOTONIC_EPS || hf > k1.frame() + MONOTONIC_EPS) {
                            issues.add(new AnimationTimelineEditIssue(
                                    AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                                    trackOpt,
                                    attrOpt,
                                    OptionalInt.of(k1.frame()),
                                    OptionalInt.of(k1.frame()),
                                    "Post-wrap incoming handle frame " + hf + " outside [" + k0.frame() + ", "
                                            + k1.frame() + "]"));
                        }
                    }
                }
            }
        }

        // Compute framesToRemove (original frames inside [loopStart, loopEnd] absent in resulting)
        final Set<Integer> resultingLoopFrames = new LinkedHashSet<>();
        for (final AnimationKeyframe kf : wrappedLoopKeys) {
            resultingLoopFrames.add(kf.frame());
        }
        final List<Integer> framesToRemove = new ArrayList<>();
        for (final int origFrame : origLoopFrames) {
            if (!resultingLoopFrames.contains(origFrame)) {
                framesToRemove.add(origFrame);
            }
        }

        // Count moved original keyframes (keys in [loopStart, loopEnd) whose wrapped position differs from original)
        int movedKeyframes = 0;
        if (effectiveShift != 0) {
            for (final int origFrame : origLoopFrames) {
                if (origFrame < loopEnd) {
                    movedKeyframes++;
                }
            }
        }

        final AnimationCurveTools.LoopSeamContinuity afterContinuity =
                AnimationCurveTools.assessLoopSeamContinuity(resulting, loopStart, loopEnd);

        return new AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan(
                target.trackGuid(),
                target.attributeGuid(),
                target.kind(),
                appliedOffset,
                movedKeyframes,
                boundaryInserted,
                framesToRemove,
                resulting,
                Optional.of(beforeContinuity),
                Optional.of(afterContinuity));
    }

    private static List<Segment> extractLoopSegments(
            final List<AnimationKeyframe> sorted,
            final int loopStart,
            final int loopEnd,
            final AnimationAttributeKind kind,
            final AnimationCurveTools.ScalarLoopClosure autoClosure) {
        // Build full segments across sorted keyframes, then clip to [loopStart, loopEnd]
        final List<Segment> clipped = new ArrayList<>();
        final int firstFrame = sorted.get(0).frame();
        final int lastFrame = sorted.get(sorted.size() - 1).frame();

        // Constant hold before first keyframe
        if (loopStart < firstFrame) {
            final int segEnd = Math.min(loopEnd, firstFrame);
            final double v = sorted.get(0).value().orElseThrow();
            final Optional<Boolean> endLock = kind == AnimationAttributeKind.FLOAT && segEnd == firstFrame
                    ? sorted.get(0).forceFixSmoothHandle()
                    : Optional.empty();
            clipped.add(new Segment(
                    loopStart, v, segEnd, v, AnimationCurveType.LINEAR, null, null, Optional.empty(), endLock));
        }

        for (int i = 0; i < sorted.size() - 1; i++) {
            final AnimationKeyframe k0 = sorted.get(i);
            final AnimationKeyframe k1 = sorted.get(i + 1);
            if (k1.frame() <= loopStart || k0.frame() >= loopEnd) {
                continue;
            }
            Segment seg = new Segment(
                    k0.frame(),
                    k0.value().orElseThrow(),
                    k1.frame(),
                    k1.value().orElseThrow(),
                    kind == AnimationAttributeKind.INTEGER
                            ? AnimationCurveType.LINEAR
                            : k0.curveType().orElse(AnimationCurveType.LINEAR),
                    kind == AnimationAttributeKind.FLOAT ? k0.outHandle().orElse(null) : null,
                    kind == AnimationAttributeKind.FLOAT ? k1.inHandle().orElse(null) : null,
                    kind == AnimationAttributeKind.FLOAT ? k0.forceFixSmoothHandle() : Optional.empty(),
                    kind == AnimationAttributeKind.FLOAT ? k1.forceFixSmoothHandle() : Optional.empty());
            if (seg.startFrame < loopStart) {
                seg = splitSegment(seg, loopStart, kind).right;
            }
            if (seg.endFrame > loopEnd) {
                seg = splitSegment(seg, loopEnd, kind).left;
            }
            clipped.add(seg);
        }

        // Constant hold after last keyframe
        if (loopEnd > lastFrame) {
            final int segStart = Math.max(loopStart, lastFrame);
            final AnimationKeyframe lastKey = sorted.get(sorted.size() - 1);
            final double v = lastKey.value().orElseThrow();
            final Optional<Boolean> startLock = kind == AnimationAttributeKind.FLOAT && segStart == lastFrame
                    ? lastKey.forceFixSmoothHandle()
                    : Optional.empty();
            clipped.add(new Segment(
                    segStart, v, loopEnd, v, AnimationCurveType.LINEAR, null, null, startLock, Optional.empty()));
        }

        if (autoClosure != null && !clipped.isEmpty()) {
            final double closedVal = autoClosure.closedValue();
            final Segment first = clipped.get(0);
            final AnimationBezierHandle startOut = autoClosure.startOutHandle().orElse(first.outHandle);
            final AnimationCurveType firstCt =
                    autoClosure.startOutHandle().isPresent() ? AnimationCurveType.BEZIER : first.curveType;
            clipped.set(
                    0,
                    new Segment(
                            first.startFrame,
                            closedVal,
                            first.endFrame,
                            clipped.size() == 1 ? closedVal : first.endValue,
                            firstCt,
                            startOut,
                            clipped.size() == 1 ? autoClosure.endInHandle().orElse(first.inHandle) : first.inHandle,
                            Optional.empty(),
                            clipped.size() == 1 ? Optional.empty() : first.endForceFixSmoothHandle));
            if (clipped.size() > 1) {
                final int lastIdx = clipped.size() - 1;
                final Segment last = clipped.get(lastIdx);
                final AnimationBezierHandle endIn = autoClosure.endInHandle().orElse(last.inHandle);
                final AnimationCurveType lastCt =
                        autoClosure.endInHandle().isPresent() ? AnimationCurveType.BEZIER : last.curveType;
                clipped.set(
                        lastIdx,
                        new Segment(
                                last.startFrame,
                                last.startValue,
                                last.endFrame,
                                closedVal,
                                lastCt,
                                last.outHandle,
                                endIn,
                                last.startForceFixSmoothHandle,
                                Optional.empty()));
            }
        }

        return clipped;
    }

    private record SplitResult(List<Segment> head, List<Segment> tail) {}

    private static SplitResult splitSegmentsAt(
            final List<Segment> segments, final int splitFrame, final AnimationAttributeKind kind) {
        final List<Segment> head = new ArrayList<>();
        final List<Segment> tail = new ArrayList<>();
        for (final Segment seg : segments) {
            if (seg.endFrame <= splitFrame) {
                head.add(seg);
            } else if (seg.startFrame >= splitFrame) {
                tail.add(seg);
            } else {
                final SegmentPair pair = splitSegment(seg, splitFrame, kind);
                head.add(pair.left);
                tail.add(pair.right);
            }
        }
        return new SplitResult(head, tail);
    }

    private record SegmentPair(Segment left, Segment right) {}

    private static SegmentPair splitSegment(
            final Segment seg, final int splitFrame, final AnimationAttributeKind kind) {
        final AnimationCurveType ct =
                kind == AnimationAttributeKind.INTEGER ? AnimationCurveType.LINEAR : seg.curveType;
        return switch (ct) {
            case STEP ->
                new SegmentPair(
                        new Segment(
                                seg.startFrame,
                                seg.startValue,
                                splitFrame,
                                seg.startValue,
                                ct,
                                null,
                                null,
                                seg.startForceFixSmoothHandle,
                                Optional.empty()),
                        new Segment(
                                splitFrame,
                                seg.startValue,
                                seg.endFrame,
                                seg.endValue,
                                ct,
                                null,
                                null,
                                Optional.empty(),
                                seg.endForceFixSmoothHandle));
            case INVERSE_STEP ->
                new SegmentPair(
                        new Segment(
                                seg.startFrame,
                                seg.startValue,
                                splitFrame,
                                seg.endValue,
                                ct,
                                null,
                                null,
                                seg.startForceFixSmoothHandle,
                                Optional.empty()),
                        new Segment(
                                splitFrame,
                                seg.endValue,
                                seg.endFrame,
                                seg.endValue,
                                ct,
                                null,
                                null,
                                Optional.empty(),
                                seg.endForceFixSmoothHandle));
            case LINEAR -> {
                final double u = (double) (splitFrame - seg.startFrame) / (double) (seg.endFrame - seg.startFrame);
                final double midVal = seg.startValue + u * (seg.endValue - seg.startValue);
                yield new SegmentPair(
                        new Segment(
                                seg.startFrame,
                                seg.startValue,
                                splitFrame,
                                midVal,
                                ct,
                                null,
                                null,
                                seg.startForceFixSmoothHandle,
                                Optional.empty()),
                        new Segment(
                                splitFrame,
                                midVal,
                                seg.endFrame,
                                seg.endValue,
                                ct,
                                null,
                                null,
                                Optional.empty(),
                                seg.endForceFixSmoothHandle));
            }
            case BEZIER, SMOOTH -> {
                final AnimationBezierHandlePair handles = effectiveBezierHandles(
                        seg.startFrame, seg.startValue, seg.endFrame, seg.endValue, ct, seg.outHandle, seg.inHandle);
                final double x0 = seg.startFrame;
                final double y0 = seg.startValue;
                final double x1 = handles.outHandle().frame();
                final double y1 = handles.outHandle().value();
                final double x2 = handles.inHandle().frame();
                final double y2 = handles.inHandle().value();
                final double x3 = seg.endFrame;
                final double y3 = seg.endValue;

                final double t = solveCubicBezierT(x0, x1, x2, x3, splitFrame);

                // de Casteljau subdivision at t
                final double q0x = lerp(x0, x1, t);
                final double q0y = lerp(y0, y1, t);
                final double q1x = lerp(x1, x2, t);
                final double q1y = lerp(y1, y2, t);
                final double q2x = lerp(x2, x3, t);
                final double q2y = lerp(y2, y3, t);

                final double r0x = lerp(q0x, q1x, t);
                final double r0y = lerp(q0y, q1y, t);
                final double r1x = lerp(q1x, q2x, t);
                final double r1y = lerp(q1y, q2y, t);

                final double midY = lerp(r0y, r1y, t);

                final boolean outCorner = seg.outHandle != null && seg.outHandle.corner();
                final boolean inCorner = seg.inHandle != null && seg.inHandle.corner();

                final AnimationBezierHandle leftOut =
                        new AnimationBezierHandle(clampFrame(q0x, seg.startFrame, splitFrame), q0y, outCorner);
                final AnimationBezierHandle leftIn =
                        new AnimationBezierHandle(clampFrame(r0x, seg.startFrame, splitFrame), r0y, false);
                final AnimationBezierHandle rightOut =
                        new AnimationBezierHandle(clampFrame(r1x, splitFrame, seg.endFrame), r1y, false);
                final AnimationBezierHandle rightIn =
                        new AnimationBezierHandle(clampFrame(q2x, splitFrame, seg.endFrame), q2y, inCorner);

                yield new SegmentPair(
                        new Segment(
                                seg.startFrame,
                                seg.startValue,
                                splitFrame,
                                midY,
                                AnimationCurveType.BEZIER,
                                leftOut,
                                leftIn,
                                seg.startForceFixSmoothHandle,
                                Optional.empty()),
                        new Segment(
                                splitFrame,
                                midY,
                                seg.endFrame,
                                seg.endValue,
                                AnimationCurveType.BEZIER,
                                rightOut,
                                rightIn,
                                Optional.empty(),
                                seg.endForceFixSmoothHandle));
            }
        };
    }

    private static List<AnimationKeyframe> materializeLoopKeyframes(
            final List<Segment> segments,
            final AnimationAttributeKind kind,
            final AnimationBezierHandle startInHandle,
            final AnimationCurveType endCurveType,
            final AnimationBezierHandle endOutHandle) {
        final List<AnimationKeyframe> keys = new ArrayList<>(segments.size() + 1);
        for (int i = 0; i < segments.size(); i++) {
            final Segment seg = segments.get(i);
            final AnimationBezierHandle inH = (i == 0) ? startInHandle : segments.get(i - 1).inHandle;
            final AnimationBezierHandle outH = seg.outHandle;
            final Optional<Boolean> forceFix = i == 0
                    ? seg.startForceFixSmoothHandle
                    : (seg.startForceFixSmoothHandle.isPresent()
                            ? seg.startForceFixSmoothHandle
                            : segments.get(i - 1).endForceFixSmoothHandle);
            keys.add(buildKeyframe(kind, seg.startFrame, seg.startValue, seg.curveType, inH, outH, forceFix));
        }
        final Segment last = segments.get(segments.size() - 1);
        final AnimationCurveType tailCurve = endCurveType != null ? endCurveType : AnimationCurveType.LINEAR;
        keys.add(buildKeyframe(
                kind,
                last.endFrame,
                last.endValue,
                tailCurve,
                last.inHandle,
                endOutHandle,
                last.endForceFixSmoothHandle));
        return keys;
    }

    private static AnimationKeyframe buildKeyframe(
            final AnimationAttributeKind kind,
            final int frame,
            final double value,
            final AnimationCurveType curveType,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle,
            final Optional<Boolean> forceFixSmoothHandle) {
        if (kind == AnimationAttributeKind.INTEGER) {
            return AnimationKeyframe.scalar(frame, value);
        }
        return AnimationKeyframe.scalar(
                frame,
                value,
                curveType != null ? curveType : AnimationCurveType.LINEAR,
                Optional.ofNullable(inHandle),
                Optional.ofNullable(outHandle),
                forceFixSmoothHandle != null ? forceFixSmoothHandle : Optional.empty());
    }

    private static AnimationKeyframe withHandles(
            final AnimationKeyframe kf, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
        return AnimationKeyframe.scalar(
                kf.frame(),
                kf.value().orElseThrow(),
                kf.curveType().orElse(AnimationCurveType.LINEAR),
                Optional.ofNullable(inHandle),
                Optional.ofNullable(outHandle),
                kf.forceFixSmoothHandle());
    }

    private static AnimationKeyframe findAt(final List<AnimationKeyframe> sorted, final int frame) {
        for (final AnimationKeyframe kf : sorted) {
            if (kf.frame() == frame) {
                return kf;
            }
        }
        return null;
    }

    private static double lerp(final double a, final double b, final double t) {
        return a + (b - a) * t;
    }

    private static float clampFrame(final double frame, final int minFrame, final int maxFrame) {
        final double clamped = Math.max(minFrame, Math.min(maxFrame, frame));
        final float asFloat = (float) clamped;
        if (asFloat < minFrame) {
            return (float) minFrame;
        }
        if (asFloat > maxFrame) {
            return (float) maxFrame;
        }
        return asFloat;
    }

    private record Segment(
            int startFrame,
            double startValue,
            int endFrame,
            double endValue,
            AnimationCurveType curveType,
            AnimationBezierHandle outHandle,
            AnimationBezierHandle inHandle,
            Optional<Boolean> startForceFixSmoothHandle,
            Optional<Boolean> endForceFixSmoothHandle) {

        Segment translate(final int deltaFrames) {
            final int newStart = startFrame + deltaFrames;
            final int newEnd = endFrame + deltaFrames;
            final AnimationBezierHandle newOut = outHandle == null
                    ? null
                    : new AnimationBezierHandle(
                            clampFrame((double) outHandle.frame() + deltaFrames, newStart, newEnd),
                            outHandle.value(),
                            outHandle.corner());
            final AnimationBezierHandle newIn = inHandle == null
                    ? null
                    : new AnimationBezierHandle(
                            clampFrame((double) inHandle.frame() + deltaFrames, newStart, newEnd),
                            inHandle.value(),
                            inHandle.corner());
            return new Segment(
                    newStart,
                    startValue,
                    newEnd,
                    endValue,
                    curveType,
                    newOut,
                    newIn,
                    startForceFixSmoothHandle,
                    endForceFixSmoothHandle);
        }
    }

    private static AnimationBezierHandlePair effectiveBezierHandles(
            final int startFrame,
            final double startValue,
            final int endFrame,
            final double endValue,
            final AnimationCurveType curveType,
            final AnimationBezierHandle outHandle,
            final AnimationBezierHandle inHandle) {
        if (curveType == AnimationCurveType.SMOOTH && outHandle == null && inHandle == null) {
            final double dt = (double) endFrame - (double) startFrame;
            return new AnimationBezierHandlePair(
                    new AnimationBezierHandle(
                            clampFrame(startFrame + dt / 3.0, startFrame, endFrame), startValue, false),
                    new AnimationBezierHandle(
                            clampFrame(startFrame + (2.0 * dt) / 3.0, startFrame, endFrame), endValue, false));
        }
        return AnimationCurveTools.tidyHandles(startFrame, startValue, endFrame, endValue, outHandle, inHandle);
    }

    private static double solveCubicBezierT(
            final double x0, final double x1, final double x2, final double x3, final double targetX) {
        double lo = 0.0;
        double hi = 1.0;
        for (int i = 0; i < 48; i++) {
            final double mid = 0.5 * (lo + hi);
            final double x = evalCubic(x0, x1, x2, x3, mid);
            if (x < targetX) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    private static double evalCubic(
            final double p0, final double p1, final double p2, final double p3, final double t) {
        final double u = 1.0 - t;
        return (u * u * u * p0) + (3.0 * u * u * t * p1) + (3.0 * u * t * t * p2) + (t * t * t * p3);
    }
}
