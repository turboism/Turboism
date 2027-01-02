package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/** Pure deterministic planner for {@link AnimationCurveTools#planBezierKeyPaste}. */
final class AnimationBezierKeyPastePlanner {

    private static final double RANGE_EPS = 1e-6;
    private static final float MONOTONIC_EPS = 1e-4f;

    private AnimationBezierKeyPastePlanner() {}

    static AnimationBezierKeyPastePlan plan(final AnimationBezierKeyPastePlanRequest request) {
        Objects.requireNonNull(request, "request");

        final List<AnimationPasteKeyEntry> entries = request.entries();
        if (entries.isEmpty()) {
            return new AnimationBezierKeyPastePlan(request.offsetFrame(), List.of(), List.of(), List.of());
        }

        final List<AnimationTimelineEditIssue> issues = new ArrayList<>();
        if (entries.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.BUDGET_EXCEEDED,
                    Optional.empty(),
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Paste entry count ("
                            + entries.size()
                            + ") exceeds maximum of "
                            + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS));
            return new AnimationBezierKeyPastePlan(request.offsetFrame(), List.of(), List.of(), issues);
        }

        final int sceneStart = request.sceneStartFrame();
        final int sceneEnd = sceneStart + request.sceneDurationFrames();

        // Index targets by (trackGuid + attributeGuid) and (trackGuid + parameterId)
        final Map<String, AnimationBezierKeyPastePlanRequest.TargetAttribute> byAttrGuid = new HashMap<>();
        final Map<String, AnimationBezierKeyPastePlanRequest.TargetAttribute> byTrackParam = new HashMap<>();
        for (final AnimationBezierKeyPastePlanRequest.TargetAttribute target : request.targets()) {
            target.attributeGuid().ifPresent(guid -> byAttrGuid.put(target.trackGuid() + "\0attr:" + guid, target));
            target.parameterId()
                    .ifPresent(pid -> byTrackParam.put(target.trackGuid() + "\0param:" + pid.value(), target));
        }

        // Group entries by resolved target key
        final Map<String, List<AnimationPasteKeyEntry>> grouped = new LinkedHashMap<>();
        final Map<String, AnimationBezierKeyPastePlanRequest.TargetAttribute> resolvedTargets = new LinkedHashMap<>();

