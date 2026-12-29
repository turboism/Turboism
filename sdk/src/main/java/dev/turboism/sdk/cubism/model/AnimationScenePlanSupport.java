package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlanRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Default pure-projection plan builders for {@link AnimationScene}. */
final class AnimationScenePlanSupport {

    private AnimationScenePlanSupport() {}

    static AnimationSelectionRetimePlan planSelectionRetime(
            final AnimationScene scene, final AnimationSelectionRetimeRequest request) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(request, "request");

        final List<AnimationTimelineEditIssue> resolutionIssues = new ArrayList<>();
        final Map<String, AnimationTrack> tracksByGuid = new LinkedHashMap<>();
        final Map<String, AnimationTrack> attrOwnerByGuid = new LinkedHashMap<>();
        final Map<String, AnimationAttribute> attrsByGuid = new LinkedHashMap<>();
        collectTracks(scene.tracks(), tracksByGuid, attrOwnerByGuid, attrsByGuid);

        for (final String attrGuid : request.selectedKeyframesByAttributeGuid().keySet()) {
            if (!attrsByGuid.containsKey(attrGuid)) {
                resolutionIssues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_NOT_FOUND,
                        Optional.empty(),
                        Optional.of(attrGuid),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Animation attribute not found in scene: " + attrGuid));
            }
        }
        for (final String trackGuid :
                request.selectedUserDataEventFramesByTrackGuid().keySet()) {
            if (!tracksByGuid.containsKey(trackGuid)) {
                resolutionIssues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.TRACK_NOT_FOUND,
                        Optional.of(trackGuid),
                        Optional.empty(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Animation track not found in scene: " + trackGuid));
            }
        }

        final List<AnimationSelectionRetimePlanRequest.TrackInput> trackInputs = new ArrayList<>();
        for (final AnimationTrack track : tracksByGuid.values()) {
            final List<Integer> selectedEvents =
                    request.selectedUserDataEventFramesByTrackGuid().getOrDefault(track.guid(), List.of());
            final List<AnimationSelectionRetimePlanRequest.AttributeInput> attrInputs = new ArrayList<>();
            for (final AnimationAttribute attr : track.attributes()) {
                final List<Integer> selectedFrames =
                        request.selectedKeyframesByAttributeGuid().getOrDefault(attr.guid(), List.of());
                if (selectedFrames.isEmpty()) {
                    continue;
                }
                final Map<Integer, AnimationEasingPreset> presets =
                        request.intervalPresetsByAttributeGuid().getOrDefault(attr.guid(), Map.of());
                attrInputs.add(new AnimationSelectionRetimePlanRequest.AttributeInput(
                        attr.guid(), attr.kind(), attr.editable(), attr.keyframes(), selectedFrames, presets));
            }
            if (selectedEvents.isEmpty() && attrInputs.isEmpty()) {
                continue;
            }
            trackInputs.add(new AnimationSelectionRetimePlanRequest.TrackInput(
                    track.guid(),
                    track.startFrame(),
                    track.durationFrames(),
                    track.editable(),
                    attrInputs,
                    track.userDataEvents(),
                    selectedEvents));
        }

        boolean lockMarker = false;
        try {
            lockMarker = scene.lockMarker();
        } catch (final UnsupportedOperationException ignored) {
            // Scene implementation does not expose marker lock; default unlocked.
        }
        boolean bezierRestricted = false;
        try {
            bezierRestricted = scene.bezierRestricted();
        } catch (final UnsupportedOperationException ignored) {
            // Scene implementation does not expose bezierRestricted; default unrestricted.
        }

        final AnimationSelectionRetimePlan basePlan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        scene.startFrame(),
                        scene.durationFrames(),
                        lockMarker,
                        bezierRestricted,
                        scene.markers(),
                        request.selectedMarkerFrames(),
                        trackInputs,
                        request.fixedEnd(),
                        request.scaleFactor()));

        if (resolutionIssues.isEmpty()) {
            return basePlan;
        }
        final List<AnimationTimelineEditIssue> combined = new ArrayList<>(resolutionIssues);
        combined.addAll(basePlan.issues());
        return new AnimationSelectionRetimePlan(
                basePlan.anchorFrame(),
                basePlan.scaleFactor(),
                basePlan.fixedEnd(),
                basePlan.attributePlans(),
                basePlan.markerMoves(),
                basePlan.userDataEventMoves(),
                combined);
    }

    static AnimationBezierKeyPastePlan planBezierKeyPaste(
            final AnimationScene scene, final AnimationBezierKeyPasteRequest request) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(request, "request");

        final Map<String, AnimationTrack> tracksByGuid = new LinkedHashMap<>();
        final Map<String, AnimationTrack> attrOwnerByGuid = new LinkedHashMap<>();
        final Map<String, AnimationAttribute> attrsByGuid = new LinkedHashMap<>();
        collectTracks(scene.tracks(), tracksByGuid, attrOwnerByGuid, attrsByGuid);

        final List<AnimationTimelineEditIssue> resolutionIssues = new ArrayList<>();
        final Map<String, AnimationBezierKeyPastePlanRequest.TargetAttribute> targets = new LinkedHashMap<>();

        for (final AnimationPasteKeyEntry entry : request.entries()) {
            final AnimationTrack track = tracksByGuid.get(entry.trackGuid());
            if (track == null) {
                resolutionIssues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.TRACK_NOT_FOUND,
                        Optional.of(entry.trackGuid()),
                        entry.attributeGuid(),
                        OptionalInt.of(entry.sourceFrame()),
                        OptionalInt.empty(),
                        "Animation track not found in scene: " + entry.trackGuid()));
                continue;
            }
            AnimationAttribute matched = null;
            if (entry.attributeGuid().isPresent()) {
                matched = attrsByGuid.get(entry.attributeGuid().get());
                if (matched != null && attrOwnerByGuid.get(matched.guid()) != track) {
                    matched = null;
                }
            }
            if (matched == null && entry.parameterId().isPresent()) {
                final ParameterId wanted = entry.parameterId().get();
                for (final AnimationAttribute candidate : track.attributes()) {
                    if (candidate.parameterId().isPresent()
                            && candidate.parameterId().get().equals(wanted)) {
                        matched = candidate;
                        break;
                    }
                }
            }
            if (matched != null) {
                final String key = track.guid() + "\0attr:" + matched.guid();
                targets.putIfAbsent(
                        key,
                        new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                                track.guid(),
                                Optional.of(matched.guid()),
                                matched.parameterId(),
                                matched.kind(),
                                track.startFrame(),
                                track.durationFrames(),
                                track.editable(),
                                matched.editable(),
                                matched.active(),
                                true,
                                matched.parameterId().isPresent(),
                                OptionalDouble.empty(),
                                OptionalDouble.empty(),
                                matched.keyframes()));
            } else if (entry.parameterId().isPresent()) {
                final ParameterId pid = entry.parameterId().get();
                final String key = track.guid() + "\0param:" + pid.value();
                targets.putIfAbsent(
                        key,
                        new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                                track.guid(),
                                Optional.empty(),
                                Optional.of(pid),
                                AnimationAttributeKind.FLOAT,
                                track.startFrame(),
                                track.durationFrames(),
                                track.editable(),
                                true,
                                false,
                                false,
                                false,
                                OptionalDouble.empty(),
                                OptionalDouble.empty(),
                                List.of()));
            }
        }

        boolean bezierRestricted = false;
        try {
            bezierRestricted = scene.bezierRestricted();
        } catch (final UnsupportedOperationException ignored) {
            // Scene implementation does not expose bezierRestricted; default unrestricted.
        }

        final AnimationBezierKeyPastePlan basePlan =
                AnimationCurveTools.planBezierKeyPaste(new AnimationBezierKeyPastePlanRequest(
                        scene.startFrame(),
                        scene.durationFrames(),
                        bezierRestricted,
                        request.offsetFrame(),
                        request.replaceExistingInRange(),
                        request.missingParameterPolicy(),
                        List.copyOf(targets.values()),
                        request.entries()));

        if (resolutionIssues.isEmpty()) {
            return basePlan;
        }
        final List<AnimationTimelineEditIssue> combined = new ArrayList<>(resolutionIssues);
        combined.addAll(basePlan.issues());
        return new AnimationBezierKeyPastePlan(
                basePlan.offsetFrame(), basePlan.attributePlans(), basePlan.unmatchedParameters(), combined);
    }

    static AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(
            final AnimationScene scene, final AnimationCyclicPhaseOffsetRequest request) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(request, "request");

        final Map<String, AnimationTrack> tracksByGuid = new LinkedHashMap<>();
        final Map<String, AnimationTrack> attrOwnerByGuid = new LinkedHashMap<>();
        final Map<String, AnimationAttribute> attrsByGuid = new LinkedHashMap<>();
        collectTracks(scene.tracks(), tracksByGuid, attrOwnerByGuid, attrsByGuid);

        final List<AnimationTimelineEditIssue> resolutionIssues = new ArrayList<>();
        final List<AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute> targets = new ArrayList<>();
        for (final String attrGuid : request.attributeGuids()) {
            final AnimationAttribute attr = attrsByGuid.get(attrGuid);
            final AnimationTrack track = attrOwnerByGuid.get(attrGuid);
            if (attr == null || track == null) {
                resolutionIssues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_NOT_FOUND,
                        Optional.empty(),
                        Optional.of(attrGuid),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Animation attribute not found in scene: " + attrGuid));
                continue;
            }
            targets.add(new AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute(
                    track.guid(),
                    track.startFrame(),
                    track.durationFrames(),
                    track.editable(),
                    attr.guid(),
                    attr.kind(),
                    attr.editable(),
                    attr.keyframes()));
        }

        final AnimationCyclicPhaseOffsetPlan basePlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        scene.startFrame(),
                        scene.durationFrames(),
                        request.loopStartFrame(),
                        request.loopEndFrame(),
                        request.basePhaseOffsetFrames(),
                        request.cascadeStepFrames(),
                        request.unclosedLoopPolicy(),
                        request.autoCloseAnchor(),
                        targets));

        if (resolutionIssues.isEmpty()) {
            return basePlan;
        }
        final List<AnimationTimelineEditIssue> combined = new ArrayList<>(resolutionIssues);
        combined.addAll(basePlan.issues());
        return new AnimationCyclicPhaseOffsetPlan(
                basePlan.loopStartFrame(),
                basePlan.loopEndFrame(),
                basePlan.basePhaseOffsetFrames(),
                basePlan.cascadeStepFrames(),
                basePlan.attributePlans(),
                combined);
    }

    private static void collectTracks(
            final List<AnimationTrack> tracks,
            final Map<String, AnimationTrack> tracksByGuid,
            final Map<String, AnimationTrack> attrOwnerByGuid,
            final Map<String, AnimationAttribute> attrsByGuid) {
        for (final AnimationTrack track : tracks) {
            tracksByGuid.put(track.guid(), track);
            for (final AnimationAttribute attr : track.attributes()) {
                attrsByGuid.put(attr.guid(), attr);
                attrOwnerByGuid.put(attr.guid(), track);
            }
            collectTracks(track.children(), tracksByGuid, attrOwnerByGuid, attrsByGuid);
        }
    }
}
