package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.model.AnimationCyclicPhaseOffsetPlanRequest;
import dev.turboism.sdk.cubism.model.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.model.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Atomic multi-attribute cyclic loop phase-wrapping offset planning and single-Undo execution for
 * {@link ProjectedScene}.
 */
final class ProjectedSceneLoopPhaseOffsetSupport {

    private static final String UNDO_LABEL = "Turboism: Cyclic Phase Offset";

    private final ProjectedScene scene;
    private final EditorTimelineAccessCore core;

    private ProjectedSceneLoopPhaseOffsetSupport(final ProjectedScene scene) {
        this.scene = scene;
        this.core = scene.core;
    }

    static AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(
            final ProjectedScene scene, final AnimationCyclicPhaseOffsetRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation cyclic phase offset plan", () -> {
            scene.core.requireCurrent();
            return new ProjectedSceneLoopPhaseOffsetSupport(scene)
                    .computePlan(request)
                    .plan();
        });
    }

    static AnimationCyclicPhaseOffsetResult applyCyclicPhaseOffset(
            final ProjectedScene scene, final AnimationCyclicPhaseOffsetRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation cyclic phase offset", () -> {
            scene.core.requireWriteAuthorization();
            scene.core.requireCurrent();
            return new ProjectedSceneLoopPhaseOffsetSupport(scene).execute(request);
        });
    }

    private record ComputedPhaseOffset(
            AnimationCyclicPhaseOffsetPlan plan,
            Map<String, ProjectedTrack> trackByGuid,
            Map<String, ProjectedAttribute> attrByGuid) {}

    private ComputedPhaseOffset computePlan(final AnimationCyclicPhaseOffsetRequest request) {
        final Map<String, ProjectedTrack> trackByGuid = new LinkedHashMap<>();
        final Map<String, ProjectedTrack> attrOwnerByGuid = new LinkedHashMap<>();
        final Map<String, ProjectedAttribute> attrByGuid = new LinkedHashMap<>();
        collectLiveTracks(scene.tracks, trackByGuid, attrOwnerByGuid, attrByGuid);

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

    private AnimationCyclicPhaseOffsetResult execute(final AnimationCyclicPhaseOffsetRequest request) {
        final ComputedPhaseOffset computed = computePlan(request);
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

        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
        core.writeWithUndos(
                sceneDocument,
                UNDO_LABEL,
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
                () -> verifyApplied(plan, computed, mutableSequences));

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

    private void writeKeyframe(final ProjectedAttribute pa, final Object nativeAttr, final AnimationKeyframe kf) {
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
            collectLiveTracks(track.children(), trackByGuid, attrOwnerByGuid, attrByGuid);
        }
    }

    private int readTrackStart(final Object trackSource, final int fallback) {
        if (core.handles().trackCurve().trackSourceStart == null) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceStart.invoke(trackSource);
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    private int readTrackDuration(final Object trackSource, final int fallback) {
        if (core.handles().trackCurve().trackSourceDuration == null) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceDuration.invoke(trackSource);
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    private boolean readTrackEditable(final Object trackSource, final boolean fallback) {
        if (core.handles().trackCurve().trackSourceEditable == null) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().trackSourceEditable.invoke(trackSource);
        return raw instanceof Boolean b ? b : fallback;
    }

    private boolean readAttributeEditable(final Object nativeAttr, final boolean fallback) {
        if (core.handles().trackCurve().attrEditable == null) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().attrEditable.invoke(nativeAttr);
        return raw instanceof Boolean b ? b : fallback;
    }
}