        for (final AnimationPasteKeyEntry entry : entries) {
            AnimationBezierKeyPastePlanRequest.TargetAttribute target = null;
            String groupKey = null;
            if (entry.attributeGuid().isPresent()) {
                groupKey = entry.trackGuid() + "\0attr:" + entry.attributeGuid().get();
                target = byAttrGuid.get(groupKey);
            }
            if (target == null && entry.parameterId().isPresent()) {
                groupKey = entry.trackGuid() + "\0param:"
                        + entry.parameterId().get().value();
                target = byTrackParam.get(groupKey);
            }
            if (target == null) {
                if (entry.parameterId().isPresent()) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.PARAMETER_NOT_DEFINED,
                            Optional.of(entry.trackGuid()),
                            entry.attributeGuid(),
                            OptionalInt.of(entry.sourceFrame()),
                            OptionalInt.empty(),
                            "Target parameter "
                                    + entry.parameterId().get().value()
                                    + " could not be resolved on track "
                                    + entry.trackGuid()));
                } else {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_NOT_FOUND,
                            Optional.of(entry.trackGuid()),
                            entry.attributeGuid(),
                            OptionalInt.of(entry.sourceFrame()),
                            OptionalInt.empty(),
                            "Target attribute not found: "
                                    + entry.attributeGuid().orElse("")));
                }
                continue;
            }
            resolvedTargets.putIfAbsent(groupKey, target);
            grouped.computeIfAbsent(groupKey, ignored -> new ArrayList<>()).add(entry);
        }

        final List<AnimationBezierKeyPastePlan.AttributePastePlan> attrPlans = new ArrayList<>();
        final List<AnimationBezierKeyPastePlan.UnmatchedParameter> unmatched = new ArrayList<>();

        for (final Map.Entry<String, List<AnimationPasteKeyEntry>> group : grouped.entrySet()) {
            final AnimationBezierKeyPastePlanRequest.TargetAttribute target = resolvedTargets.get(group.getKey());
            final List<AnimationPasteKeyEntry> groupEntries = group.getValue();
            planTargetGroup(request, target, groupEntries, sceneStart, sceneEnd, attrPlans, unmatched, issues);
        }

        return new AnimationBezierKeyPastePlan(request.offsetFrame(), attrPlans, unmatched, issues);
    }

    private static void planTargetGroup(
            final AnimationBezierKeyPastePlanRequest request,
            final AnimationBezierKeyPastePlanRequest.TargetAttribute target,
            final List<AnimationPasteKeyEntry> groupEntries,
            final int sceneStart,
            final int sceneEnd,
            final List<AnimationBezierKeyPastePlan.AttributePastePlan> attrPlans,
            final List<AnimationBezierKeyPastePlan.UnmatchedParameter> unmatched,
            final List<AnimationTimelineEditIssue> issues) {
        final AnimationPasteMissingParameterPolicy policy = request.missingParameterPolicy();
        boolean requiresCreation = false;
        boolean requiresActivation = false;

        if (!target.attributeExists()) {
            if (target.parameterId().isPresent()
                    && target.parameterDefinedInModel()
                    && policy != AnimationPasteMissingParameterPolicy.FAIL_ON_MISSING_ATTRIBUTE) {
                requiresCreation = true;
            } else if (target.parameterId().isPresent() && !target.parameterDefinedInModel()) {
                final ParameterId pid = target.parameterId().get();
                if (policy == AnimationPasteMissingParameterPolicy.SKIP_UNDEFINED_PARAMETER) {
                    unmatched.add(new AnimationBezierKeyPastePlan.UnmatchedParameter(
                            target.trackGuid(), pid, "Parameter is not defined on target model: " + pid.value()));
                    return;
                }
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.PARAMETER_NOT_DEFINED,
                        Optional.of(target.trackGuid()),
                        target.attributeGuid(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Parameter is not defined on target model: " + pid.value()));
                return;
            } else {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_NOT_FOUND,
                        Optional.of(target.trackGuid()),
                        target.attributeGuid(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Target attribute does not exist on track " + target.trackGuid()));
                return;
            }
        } else if (!target.attributeActive()) {
            if (policy != AnimationPasteMissingParameterPolicy.FAIL_ON_MISSING_ATTRIBUTE) {
                requiresActivation = true;
            }
        }

        if (!target.trackEditable()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.TRACK_LOCKED,
                    Optional.of(target.trackGuid()),
                    target.attributeGuid(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Target track is locked (not editable): " + target.trackGuid()));
        }
        if (target.attributeExists() && !target.attributeEditable()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_LOCKED,
                    Optional.of(target.trackGuid()),
                    target.attributeGuid(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Target attribute is locked (not editable): "
                            + target.attributeGuid().orElse("")));
        }
        if (target.kind() == AnimationAttributeKind.OTHER) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.UNSUPPORTED_ATTRIBUTE_KIND,
                    Optional.of(target.trackGuid()),
                    target.attributeGuid(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Unsupported attribute kind OTHER"));
            return;
        }

        final int trackStart = target.trackStartFrame();
        final int trackEnd = trackStart + target.trackDurationFrames();
        final int offset = request.offsetFrame();

        final Map<Integer, PastedNode> pastedByTargetFrame = new LinkedHashMap<>();
        int minTargetFrame = Integer.MAX_VALUE;
        int maxTargetFrame = Integer.MIN_VALUE;

        for (final AnimationPasteKeyEntry entry : groupEntries) {
            final int targetFrame;
            try {
                targetFrame = Math.addExact(entry.sourceFrame(), offset);
            } catch (final ArithmeticException overflow) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                        Optional.of(target.trackGuid()),
                        target.attributeGuid(),
                        OptionalInt.of(entry.sourceFrame()),
                        OptionalInt.empty(),
                        "Target frame overflows integer bounds"));
                continue;
            }

            if (pastedByTargetFrame.containsKey(targetFrame)) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION,
                        Optional.of(target.trackGuid()),
                        target.attributeGuid(),
                        OptionalInt.of(entry.sourceFrame()),
                        OptionalInt.of(targetFrame),
                        "Duplicate pasted keyframe at target frame " + targetFrame));
                continue;
            }
            if (targetFrame < sceneStart || targetFrame > sceneEnd) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                        Optional.of(target.trackGuid()),
                        target.attributeGuid(),
                        OptionalInt.of(entry.sourceFrame()),
                        OptionalInt.of(targetFrame),
                        "Target frame " + targetFrame + " is outside scene [" + sceneStart + ", " + sceneEnd + "]"));
            }
            if (targetFrame < trackStart || targetFrame > trackEnd) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_TRACK_BOUNDS,
                        Optional.of(target.trackGuid()),
                        target.attributeGuid(),
                        OptionalInt.of(entry.sourceFrame()),
                        OptionalInt.of(targetFrame),
                        "Target frame " + targetFrame + " is outside track [" + trackStart + ", " + trackEnd + "]"));
            }

            if (target.kind() == AnimationAttributeKind.POINT) {
                if (entry.pointValue().isEmpty()) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.UNSUPPORTED_ATTRIBUTE_KIND,
                            Optional.of(target.trackGuid()),
                            target.attributeGuid(),
                            OptionalInt.of(entry.sourceFrame()),
                            OptionalInt.of(targetFrame),
                            "POINT attribute requires pointValue payload"));
                    continue;
                }
            } else {
                if (entry.value().isEmpty()) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.UNSUPPORTED_ATTRIBUTE_KIND,
                            Optional.of(target.trackGuid()),
                            target.attributeGuid(),
                            OptionalInt.of(entry.sourceFrame()),
                            OptionalInt.of(targetFrame),
                            "Scalar attribute requires scalar value payload"));
                    continue;
                }
                final double v = entry.value().getAsDouble();
                if (target.rangeMin().isPresent() && v < target.rangeMin().getAsDouble() - RANGE_EPS) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.VALUE_OUT_OF_RANGE,
                            Optional.of(target.trackGuid()),
                            target.attributeGuid(),
                            OptionalInt.of(entry.sourceFrame()),
                            OptionalInt.of(targetFrame),
                            "Value " + v + " is below rangeMin "
                                    + target.rangeMin().getAsDouble()));
                }
                if (target.rangeMax().isPresent() && v > target.rangeMax().getAsDouble() + RANGE_EPS) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.VALUE_OUT_OF_RANGE,
                            Optional.of(target.trackGuid()),
                            target.attributeGuid(),
                            OptionalInt.of(entry.sourceFrame()),
                            OptionalInt.of(targetFrame),
                            "Value " + v + " exceeds rangeMax "
                                    + target.rangeMax().getAsDouble()));
                }
            }

            minTargetFrame = Math.min(minTargetFrame, targetFrame);
            maxTargetFrame = Math.max(maxTargetFrame, targetFrame);
            pastedByTargetFrame.put(targetFrame, new PastedNode(targetFrame, entry));
        }

        if (pastedByTargetFrame.isEmpty()) {
            return;
        }

        // Build merged timeline of surviving existing keys + pasted keys
        final List<Integer> framesToRemove = new ArrayList<>();
        final Map<Integer, MergedKey> mergedByFrame = new HashMap<>();

        for (final AnimationKeyframe existing : target.existingKeyframes()) {
            final int f = existing.frame();
            if (pastedByTargetFrame.containsKey(f)) {
                // Overwritten by pasted key at exact same frame
                continue;
            }
            if (request.replaceExistingInRange() && f >= minTargetFrame && f <= maxTargetFrame) {
                framesToRemove.add(f);
                continue;
            }
            mergedByFrame.put(
                    f,
                    new MergedKey(
                            f,
                            false,
                            existing.value().isPresent() ? existing.value().getAsDouble() : 0.0,
                            existing.pointValue().orElse(null),
                            existing.curveType().orElse(null),
                            existing.inHandle().orElse(null),
                            existing.outHandle().orElse(null),
                            existing.forceFixSmoothHandle(),
                            existing.pointCorner(),
                            null));
        }

        for (final PastedNode pasted : pastedByTargetFrame.values()) {
            final AnimationPasteKeyEntry entry = pasted.entry;
            final AnimationBezierHandle shiftedOut = entry.outHandle()
                    .map(h -> new AnimationBezierHandle(h.frame() + offset, h.value(), h.corner()))
                    .orElse(null);
            mergedByFrame.put(
                    pasted.targetFrame,
                    new MergedKey(
                            pasted.targetFrame,
                            true,
                            entry.value().isPresent() ? entry.value().getAsDouble() : 0.0,
                            entry.pointValue().orElse(null),
                            entry.outgoingCurveType().orElse(AnimationCurveType.LINEAR),
                            null,
                            shiftedOut,
                            entry.forceFixSmoothHandle(),
                            entry.pointCorner(),
                            entry));
        }

        final List<MergedKey> merged = new ArrayList<>(mergedByFrame.values());
        merged.sort(Comparator.comparingInt(k -> k.frame));

        // Apply incoming segments and track adjacent existing keyframe updates
        final Map<Integer, AnimationBezierKeyPastePlan.AdjacentHandleUpdate> adjacentUpdates = new LinkedHashMap<>();

        if (target.kind() == AnimationAttributeKind.FLOAT) {
            for (int i = 0; i < merged.size(); i++) {
                final MergedKey curr = merged.get(i);
                if (!curr.pasted || curr.sourceEntry.incomingSegment().isEmpty()) {
                    continue;
                }
                final AnimationIncomingSegment seg =
                        curr.sourceEntry.incomingSegment().get();
                if (i == 0) {
                    // No predecessor; preserve shifted inHandle if explicitly provided
                    if (seg.inHandle().isPresent()) {
                        final AnimationBezierHandle h = seg.inHandle().get();
                        curr.inHandle = new AnimationBezierHandle(h.frame() + offset, h.value(), h.corner());
                    }
                    continue;
                }
                final MergedKey prev = merged.get(i - 1);
                final AnimationCurveType segType =
                        seg.easingPreset().isPresent() ? AnimationCurveType.BEZIER : seg.curveType();
                prev.curveType = segType;
                prev.touched = true;

                if (seg.easingPreset().isPresent()) {
                    final AnimationBezierHandlePair pair = seg.easingPreset()
                            .get()
                            .mapHandles(prev.frame, prev.scalarValue, curr.frame, curr.scalarValue);
                    prev.outHandle = pair.outHandle();
                    curr.inHandle = pair.inHandle();
                } else if ((seg.restrictedThirds() || request.bezierRestricted()) && isBezierOrSmooth(segType)) {
                    final double dt = (double) curr.frame - (double) prev.frame;
                    final double dv = curr.scalarValue - prev.scalarValue;
                    final double outVal = seg.prevOutHandle()
                            .map(AnimationBezierHandle::value)
                            .orElse(prev.scalarValue + dv / 3.0);
                    final double inVal = seg.inHandle()
                            .map(AnimationBezierHandle::value)
                            .orElse(prev.scalarValue + (2.0 * dv) / 3.0);
                    prev.outHandle = new AnimationBezierHandle(
                            (float) (prev.frame + dt / 3.0),
                            outVal,
                            seg.prevOutHandle()
                                    .map(AnimationBezierHandle::corner)
                                    .orElse(false));
                    curr.inHandle = new AnimationBezierHandle(
                            (float) (prev.frame + (2.0 * dt) / 3.0),
                            inVal,
                            seg.inHandle().map(AnimationBezierHandle::corner).orElse(false));
                } else if (isBezierOrSmooth(segType)) {
                    if (seg.prevOutHandle().isPresent()) {
                        final AnimationBezierHandle h = seg.prevOutHandle().get();
                        prev.outHandle = new AnimationBezierHandle(h.frame() + offset, h.value(), h.corner());
                    }
                    if (seg.inHandle().isPresent()) {
                        final AnimationBezierHandle h = seg.inHandle().get();
                        curr.inHandle = new AnimationBezierHandle(h.frame() + offset, h.value(), h.corner());
                    }
                }

                if (!prev.pasted) {
                    adjacentUpdates.put(
                            prev.frame,
                            new AnimationBezierKeyPastePlan.AdjacentHandleUpdate(
                                    prev.frame,
                                    Optional.ofNullable(prev.curveType),
                                    Optional.ofNullable(prev.outHandle)));
                }
            }

            // Validate Bezier monotonicity across every segment touched by a pasted or updated key
            for (int i = 0; i < merged.size() - 1; i++) {
                final MergedKey k0 = merged.get(i);
                final MergedKey k1 = merged.get(i + 1);
                if (!k0.pasted && !k1.pasted && !k0.touched && !k1.touched) {
                    continue;
                }
                final AnimationCurveType effectiveType =
                        k0.curveType != null ? k0.curveType : AnimationCurveType.LINEAR;
                if (!isBezierOrSmooth(effectiveType)) {
                    continue;
                }
                if (k0.outHandle != null
                        && (k0.outHandle.frame() < k0.frame - MONOTONIC_EPS
                                || k0.outHandle.frame() > k1.frame + MONOTONIC_EPS)) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                            Optional.of(target.trackGuid()),
                            target.attributeGuid(),
                            k0.sourceEntry != null
                                    ? OptionalInt.of(k0.sourceEntry.sourceFrame())
                                    : OptionalInt.of(k0.frame),
                            OptionalInt.of(k0.frame),
                            "Outgoing Bezier handle frame "
                                    + k0.outHandle.frame()
                                    + " is outside pasted interval ["
                                    + k0.frame
                                    + ", "
                                    + k1.frame
                                    + "]"));
                }
                if (k1.inHandle != null
                        && (k1.inHandle.frame() < k0.frame - MONOTONIC_EPS
                                || k1.inHandle.frame() > k1.frame + MONOTONIC_EPS)) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                            Optional.of(target.trackGuid()),
                            target.attributeGuid(),
                            k1.sourceEntry != null
                                    ? OptionalInt.of(k1.sourceEntry.sourceFrame())
                                    : OptionalInt.of(k1.frame),
                            OptionalInt.of(k1.frame),
                            "Incoming Bezier handle frame "
                                    + k1.inHandle.frame()
                                    + " is outside pasted interval ["
                                    + k0.frame
                                    + ", "
                                    + k1.frame
                                    + "]"));
                }
            }
        }

        final List<AnimationKeyframe> keyframesToWrite = new ArrayList<>();
        for (final MergedKey mk : merged) {
            if (!mk.pasted) {
                continue;
            }
            keyframesToWrite.add(mk.toKeyframe(target.kind()));
        }

        attrPlans.add(new AnimationBezierKeyPastePlan.AttributePastePlan(
                target.trackGuid(),
                target.attributeGuid(),
                target.parameterId(),
                target.kind(),
                requiresCreation,
                requiresActivation,
                framesToRemove,
                keyframesToWrite,
                List.copyOf(adjacentUpdates.values())));
    }

    private static boolean isBezierOrSmooth(final AnimationCurveType type) {
        return type == AnimationCurveType.BEZIER || type == AnimationCurveType.SMOOTH;
    }

    private record PastedNode(int targetFrame, AnimationPasteKeyEntry entry) {}

    private static final class MergedKey {
        final int frame;
        final boolean pasted;
        final double scalarValue;
        final Point2 pointValue;
        AnimationCurveType curveType;
        AnimationBezierHandle inHandle;
        AnimationBezierHandle outHandle;
        final Optional<Boolean> forceFixSmoothHandle;
        final Optional<Boolean> pointCorner;
        final AnimationPasteKeyEntry sourceEntry;
        boolean touched;

        MergedKey(
                final int frame,
                final boolean pasted,
                final double scalarValue,
                final Point2 pointValue,
                final AnimationCurveType curveType,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle,
                final Optional<Boolean> forceFixSmoothHandle,
                final Optional<Boolean> pointCorner,
                final AnimationPasteKeyEntry sourceEntry) {
            this.frame = frame;
            this.pasted = pasted;
            this.scalarValue = scalarValue;
            this.pointValue = pointValue;
            this.curveType = curveType;
            this.inHandle = inHandle;
            this.outHandle = outHandle;
            this.forceFixSmoothHandle = forceFixSmoothHandle;
            this.pointCorner = pointCorner;
            this.sourceEntry = sourceEntry;
        }

        AnimationKeyframe toKeyframe(final AnimationAttributeKind kind) {
            if (kind == AnimationAttributeKind.POINT) {
                return AnimationKeyframe.point(frame, pointValue.x(), pointValue.y(), pointCorner);
            }
            if (kind == AnimationAttributeKind.INTEGER || curveType == null) {
                return AnimationKeyframe.scalar(frame, scalarValue);
            }
            return AnimationKeyframe.scalar(
                    frame,
                    scalarValue,
                    curveType,
                    Optional.ofNullable(inHandle),
                    Optional.ofNullable(outHandle),
                    forceFixSmoothHandle);
        }
    }
}
