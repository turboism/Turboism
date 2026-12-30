package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlanRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlanRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;

/** Atomic multi-track selection retime planning and execution for {@link ProjectedScene}. */
final class ProjectedSceneRetimeSupport {

    private static final String UNDO_LABEL = "Turboism: Retime Selection";
    private static final String PHASE_OFFSET_UNDO_LABEL = "Turboism: Cyclic Phase Offset";

    private final ProjectedScene scene;
    private final EditorTimelineAccessCore core;

    private ProjectedSceneRetimeSupport(final ProjectedScene scene) {
        this.scene = scene;
        this.core = scene.core;
    }

    static AnimationSelectionRetimePlan planSelectionRetime(
            final ProjectedScene scene, final AnimationSelectionRetimeRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation selection retime plan", () -> {
            scene.core.requireCurrent();
            return new ProjectedSceneRetimeSupport(scene).computePlan(request).plan();
        });
    }

    static AnimationSelectionRetimeResult retimeSelection(
            final ProjectedScene scene, final AnimationSelectionRetimeRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation selection retime", () -> {
            scene.core.requireWriteAuthorization();
            scene.core.requireCurrent();
            return new ProjectedSceneRetimeSupport(scene).execute(request);
        });
    }

    static AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(
            final ProjectedScene scene, final AnimationCyclicPhaseOffsetRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation cyclic phase offset plan", () -> {
            scene.core.requireCurrent();
            return new ProjectedSceneRetimeSupport(scene)
                    .computePhaseOffsetPlan(request)
                    .plan();
        });
    }

    static AnimationCyclicPhaseOffsetResult applyCyclicPhaseOffset(
            final ProjectedScene scene, final AnimationCyclicPhaseOffsetRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation cyclic phase offset", () -> {
            scene.core.requireWriteAuthorization();
            scene.core.requireCurrent();
            return new ProjectedSceneRetimeSupport(scene).executePhaseOffset(request);
        });
    }

    private record ComputedPhaseOffset(
            AnimationCyclicPhaseOffsetPlan plan,
            Map<String, ProjectedTrack> trackByGuid,
            Map<String, ProjectedAttribute> attrByGuid) {}

    private ComputedPhaseOffset computePhaseOffsetPlan(final AnimationCyclicPhaseOffsetRequest request) {
        final Map<String, ProjectedTrack> trackByGuid = new LinkedHashMap<>();
        final Map<String, ProjectedTrack> attrOwnerByGuid = new LinkedHashMap<>();
        final Map<String, ProjectedAttribute> attrByGuid = new LinkedHashMap<>();
        collectLiveTracksWithOwners(scene.tracks, trackByGuid, attrOwnerByGuid, attrByGuid);

        final List<AnimationTimelineEditIssue> resolutionIssues = new ArrayList<>();
        final List<AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute> targets = new ArrayList<>();

        for (final String attrGuid : request.attributeGuids()) {
            final ProjectedAttribute pa = attrByGuid.get(attrGuid);
            final ProjectedTrack pt = attrOwnerByGuid.get(attrGuid);
            if (pa == null || pt == null) {
                resolutionIssues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_NOT_FOUND,
                        Optional.empty(),
                        Optional.of(attrGuid),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Animation attribute not found in scene: " + attrGuid));
                continue;
            }
            final int trackStart = readTrackStart(pt.trackSource, pt.startFrame());
            final int trackDuration = readTrackDuration(pt.trackSource, pt.durationFrames());
            final boolean trackEditable = readTrackEditable(pt.trackSource, pt.editable());
            final boolean attrEditable = readAttributeEditable(pa.nativeAttribute(), pa.editable());
            final List<AnimationKeyframe> liveKeys = readLiveKeyframes(pa);
            targets.add(new AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute(
                    pt.guid(), trackStart, trackDuration, trackEditable, pa.guid(), pa.kind(), attrEditable, liveKeys));
        }

        final AnimationCyclicPhaseOffsetPlanRequest planRequest = new AnimationCyclicPhaseOffsetPlanRequest(
                scene.startFrame,
                scene.durationFrames,
                request.loopStartFrame(),
                request.loopEndFrame(),
                request.basePhaseOffsetFrames(),
                request.cascadeStepFrames(),
                request.unclosedLoopPolicy(),
                request.autoCloseAnchor(),
                targets);
        final AnimationCyclicPhaseOffsetPlan basePlan = AnimationCurveTools.planCyclicPhaseOffset(planRequest);
        final AnimationCyclicPhaseOffsetPlan finalPlan;
        if (resolutionIssues.isEmpty()) {
            finalPlan = basePlan;
        } else {
            final List<AnimationTimelineEditIssue> merged = new ArrayList<>(resolutionIssues);
            merged.addAll(basePlan.issues());
            finalPlan = new AnimationCyclicPhaseOffsetPlan(
                    basePlan.loopStartFrame(),
                    basePlan.loopEndFrame(),
                    basePlan.basePhaseOffsetFrames(),
                    basePlan.cascadeStepFrames(),
                    basePlan.attributePlans(),
                    merged);
        }
        return new ComputedPhaseOffset(finalPlan, trackByGuid, attrByGuid);
    }

    private AnimationCyclicPhaseOffsetResult executePhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        final ComputedPhaseOffset computed = computePhaseOffsetPlan(request);
        final AnimationCyclicPhaseOffsetPlan plan = computed.plan();
        if (!plan.isValid()) {
            throw new AnimationTimelineEditException(plan.issues());
        }

        if (plan.attributePlans().isEmpty()) {
            return new AnimationCyclicPhaseOffsetResult(
                    plan.loopStartFrame(),
                    plan.loopEndFrame(),
                    plan.basePhaseOffsetFrames(),
                    plan.cascadeStepFrames(),
                    0,
                    0,
                    0,
                    List.of());
        }

        final List<Supplier<Object>> undoFactories =
                new ArrayList<>(plan.attributePlans().size());
        final Map<String, Object> mutableSequences = new LinkedHashMap<>();
        final Set<Object> formTracksToInvalidate = new LinkedHashSet<>();

        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan attrPlan : plan.attributePlans()) {
            final ProjectedAttribute pa = computed.attrByGuid().get(attrPlan.attributeGuid());
            if (pa == null) {
                throw new IllegalStateException(
                        "Attribute disappeared before cyclic phase offset: " + attrPlan.attributeGuid());
            }
            undoFactories.add(() -> core.handles()
                    .editLifecycle()
                    .simpleUndoCreate()
                    .construct(PHASE_OFFSET_UNDO_LABEL, pa.nativeAttribute(), null));
            if (pa.kind() == AnimationAttributeKind.FLOAT) {
                final Object seq = core.mutableSequence(pa.nativeAttribute());
                if (seq != null) {
                    mutableSequences.put(pa.guid(), seq);
                }
            }
            if (pa.invalidateFormAnimationOnMutation) {
                formTracksToInvalidate.add(pa.trackSource);
            }
        }

        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
        core.writeWithUndos(
                sceneDocument,
                PHASE_OFFSET_UNDO_LABEL,
                undoFactories,
                () -> {
                    final Set<Object> sequencesToUpdate = new LinkedHashSet<>();
                    for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan attrPlan :
                            plan.attributePlans()) {
                        final ProjectedAttribute pa = computed.attrByGuid().get(attrPlan.attributeGuid());
                        final Object nativeAttr = pa.nativeAttribute();
                        for (final int removeFrame : attrPlan.framesToRemove()) {
                            core.handles().trackCurve().attrRemoveValueAuto().invoke(nativeAttr, removeFrame);
                        }
                        for (final AnimationKeyframe kf : attrPlan.resultingKeyframes()) {
                            writeKeyframe(pa, nativeAttr, kf);
                        }
                        final Object sequence = mutableSequences.get(pa.guid());
                        if (sequence != null) {
                            for (final AnimationKeyframe kf : attrPlan.resultingKeyframes()) {
                                if (kf.inHandle().isPresent() || kf.outHandle().isPresent()) {
                                    writeBezierHandles(
                                            pa,
                                            sequence,
                                            kf.frame(),
                                            kf.inHandle().orElse(null),
                                            kf.outHandle().orElse(null));
                                }
                            }
                            sequencesToUpdate.add(sequence);
                        }
                    }
                    for (final Object seq : sequencesToUpdate) {
                        core.handles().trackCurve().mutableSequenceForceUpdate().invoke(seq);
                    }
                    for (final Object trackSrc : formTracksToInvalidate) {
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSrc);
                    }
                },
                () -> verifyPhaseOffsetApplied(plan, computed, mutableSequences));

        final List<AnimationCyclicPhaseOffsetResult.AttributeSummary> summaries =
                new ArrayList<>(plan.attributePlans().size());
        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap : plan.attributePlans()) {
            summaries.add(new AnimationCyclicPhaseOffsetResult.AttributeSummary(
                    ap.trackGuid(),
                    ap.attributeGuid(),
                    ap.appliedOffsetFrames(),
                    ap.movedKeyframes(),
                    ap.boundaryKeyframesInserted(),
                    ap.beforeContinuity(),
                    ap.afterContinuity()));
        }

        return new AnimationCyclicPhaseOffsetResult(
                plan.loopStartFrame(),
                plan.loopEndFrame(),
                plan.basePhaseOffsetFrames(),
                plan.cascadeStepFrames(),
                plan.attributePlans().size(),
                plan.totalMovedKeyframes(),
                plan.totalBoundaryKeyframesInserted(),
                summaries);
    }

    private boolean verifyPhaseOffsetApplied(
            final AnimationCyclicPhaseOffsetPlan plan,
            final ComputedPhaseOffset computed,
            final Map<String, Object> mutableSequences) {
        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan attrPlan : plan.attributePlans()) {
            final ProjectedAttribute pa = computed.attrByGuid().get(attrPlan.attributeGuid());
            final List<Integer> actualFrames = core.keyframeFrames(pa.nativeAttribute());
            if (actualFrames.size() != attrPlan.resultingKeyframes().size()) {
                return false;
            }
            final Object sequence = mutableSequences.get(pa.guid());
            for (final AnimationKeyframe kf : attrPlan.resultingKeyframes()) {
                if (!pa.matchesScalarKeyframe(kf.frame(), kf.value().orElseThrow())) {
                    return false;
                }
                if (pa.kind() == AnimationAttributeKind.FLOAT && sequence != null) {
                    if (kf.curveType().isPresent()
                            && !pa.matchesCurveType(
                                    sequence,
                                    kf.frame(),
                                    core.curveTypeConstant(kf.curveType().get()))) {
                        return false;
                    }
                    if ((kf.inHandle().isPresent() || kf.outHandle().isPresent())
                            && !pa.matchesBezierHandles(
                                    sequence,
                                    kf.frame(),
                                    kf.inHandle().orElse(null),
                                    kf.outHandle().orElse(null))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private void collectLiveTracksWithOwners(
            final List<AnimationTrack> sourceTracks,
            final Map<String, ProjectedTrack> trackByGuid,
            final Map<String, ProjectedTrack> attrOwnerByGuid,
            final Map<String, ProjectedAttribute> attrByGuid) {
        for (final AnimationTrack track : sourceTracks) {
            if (track instanceof ProjectedTrack pt) {
                trackByGuid.put(pt.guid(), pt);
                for (final AnimationAttribute attr : pt.attributes()) {
                    if (attr instanceof ProjectedAttribute pa) {
                        attrByGuid.put(pa.guid(), pa);
                        attrOwnerByGuid.put(pa.guid(), pt);
                    }
                }
            }
            collectLiveTracksWithOwners(track.children(), trackByGuid, attrOwnerByGuid, attrByGuid);
        }
    }

    private record ComputedRetime(
            AnimationSelectionRetimePlan plan,
            Map<String, ProjectedTrack> trackByGuid,
            Map<String, ProjectedAttribute> attrByGuid,
            Map<Integer, String> liveMarkers,
            Map<String, Map<Integer, String>> liveUserDataByTrack) {}

    private ComputedRetime computePlan(final AnimationSelectionRetimeRequest request) {
        final Map<String, ProjectedTrack> trackByGuid = new LinkedHashMap<>();
        final Map<String, ProjectedAttribute> attrByGuid = new LinkedHashMap<>();
        collectLiveTracks(scene.tracks, trackByGuid, attrByGuid);

        final List<AnimationTimelineEditIssue> resolutionIssues = new ArrayList<>();
        for (final String attrGuid : request.selectedKeyframesByAttributeGuid().keySet()) {
            if (!attrByGuid.containsKey(attrGuid)) {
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
            if (!trackByGuid.containsKey(trackGuid)) {
                resolutionIssues.add(new AnimationTimelineEditIssue(
                        AnimationTimelineEditIssue.EditIssueCode.TRACK_NOT_FOUND,
                        Optional.of(trackGuid),
                        Optional.empty(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        "Animation track not found in scene: " + trackGuid));
            }
        }

        final Map<Integer, String> liveMarkers = readLiveMarkers();
        final Map<String, Map<Integer, String>> liveUserDataByTrack = new LinkedHashMap<>();
        final boolean bezierRestricted = readLiveBezierRestricted();
        final boolean lockMarker = readLiveLockMarker();

        final List<AnimationSelectionRetimePlanRequest.TrackInput> trackInputs = new ArrayList<>();
        for (final ProjectedTrack pt : trackByGuid.values()) {
            final List<Integer> selectedEvents =
                    request.selectedUserDataEventFramesByTrackGuid().getOrDefault(pt.guid(), List.of());
            final List<AnimationSelectionRetimePlanRequest.AttributeInput> attrInputs = new ArrayList<>();
            for (final AnimationAttribute a : pt.attributes()) {
                if (!(a instanceof ProjectedAttribute pa)) {
                    continue;
                }
                final List<Integer> selectedFrames =
                        request.selectedKeyframesByAttributeGuid().getOrDefault(pa.guid(), List.of());
                if (selectedFrames.isEmpty()) {
                    continue;
                }
                final Map<Integer, AnimationEasingPreset> presets =
                        request.intervalPresetsByAttributeGuid().getOrDefault(pa.guid(), Map.of());
                final boolean attrEditable = readAttributeEditable(pa.nativeAttribute(), pa.editable());
                final List<AnimationKeyframe> liveKeys = readLiveKeyframes(pa);
                attrInputs.add(new AnimationSelectionRetimePlanRequest.AttributeInput(
                        pa.guid(), pa.kind(), attrEditable, liveKeys, selectedFrames, presets));
            }
            if (selectedEvents.isEmpty() && attrInputs.isEmpty()) {
                continue;
            }
            final int start = readTrackStart(pt.trackSource, pt.startFrame());
            final int duration = readTrackDuration(pt.trackSource, pt.durationFrames());
            final boolean editable = readTrackEditable(pt.trackSource, pt.editable());
            final Map<Integer, String> userData = readTrackUserData(pt.trackSource);
            liveUserDataByTrack.put(pt.guid(), userData);
            trackInputs.add(new AnimationSelectionRetimePlanRequest.TrackInput(
                    pt.guid(), start, duration, editable, attrInputs, userData, selectedEvents));
        }

        final AnimationSelectionRetimePlanRequest planRequest = new AnimationSelectionRetimePlanRequest(
                scene.startFrame,
                scene.durationFrames,
                lockMarker,
                bezierRestricted,
                liveMarkers,
                request.selectedMarkerFrames(),
                trackInputs,
                request.fixedEnd(),
                request.scaleFactor());
        final AnimationSelectionRetimePlan basePlan = AnimationCurveTools.planSelectionRetime(planRequest);
        final AnimationSelectionRetimePlan finalPlan;
        if (resolutionIssues.isEmpty()) {
            finalPlan = basePlan;
        } else {
            final List<AnimationTimelineEditIssue> merged = new ArrayList<>(resolutionIssues);
            merged.addAll(basePlan.issues());
            finalPlan = new AnimationSelectionRetimePlan(
                    basePlan.anchorFrame(),
                    basePlan.scaleFactor(),
                    basePlan.fixedEnd(),
                    List.of(),
                    List.of(),
                    List.of(),
                    merged);
        }
        return new ComputedRetime(finalPlan, trackByGuid, attrByGuid, liveMarkers, liveUserDataByTrack);
    }

    private AnimationSelectionRetimeResult execute(final AnimationSelectionRetimeRequest request) {
        final ComputedRetime computed = computePlan(request);
        final AnimationSelectionRetimePlan plan = computed.plan();
        if (!plan.isValid()) {
            throw new AnimationTimelineEditException(plan.issues());
        }

        final Map<String, Map<Integer, String>> updatedUserDataByTrack = new LinkedHashMap<>();
        final Map<String, List<AnimationSelectionRetimePlan.TrackEventMove>> movesByTrack = new LinkedHashMap<>();
        for (final AnimationSelectionRetimePlan.TrackEventMove move : plan.userDataEventMoves()) {
            movesByTrack
                    .computeIfAbsent(move.trackGuid(), k -> new ArrayList<>())
                    .add(move);
        }
        for (final Map.Entry<String, List<AnimationSelectionRetimePlan.TrackEventMove>> entry :
                movesByTrack.entrySet()) {
            final String trackGuid = entry.getKey();
            final HashMap<Integer, String> updated =
                    new HashMap<>(computed.liveUserDataByTrack().getOrDefault(trackGuid, Map.of()));
            for (final AnimationSelectionRetimePlan.TrackEventMove move : entry.getValue()) {
                updated.remove(move.sourceFrame());
            }
            for (final AnimationSelectionRetimePlan.TrackEventMove move : entry.getValue()) {
                updated.put(move.targetFrame(), move.value());
            }
            updatedUserDataByTrack.put(trackGuid, updated);
        }

        final HashMap<Integer, String> updatedMarkers;
        if (!plan.markerMoves().isEmpty()) {
            updatedMarkers = new HashMap<>(computed.liveMarkers());
            for (final AnimationSelectionRetimePlan.EventMove move : plan.markerMoves()) {
                updatedMarkers.remove(move.sourceFrame());
            }
            for (final AnimationSelectionRetimePlan.EventMove move : plan.markerMoves()) {
                updatedMarkers.put(move.targetFrame(), move.label());
            }
        } else {
            updatedMarkers = null;
        }

        if (plan.attributePlans().isEmpty() && updatedUserDataByTrack.isEmpty() && updatedMarkers == null) {
            return new AnimationSelectionRetimeResult(
                    plan.anchorFrame(), plan.scaleFactor(), plan.fixedEnd(), 0, 0, 0, 0);
        }

        final List<Supplier<Object>> undoFactories = new ArrayList<>();
        final Map<String, Object> mutableSequences = new LinkedHashMap<>();
        final Set<Object> formTracksToInvalidate = new LinkedHashSet<>();

        for (final AnimationSelectionRetimePlan.AttributePlan attrPlan : plan.attributePlans()) {
            final ProjectedAttribute pa = computed.attrByGuid().get(attrPlan.attributeGuid());
            if (pa == null) {
                throw new IllegalStateException("Attribute disappeared before retime: " + attrPlan.attributeGuid());
            }
            undoFactories.add(() -> core.handles()
                    .editLifecycle()
                    .simpleUndoCreate()
                    .construct(UNDO_LABEL, pa.nativeAttribute(), null));
            if (pa.kind() == AnimationAttributeKind.FLOAT) {
                final Object seq = core.mutableSequence(pa.nativeAttribute());
                if (seq != null) {
                    mutableSequences.put(pa.guid(), seq);
                }
            }
            if (pa.invalidateFormAnimationOnMutation) {
                formTracksToInvalidate.add(pa.trackSource);
            }
        }
        for (final String trackGuid : updatedUserDataByTrack.keySet()) {
            final ProjectedTrack pt = computed.trackByGuid().get(trackGuid);
            if (pt == null) {
                throw new IllegalStateException("Track disappeared before retime: " + trackGuid);
            }
            undoFactories.add(() ->
                    core.handles().editLifecycle().simpleUndoCreate().construct(UNDO_LABEL, pt.trackSource, null));
        }
        if (updatedMarkers != null) {
            undoFactories.add(() -> core.handles()
                    .editLifecycle()
                    .sceneHandlerBasicUndo()
                    .invoke(
                            core.handles().editLifecycle().sceneHandlerCreate().construct(scene.sceneSource),
                            UNDO_LABEL));
        }

        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
        core.writeWithUndosWithLoopAssist(
                sceneDocument,
                scene.sceneSource,
                UNDO_LABEL,
                undoFactories,
                () -> {
                    final Set<Object> sequencesToUpdate = new LinkedHashSet<>();
                    for (final AnimationSelectionRetimePlan.AttributePlan attrPlan : plan.attributePlans()) {
                        final ProjectedAttribute pa = computed.attrByGuid().get(attrPlan.attributeGuid());
                        final Object nativeAttr = pa.nativeAttribute();
                        for (final int removeFrame : attrPlan.framesToRemove()) {
                            core.handles().trackCurve().attrRemoveValueAuto().invoke(nativeAttr, removeFrame);
                        }
                        for (final AnimationKeyframe kf : attrPlan.resultingKeyframes()) {
                            writeKeyframe(pa, nativeAttr, kf);
                        }
                        final Object sequence = mutableSequences.get(pa.guid());
                        if (sequence != null) {
                            for (final AnimationKeyframe kf : attrPlan.resultingKeyframes()) {
                                if (kf.inHandle().isPresent() || kf.outHandle().isPresent()) {
                                    writeBezierHandles(
                                            pa,
                                            sequence,
                                            kf.frame(),
                                            kf.inHandle().orElse(null),
                                            kf.outHandle().orElse(null));
                                }
                            }
                            sequencesToUpdate.add(sequence);
                        }
                    }
                    for (final Map.Entry<String, Map<Integer, String>> entry : updatedUserDataByTrack.entrySet()) {
                        final ProjectedTrack pt = computed.trackByGuid().get(entry.getKey());
                        core.handles()
                                .trackCurve()
                                .trackSourceSetUserData()
                                .invoke(pt.trackSource, new HashMap<>(entry.getValue()));
                    }
                    if (updatedMarkers != null) {
                        core.handles()
                                .sceneMovie()
                                .sceneSourceSetMarker()
                                .invoke(scene.sceneSource, new HashMap<>(updatedMarkers));
                    }
                    for (final Object seq : sequencesToUpdate) {
                        core.handles().trackCurve().mutableSequenceForceUpdate().invoke(seq);
                    }
                    for (final Object trackSrc : formTracksToInvalidate) {
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSrc);
                    }
                },
                () -> verifyApplied(plan, computed, mutableSequences, updatedUserDataByTrack, updatedMarkers));

        return new AnimationSelectionRetimeResult(
                plan.anchorFrame(),
                plan.scaleFactor(),
                plan.fixedEnd(),
                plan.attributePlans().size(),
                plan.totalMovedKeyframes(),
                plan.markerMoves().size(),
                plan.userDataEventMoves().size());
    }

    private void writeKeyframe(final ProjectedAttribute pa, final Object nativeAttr, final AnimationKeyframe kf) {
        if (pa.kind() == AnimationAttributeKind.POINT) {
            final Point2 pt = kf.pointValue().orElseThrow();
            core.handles().trackCurve().attrPtSetValueAuto().invoke(nativeAttr, kf.frame(), pt.x(), pt.y());
            return;
        }
        final double val = kf.value().orElseThrow();
        if (pa.kind() == AnimationAttributeKind.INTEGER) {
            core.handles().trackCurve().attrISetValueAuto().invoke(nativeAttr, kf.frame(), val);
            return;
        }
        final Object curveConst = core.curveTypeConstant(kf.curveType().orElse(AnimationCurveType.LINEAR));
        core.setFloatKeyframeWithCurveType(nativeAttr, kf.frame(), val, curveConst);
    }

    private void writeBezierHandles(
            final ProjectedAttribute pa,
            final Object sequence,
            final int frame,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle) {
        final Object point = core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            throw new IllegalStateException("Keyframe disappeared before bezier handle write at frame " + frame);
        }
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
        if (inHandle != null) {
            pa.restoreHandle(
                    core.handles().trackCurve().bezierPointPrev().invoke(point),
                    new HandleData(inHandle.frame(), inHandle.value(), inHandle.corner()));
        }
        if (outHandle != null) {
            pa.restoreHandle(
                    core.handles().trackCurve().bezierPointNext().invoke(point),
                    new HandleData(outHandle.frame(), outHandle.value(), outHandle.corner()));
        }
    }

    private boolean verifyApplied(
            final AnimationSelectionRetimePlan plan,
            final ComputedRetime computed,
            final Map<String, Object> mutableSequences,
            final Map<String, Map<Integer, String>> updatedUserDataByTrack,
            final Map<Integer, String> updatedMarkers) {
        for (final AnimationSelectionRetimePlan.AttributePlan attrPlan : plan.attributePlans()) {
            final ProjectedAttribute pa = computed.attrByGuid().get(attrPlan.attributeGuid());
            final List<Integer> actualFrames = core.keyframeFrames(pa.nativeAttribute());
            if (actualFrames.size() != attrPlan.resultingKeyframes().size()) {
                return false;
            }
            final Object sequence = mutableSequences.get(pa.guid());
            for (final AnimationKeyframe kf : attrPlan.resultingKeyframes()) {
                if (pa.kind() == AnimationAttributeKind.POINT) {
                    final Point2 pt = kf.pointValue().orElseThrow();
                    if (!pa.matchesPointKeyframe(kf.frame(), pt.x(), pt.y())) {
                        return false;
                    }
                } else {
                    if (!pa.matchesScalarKeyframe(kf.frame(), kf.value().orElseThrow())) {
                        return false;
                    }
                    if (pa.kind() == AnimationAttributeKind.FLOAT && sequence != null) {
                        if (kf.curveType().isPresent()
                                && !pa.matchesCurveType(
                                        sequence,
                                        kf.frame(),
                                        core.curveTypeConstant(kf.curveType().get()))) {
                            return false;
                        }
                        if ((kf.inHandle().isPresent() || kf.outHandle().isPresent())
                                && !pa.matchesBezierHandles(
                                        sequence,
                                        kf.frame(),
                                        kf.inHandle().orElse(null),
                                        kf.outHandle().orElse(null))) {
                            return false;
                        }
                    }
                }
            }
        }
        for (final Map.Entry<String, Map<Integer, String>> entry : updatedUserDataByTrack.entrySet()) {
            final ProjectedTrack pt = computed.trackByGuid().get(entry.getKey());
            if (!readTrackUserData(pt.trackSource).equals(entry.getValue())) {
                return false;
            }
        }
        if (updatedMarkers != null && !readLiveMarkers().equals(updatedMarkers)) {
            return false;
        }
        return true;
    }

    private List<AnimationKeyframe> readLiveKeyframes(final ProjectedAttribute pa) {
        final List<KeyData> keys = pa.captureKeys();
        final List<AnimationKeyframe> result = new ArrayList<>(keys.size());
        for (final KeyData key : keys) {
            if (pa.kind() == AnimationAttributeKind.POINT) {
                result.add(AnimationKeyframe.point(key.frame(), key.pointX(), key.pointY()));
            } else {
                final AnimationBezierHandle inH = key.inHandle() == null
                        ? null
                        : new AnimationBezierHandle(
                                key.inHandle().frame(),
                                key.inHandle().value(),
                                key.inHandle().corner());
                final AnimationBezierHandle outH = key.outHandle() == null
                        ? null
                        : new AnimationBezierHandle(
                                key.outHandle().frame(),
                                key.outHandle().value(),
                                key.outHandle().corner());
                final AnimationCurveType curve = key.curveType() != null
                        ? key.curveType()
                        : (pa.kind() == AnimationAttributeKind.INTEGER
                                ? AnimationCurveType.STEP
                                : AnimationCurveType.LINEAR);
                result.add(AnimationKeyframe.scalar(
                        key.frame(), key.value(), curve, Optional.ofNullable(inH), Optional.ofNullable(outH)));
            }
        }
        return result;
    }

    private void collectLiveTracks(
            final List<AnimationTrack> sourceTracks,
            final Map<String, ProjectedTrack> trackByGuid,
            final Map<String, ProjectedAttribute> attrByGuid) {
        for (final AnimationTrack track : sourceTracks) {
            if (track instanceof ProjectedTrack pt) {
                trackByGuid.put(pt.guid(), pt);
                for (final AnimationAttribute attr : pt.attributes()) {
                    if (attr instanceof ProjectedAttribute pa) {
                        attrByGuid.put(pa.guid(), pa);
                    }
                }
            }
            collectLiveTracks(track.children(), trackByGuid, attrByGuid);
        }
    }

    private boolean readLiveBezierRestricted() {
        if (core.handles().sceneMovie().sceneSourceMovieInfo == null
                || core.handles().sceneMovie().movieInfoBezierRestricted == null) {
            return false;
        }
        final Object info = core.handles().sceneMovie().sceneSourceMovieInfo.invoke(scene.sceneSource);
        if (info == null) {
            return false;
        }
        final Object flag =
                core.handles().sceneMovie().movieInfoBezierRestricted.invoke(info);
        return flag instanceof Boolean b && b;
    }

    private boolean readLiveLockMarker() {
        if (core.handles().sceneMovie().sceneSourceLockMarker == null) {
            return false;
        }
        final Object flag = core.handles().sceneMovie().sceneSourceLockMarker.invoke(scene.sceneSource);
        return flag instanceof Boolean b && b;
    }

    private Map<Integer, String> readLiveMarkers() {
        final HashMap<Integer, String> copy = new HashMap<>();
        if (core.handles().sceneMovie().sceneSourceMarker == null) {
            copy.putAll(scene.markers);
            return copy;
        }
        final Object raw = core.handles().sceneMovie().sceneSourceMarker.invoke(scene.sceneSource);
        if (raw instanceof Map<?, ?> map) {
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() instanceof Integer k && entry.getValue() instanceof String v) {
                    copy.put(k, v);
                }
            }
        }
        return copy;
    }

    private Map<Integer, String> readTrackUserData(final Object trackSource) {
        final HashMap<Integer, String> copy = new HashMap<>();
        if (!core.handles().trackCurve().hasTrackSourceUserData()) {
            return copy;
        }
        final Object raw = core.handles().trackCurve().trackSourceUserData().invoke(trackSource);
        if (raw instanceof Map<?, ?> map) {
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() instanceof Integer k && entry.getValue() instanceof String v) {
                    copy.put(k, v);
                }
            }
        }
        return copy;
    }

    private int readTrackStart(final Object trackSource, final int fallback) {
        if (!core.handles().trackCurve().hasTrackSourceStart()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceStart().invoke(trackSource);
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    private int readTrackDuration(final Object trackSource, final int fallback) {
        if (!core.handles().trackCurve().hasTrackSourceDuration()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceDuration().invoke(trackSource);
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    private boolean readTrackEditable(final Object trackSource, final boolean fallback) {
        if (!core.handles().trackCurve().hasTrackSourceEditable()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceEditable().invoke(trackSource);
        return raw instanceof Boolean b ? b : fallback;
    }

    private boolean readAttributeEditable(final Object nativeAttr, final boolean fallback) {
        if (!core.handles().trackCurve().hasAttrEditable()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().attrEditable().invoke(nativeAttr);
        return raw instanceof Boolean b ? b : fallback;
    }
}
