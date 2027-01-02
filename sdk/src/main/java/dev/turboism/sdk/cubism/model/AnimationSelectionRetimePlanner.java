package dev.turboism.sdk.cubism.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** Pure deterministic planner for {@link AnimationCurveTools#planSelectionRetime}. */
final class AnimationSelectionRetimePlanner {

    private static final float MONOTONIC_EPS = 1e-4f;

    private AnimationSelectionRetimePlanner() {}

    static AnimationSelectionRetimePlan plan(final AnimationSelectionRetimePlanRequest request) {
        Objects.requireNonNull(request, "request");

        final List<AnimationTimelineEditIssue> issues = new ArrayList<>();
        final int sceneStart = request.sceneStartFrame();
        final int sceneEnd = sceneStart + request.sceneDurationFrames();

        final Set<Integer> uniqueMarkerFrames = new LinkedHashSet<>(request.selectedMarkerFrames());
        int totalSelected = uniqueMarkerFrames.size();

        final List<Integer> allSelectedFrames = new ArrayList<>(uniqueMarkerFrames);
        final Map<String, Set<Integer>> uniqueTrackEvents = new LinkedHashMap<>();
        final Map<String, Set<Integer>> uniqueAttrFrames = new LinkedHashMap<>();

        for (final AnimationSelectionRetimePlanRequest.TrackInput track : request.tracks()) {
            final Set<Integer> evFrames = new LinkedHashSet<>(track.selectedUserDataEventFrames());
            uniqueTrackEvents.put(track.trackGuid(), evFrames);
            totalSelected += evFrames.size();
            allSelectedFrames.addAll(evFrames);
            for (final AnimationSelectionRetimePlanRequest.AttributeInput attr : track.attributes()) {
                final Set<Integer> kfFrames = new LinkedHashSet<>(attr.selectedFrames());
                uniqueAttrFrames.put(attr.attributeGuid(), kfFrames);
                totalSelected += kfFrames.size();
                allSelectedFrames.addAll(kfFrames);
            }
        }

        if (totalSelected == 0) {
            return new AnimationSelectionRetimePlan(
                    0, request.scaleFactor(), request.fixedEnd(), List.of(), List.of(), List.of(), List.of());
        }

        if (totalSelected > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.BUDGET_EXCEEDED,
                    Optional.empty(),
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Selection retime element count ("
                            + totalSelected
                            + ") exceeds maximum of "
                            + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS));
            return new AnimationSelectionRetimePlan(
                    0, request.scaleFactor(), request.fixedEnd(), List.of(), List.of(), List.of(), issues);
        }

        int anchor = allSelectedFrames.get(0);
        for (final int f : allSelectedFrames) {
            if (request.fixedEnd() == AnimationRetimeAnchor.EARLIEST) {
                if (f < anchor) {
                    anchor = f;
                }
            } else {
                if (f > anchor) {
                    anchor = f;
                }
            }
        }

        final List<AnimationSelectionRetimePlan.EventMove> markerMoves =
                planSceneMarkers(request, uniqueMarkerFrames, anchor, sceneStart, sceneEnd, issues);

        final List<AnimationSelectionRetimePlan.AttributePlan> attrPlans = new ArrayList<>();
        final List<AnimationSelectionRetimePlan.TrackEventMove> userDataMoves = new ArrayList<>();

        for (final AnimationSelectionRetimePlanRequest.TrackInput track : request.tracks()) {
            final Set<Integer> selectedEvents = uniqueTrackEvents.getOrDefault(track.trackGuid(), Set.of());
            boolean trackHasSelection = !selectedEvents.isEmpty();
            for (final AnimationSelectionRetimePlanRequest.AttributeInput attr : track.attributes()) {
                if (!uniqueAttrFrames
                        .getOrDefault(attr.attributeGuid(), Set.of())
                        .isEmpty()) {
                    trackHasSelection = true;
                    break;
                }
            }
            if (!trackHasSelection) {
                continue;
            }
            if (!track.editable()) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.TRACK_LOCKED,
                        Optional.of(track.trackGuid()),
                        Optional.empty(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Track is locked (not editable): " + track.trackGuid()));
            }
            final int trackStart = track.startFrame();
            final int trackEnd = trackStart + track.durationFrames();
            planTrackUserDataEvents(
                    track,
                    selectedEvents,
                    anchor,
                    request.scaleFactor(),
                    sceneStart,
                    sceneEnd,
                    trackStart,
                    trackEnd,
                    userDataMoves,
                    issues);

            for (final AnimationSelectionRetimePlanRequest.AttributeInput attr : track.attributes()) {
                final Set<Integer> selectedFrames = uniqueAttrFrames.getOrDefault(attr.attributeGuid(), Set.of());
                if (selectedFrames.isEmpty()) {
                    continue;
                }
                final AnimationSelectionRetimePlan.AttributePlan attrPlan = planAttribute(
                        track.trackGuid(),
                        attr,
                        selectedFrames,
                        anchor,
                        request.scaleFactor(),
                        request.bezierRestricted(),
                        sceneStart,
                        sceneEnd,
                        trackStart,
                        trackEnd,
                        issues);
                if (attrPlan != null) {
                    attrPlans.add(attrPlan);
                }
            }
        }

        return new AnimationSelectionRetimePlan(
                anchor, request.scaleFactor(), request.fixedEnd(), attrPlans, markerMoves, userDataMoves, issues);
    }

    private static List<AnimationSelectionRetimePlan.EventMove> planSceneMarkers(
            final AnimationSelectionRetimePlanRequest request,
            final Set<Integer> selectedMarkerFrames,
            final int anchor,
            final int sceneStart,
            final int sceneEnd,
            final List<AnimationTimelineEditIssue> issues) {
        if (selectedMarkerFrames.isEmpty()) {
            return List.of();
        }
        if (request.lockMarker()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.MARKER_LOCKED,
                    Optional.empty(),
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Scene markers are locked and cannot be retimed"));
        }
        final Map<Integer, String> existing = request.sceneMarkers();
        final Set<Integer> unselectedOccupied = new LinkedHashSet<>();
        for (final Integer frame : existing.keySet()) {
            if (!selectedMarkerFrames.contains(frame)) {
                unselectedOccupied.add(frame);
            }
        }
        final Map<Integer, Integer> targetToSource = new HashMap<>();
        final List<AnimationSelectionRetimePlan.EventMove> moves = new ArrayList<>();
        final List<Integer> sortedSelected =
                selectedMarkerFrames.stream().sorted().toList();
        for (final int src : sortedSelected) {
            final String label = existing.get(src);
            if (label == null) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.MISSING_EVENT,
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.empty(),
                        "Scene marker does not exist at frame " + src));
                continue;
            }
            final OptionalInt scaled = scaleFrame(src, anchor, request.scaleFactor());
            if (scaled.isEmpty()) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.empty(),
                        "Scaled scene marker frame overflows integer bounds from frame " + src));
                continue;
            }
            final int dst = scaled.getAsInt();
            if (dst < sceneStart || dst > sceneEnd) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.of(dst),
                        "Retimed scene marker frame " + dst + " is outside scene [" + sceneStart + ", " + sceneEnd
                                + "]"));
            }
            if (unselectedOccupied.contains(dst) || targetToSource.containsKey(dst)) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.EVENT_COLLISION,
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.of(dst),
                        "Retimed scene marker collides at frame " + dst));
            } else {
                targetToSource.put(dst, src);
                moves.add(new AnimationSelectionRetimePlan.EventMove(src, dst, label));
            }
        }
        return moves;
    }

    private static void planTrackUserDataEvents(
            final AnimationSelectionRetimePlanRequest.TrackInput track,
            final Set<Integer> selectedEvents,
            final int anchor,
            final double scaleFactor,
            final int sceneStart,
            final int sceneEnd,
            final int trackStart,
            final int trackEnd,
            final List<AnimationSelectionRetimePlan.TrackEventMove> moves,
            final List<AnimationTimelineEditIssue> issues) {
        if (selectedEvents.isEmpty()) {
            return;
        }
        final Map<Integer, String> existing = track.userDataEvents();
        final Set<Integer> unselectedOccupied = new LinkedHashSet<>();
        for (final Integer frame : existing.keySet()) {
            if (!selectedEvents.contains(frame)) {
                unselectedOccupied.add(frame);
            }
        }
        final Map<Integer, Integer> targetToSource = new HashMap<>();
        final List<Integer> sortedSelected = selectedEvents.stream().sorted().toList();
        for (final int src : sortedSelected) {
            final String value = existing.get(src);
            if (value == null) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.MISSING_EVENT,
                        Optional.of(track.trackGuid()),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.empty(),
                        "Track user-data event does not exist at frame " + src));
                continue;
            }
            final OptionalInt scaled = scaleFrame(src, anchor, scaleFactor);
            if (scaled.isEmpty()) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                        Optional.of(track.trackGuid()),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.empty(),
                        "Scaled user-data event overflows integer bounds from frame " + src));
                continue;
            }
            final int dst = scaled.getAsInt();
            if (dst < sceneStart || dst > sceneEnd) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                        Optional.of(track.trackGuid()),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.of(dst),
                        "Retimed user-data event frame " + dst + " is outside scene [" + sceneStart + ", " + sceneEnd
                                + "]"));
            }
            if (dst < trackStart || dst > trackEnd) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_TRACK_BOUNDS,
                        Optional.of(track.trackGuid()),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.of(dst),
                        "Retimed user-data event frame " + dst + " is outside track [" + trackStart + ", " + trackEnd
                                + "]"));
            }
            if (unselectedOccupied.contains(dst) || targetToSource.containsKey(dst)) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.EVENT_COLLISION,
                        Optional.of(track.trackGuid()),
                        Optional.empty(),
                        OptionalInt.of(src),
                        OptionalInt.of(dst),
                        "Retimed user-data event collides at frame " + dst));
            } else {
                targetToSource.put(dst, src);
                moves.add(new AnimationSelectionRetimePlan.TrackEventMove(track.trackGuid(), src, dst, value));
            }
        }
    }

    private static AnimationSelectionRetimePlan.AttributePlan planAttribute(
            final String trackGuid,
            final AnimationSelectionRetimePlanRequest.AttributeInput attr,
            final Set<Integer> selectedFrames,
            final int anchor,
            final double scaleFactor,
            final boolean bezierRestricted,
            final int sceneStart,
            final int sceneEnd,
            final int trackStart,
            final int trackEnd,
            final List<AnimationTimelineEditIssue> issues) {
        if (!attr.editable()) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_LOCKED,
                    Optional.of(trackGuid),
                    Optional.of(attr.attributeGuid()),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Attribute is locked (not editable): " + attr.attributeGuid()));
        }
        if (attr.kind() == AnimationAttributeKind.OTHER) {
            issues.add(new AnimationTimelineEditIssue(
                    AnimationTimelineEditIssue.EditIssueCode.UNSUPPORTED_ATTRIBUTE_KIND,
                    Optional.of(trackGuid),
                    Optional.of(attr.attributeGuid()),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    "Unsupported attribute kind OTHER: " + attr.attributeGuid()));
            return null;
        }

        final List<AnimationKeyframe> sorted = new ArrayList<>(attr.keyframes());
        sorted.sort(Comparator.comparingInt(AnimationKeyframe::frame));
        final Map<Integer, AnimationKeyframe> existingByFrame = new HashMap<>();
        for (final AnimationKeyframe kf : sorted) {
            existingByFrame.put(kf.frame(), kf);
        }

        for (final int selFrame : selectedFrames) {
            if (!existingByFrame.containsKey(selFrame)) {
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.MISSING_KEYFRAME,
                        Optional.of(trackGuid),
                        Optional.of(attr.attributeGuid()),
                        OptionalInt.of(selFrame),
                        OptionalInt.empty(),
                        "Selected keyframe does not exist at frame " + selFrame));
            }
        }

        final List<WorkingKey> working = new ArrayList<>(sorted.size());
        final List<Integer> framesToRemove = new ArrayList<>();
        for (final AnimationKeyframe kf : sorted) {
            final boolean selected = selectedFrames.contains(kf.frame());
            int newFrame = kf.frame();
            if (selected) {
                final OptionalInt scaled = scaleFrame(kf.frame(), anchor, scaleFactor);
                if (scaled.isEmpty()) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                            Optional.of(trackGuid),
                            Optional.of(attr.attributeGuid()),
                            OptionalInt.of(kf.frame()),
                            OptionalInt.empty(),
                            "Scaled keyframe overflows integer bounds from frame " + kf.frame()));
                    continue;
                }
                newFrame = scaled.getAsInt();
                if (newFrame < sceneStart || newFrame > sceneEnd) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                            Optional.of(trackGuid),
                            Optional.of(attr.attributeGuid()),
                            OptionalInt.of(kf.frame()),
                            OptionalInt.of(newFrame),
                            "Retimed keyframe frame " + newFrame + " is outside scene [" + sceneStart + ", " + sceneEnd
                                    + "]"));
                }
                if (newFrame < trackStart || newFrame > trackEnd) {
                    issues.add(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.OUT_OF_TRACK_BOUNDS,
                            Optional.of(trackGuid),
                            Optional.of(attr.attributeGuid()),
                            OptionalInt.of(kf.frame()),
                            OptionalInt.of(newFrame),
                            "Retimed keyframe frame " + newFrame + " is outside track [" + trackStart + ", " + trackEnd
                                    + "]"));
                }
                if (newFrame != kf.frame()) {
                    framesToRemove.add(kf.frame());
                }
            }
            AnimationBezierHandle inH = kf.inHandle().orElse(null);
            AnimationBezierHandle outH = kf.outHandle().orElse(null);
            if (selected && attr.kind() == AnimationAttributeKind.FLOAT) {
                if (inH != null) {
                    inH = scaleHandle(inH, anchor, scaleFactor);
                }
                if (outH != null) {
                    outH = scaleHandle(outH, anchor, scaleFactor);
                }
            }
            working.add(new WorkingKey(
                    kf.frame(), newFrame, selected, kf, kf.curveType().orElse(null), inH, outH));
        }

        // Strict chronological ordering and collision rejection (no silent collapse)
        boolean hasCollision = false;
        for (int i = 0; i < working.size() - 1; i++) {
            final WorkingKey left = working.get(i);
            final WorkingKey right = working.get(i + 1);
            if (left.newFrame >= right.newFrame) {
                hasCollision = true;
                final int conflictSrc = left.selected ? left.origFrame : right.origFrame;
                final int conflictDst = left.selected ? left.newFrame : right.newFrame;
                issues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION,
                        Optional.of(trackGuid),
                        Optional.of(attr.attributeGuid()),
                        OptionalInt.of(conflictSrc),
                        OptionalInt.of(conflictDst),
                        "Keyframe collision or order inversion between source frames "
                                + left.origFrame
                                + " (-> "
                                + left.newFrame
                                + ") and "
                                + right.origFrame
                                + " (-> "
                                + right.newFrame
                                + ")"));
            }
        }

        // Bezier handle recomputation (preset / restricted thirds) & strict monotonicity validation
        if (!hasCollision && attr.kind() == AnimationAttributeKind.FLOAT) {
            for (int i = 0; i < working.size() - 1; i++) {
                final WorkingKey k0 = working.get(i);
                final WorkingKey k1 = working.get(i + 1);
                if (!k0.selected && !k1.selected) {
                    continue;
                }
                final double v0 = k0.original.value().orElse(0.0);
                final double v1 = k1.original.value().orElse(0.0);
                final AnimationEasingPreset preset =
                        attr.intervalPresetsByStartFrame().get(k0.origFrame);
                if (preset != null) {
                    final AnimationBezierHandlePair mapped = preset.mapHandles(k0.newFrame, v0, k1.newFrame, v1);
                    k0.curveType = AnimationCurveType.BEZIER;
                    k0.outHandle = mapped.outHandle();
                    k1.inHandle = mapped.inHandle();
                    continue;
                }
                final AnimationCurveType effectiveType =
                        k0.curveType != null ? k0.curveType : AnimationCurveType.LINEAR;
                if (effectiveType == AnimationCurveType.BEZIER || effectiveType == AnimationCurveType.SMOOTH) {
                    if (bezierRestricted) {
                        final double dt = (double) k1.newFrame - (double) k0.newFrame;
                        final double dv = v1 - v0;
                        final double outVal = k0.outHandle != null ? k0.outHandle.value() : v0 + dv / 3.0;
                        final double inVal = k1.inHandle != null ? k1.inHandle.value() : v0 + (2.0 * dv) / 3.0;
                        k0.outHandle = new AnimationBezierHandle(
                                (float) (k0.newFrame + dt / 3.0),
                                outVal,
                                k0.outHandle != null && k0.outHandle.corner());
                        k1.inHandle = new AnimationBezierHandle(
                                (float) (k0.newFrame + (2.0 * dt) / 3.0),
                                inVal,
                                k1.inHandle != null && k1.inHandle.corner());
                    } else {
                        if (k0.outHandle != null
                                && (k0.outHandle.frame() < k0.newFrame - MONOTONIC_EPS
                                        || k0.outHandle.frame() > k1.newFrame + MONOTONIC_EPS)) {
                            issues.add(new AnimationTimelineEditIssue(
                                    AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                                    Optional.of(trackGuid),
                                    Optional.of(attr.attributeGuid()),
                                    OptionalInt.of(k0.origFrame),
                                    OptionalInt.of(k0.newFrame),
                                    "Outgoing Bezier handle frame "
                                            + k0.outHandle.frame()
                                            + " is outside interval ["
                                            + k0.newFrame
                                            + ", "
                                            + k1.newFrame
                                            + "]"));
                        }
                        if (k1.inHandle != null
                                && (k1.inHandle.frame() < k0.newFrame - MONOTONIC_EPS
                                        || k1.inHandle.frame() > k1.newFrame + MONOTONIC_EPS)) {
                            issues.add(new AnimationTimelineEditIssue(
                                    AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE,
                                    Optional.of(trackGuid),
                                    Optional.of(attr.attributeGuid()),
                                    OptionalInt.of(k1.origFrame),
                                    OptionalInt.of(k1.newFrame),
                                    "Incoming Bezier handle frame "
                                            + k1.inHandle.frame()
                                            + " is outside interval ["
                                            + k0.newFrame
                                            + ", "
                                            + k1.newFrame
                                            + "]"));
                        }
                    }
                }
            }
        }

        final List<AnimationKeyframe> resulting = new ArrayList<>(working.size());
        int movedCount = 0;
        for (final WorkingKey wk : working) {
            if (wk.selected) {
                movedCount++;
            }
            resulting.add(wk.toKeyframe(attr.kind()));
        }
        return new AnimationSelectionRetimePlan.AttributePlan(
                trackGuid, attr.attributeGuid(), attr.kind(), framesToRemove, resulting, movedCount);
    }

    private static OptionalInt scaleFrame(final int frame, final int anchor, final double scaleFactor) {
        final double scaled = (double) anchor + ((double) frame - (double) anchor) * scaleFactor;
        if (!Double.isFinite(scaled)) {
            return OptionalInt.empty();
        }
        final long rounded = Math.round(scaled);
        if (rounded < Integer.MIN_VALUE || rounded > Integer.MAX_VALUE) {
            return OptionalInt.empty();
        }
        return OptionalInt.of((int) rounded);
    }

    private static AnimationBezierHandle scaleHandle(
            final AnimationBezierHandle handle, final int anchor, final double scaleFactor) {
        final double scaledFrame = (double) anchor + ((double) handle.frame() - (double) anchor) * scaleFactor;
        return new AnimationBezierHandle((float) scaledFrame, handle.value(), handle.corner());
    }

    private static final class WorkingKey {
        final int origFrame;
        final int newFrame;
        final boolean selected;
        final AnimationKeyframe original;
        AnimationCurveType curveType;
        AnimationBezierHandle inHandle;
        AnimationBezierHandle outHandle;

        WorkingKey(
                final int origFrame,
                final int newFrame,
                final boolean selected,
                final AnimationKeyframe original,
                final AnimationCurveType curveType,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle) {
            this.origFrame = origFrame;
            this.newFrame = newFrame;
            this.selected = selected;
            this.original = original;
            this.curveType = curveType;
            this.inHandle = inHandle;
            this.outHandle = outHandle;
        }

        AnimationKeyframe toKeyframe(final AnimationAttributeKind kind) {
            if (kind == AnimationAttributeKind.POINT) {
                final Point2 pt = original.pointValue().orElseThrow();
                return AnimationKeyframe.point(newFrame, pt.x(), pt.y(), original.pointCorner());
            }
            final double val = original.value().orElseThrow();
            if (kind == AnimationAttributeKind.INTEGER || curveType == null) {
                return AnimationKeyframe.scalar(newFrame, val);
            }
            return AnimationKeyframe.scalar(
                    newFrame,
                    val,
                    curveType,
                    Optional.ofNullable(inHandle),
                    Optional.ofNullable(outHandle),
                    original.forceFixSmoothHandle());
        }
    }
}
