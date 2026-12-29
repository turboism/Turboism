package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.timeline.EditorTimelinePointSupport.TimelineTransactionIndex;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierHandlePair;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Atomic batch keyframe write support for {@link ProjectedScene}. */
final class ProjectedSceneKeyframeBatchSupport {

    private final EditorTimelineAccessCore core;
    private final Object sceneSource;
    private final Object fileContent;
    private final List<AnimationTrack> tracks;

    private ProjectedSceneKeyframeBatchSupport(final ProjectedScene scene) {
        this.core = scene.core;
        this.sceneSource = scene.sceneSource;
        this.fileContent = scene.fileContent;
        this.tracks = scene.tracks;
    }

    static AnimationKeyframeBatchResult applyKeyframeBatch(
            final ProjectedScene scene, final List<AnimationKeyframeBatchOperation> operations) {
        return new ProjectedSceneKeyframeBatchSupport(scene).applyKeyframeBatch(operations);
    }

    AnimationKeyframeBatchResult applyKeyframeBatch(final List<AnimationKeyframeBatchOperation> operations) {
        Objects.requireNonNull(operations, "operations");
        if (operations.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
            throw new IllegalArgumentException("batch operation count (" + operations.size() + ") exceeds maximum of "
                    + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
        }
        for (final AnimationKeyframeBatchOperation operation : operations) {
            Objects.requireNonNull(operation, "operation");
        }
        if (operations.isEmpty()) {
            return new AnimationKeyframeBatchResult(0, 0, 0);
        }
        return EditorHostThread.dispatch(
                "Cubism animation keyframe batch write", () -> applyKeyframeBatchOnEdt(operations));
    }

    private AnimationKeyframeBatchResult applyKeyframeBatchOnEdt(
            final List<AnimationKeyframeBatchOperation> operations) {
        core.requireWriteAuthorization();
        core.requireCurrent();
        final Map<String, ProjectedAttribute> byGuid = new LinkedHashMap<>();
        collectProjectedAttributes(tracks, byGuid);

        final Map<String, ProjectedAttribute> targetAttrs = new LinkedHashMap<>();
        final Map<String, Object> mutableSequences = new HashMap<>();
        final Map<String, Object> pointSequences = new HashMap<>();
        final Map<String, Set<Integer>> simulatedFrames = new HashMap<>();
        final TimelineTransactionIndex txIndex = new TimelineTransactionIndex(core);
        int projectedBudget = 0;

        for (final AnimationKeyframeBatchOperation op : operations) {
            final ProjectedAttribute pa = byGuid.get(op.attributeGuid());
            if (pa == null) {
                throw new NoSuchElementException("Animation attribute not found in scene: " + op.attributeGuid());
            }
            if (!targetAttrs.containsKey(pa.guid())) {
                pa.requireWritableAttribute();
                targetAttrs.put(pa.guid(), pa);
                final List<Integer> initialFrames = core.keyframeFrames(pa.nativeAttribute());
                simulatedFrames.put(pa.guid(), new HashSet<>(initialFrames));
                txIndex.seedLiveFrames(pa.nativeAttribute(), initialFrames);
            }
            final Set<Integer> frames = simulatedFrames.get(pa.guid());
            if (op instanceof AnimationKeyframeBatchOperation.SetScalar setScalar) {
                if (pa.kind() != AnimationAttributeKind.FLOAT && pa.kind() != AnimationAttributeKind.INTEGER) {
                    throw new IllegalArgumentException(
                            "scalar keyframes only apply to float or integer attributes: " + pa.guid());
                }
                if (setScalar.curveType().isPresent()) {
                    requireMutableFloatSequence(pa, mutableSequences);
                }
                frames.add(setScalar.frame());
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.SetPoint setPoint) {
                if (pa.kind() != AnimationAttributeKind.POINT) {
                    throw new IllegalArgumentException("x/y keyframes only apply to point attributes: " + pa.guid());
                }
                if (setPoint.pointCorner().isPresent()) {
                    requirePointSequence(pa, pointSequences);
                }
                frames.add(setPoint.frame());
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.SetPointCorner setPointCorner) {
                requirePointSequence(pa, pointSequences);
                if (!frames.contains(setPointCorner.frame())) {
                    throw new IllegalArgumentException(
                            "No keyframe exists at frame " + setPointCorner.frame() + " on attribute " + pa.guid());
                }
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.RemoveKeyframe remove) {
                if (pa.kind() == AnimationAttributeKind.OTHER) {
                    throw new IllegalArgumentException("unsupported attribute kind OTHER: " + pa.guid());
                }
                frames.remove(remove.frame());
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.SetCurveType setCurveType) {
                requireMutableFloatSequence(pa, mutableSequences);
                if (!frames.contains(setCurveType.frame())) {
                    throw new IllegalArgumentException(
                            "No keyframe exists at frame " + setCurveType.frame() + " on attribute " + pa.guid());
                }
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.SetBezierHandles setHandles) {
                requireMutableFloatSequence(pa, mutableSequences);
                if (!frames.contains(setHandles.frame())) {
                    throw new IllegalArgumentException(
                            "No keyframe exists at frame " + setHandles.frame() + " on attribute " + pa.guid());
                }
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.SetForceFixSmoothHandle setSmoothLock) {
                requireMutableFloatSequence(pa, mutableSequences);
                if (!frames.contains(setSmoothLock.frame())) {
                    throw new IllegalArgumentException(
                            "No keyframe exists at frame " + setSmoothLock.frame() + " on attribute " + pa.guid());
                }
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.ApplyEasingPreset applyEasing) {
                requireMutableFloatSequence(pa, mutableSequences);
                requireIntervalEndpoints(pa.guid(), frames, applyEasing.startFrame(), applyEasing.endFrame());
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.TidyHandles tidy) {
                requireMutableFloatSequence(pa, mutableSequences);
                requireIntervalEndpoints(pa.guid(), frames, tidy.startFrame(), tidy.endFrame());
                projectedBudget += 1;
            } else if (op instanceof AnimationKeyframeBatchOperation.ApplyFrameStep frameStep) {
                requireMutableFloatSequence(pa, mutableSequences);
                requireIntervalEndpoints(pa.guid(), frames, frameStep.startFrame(), frameStep.endFrame());
                final int stepCount = AnimationCurveTools.frameStepSampleCount(
                        frameStep.startFrame(), frameStep.endFrame(), frameStep.stepFrames());
                projectedBudget += stepCount;
                for (long f = frameStep.startFrame(); f < frameStep.endFrame(); f += frameStep.stepFrames()) {
                    frames.add((int) f);
                }
            } else if (op instanceof AnimationKeyframeBatchOperation.CloseLoop closeLoop) {
                if (pa.kind() == AnimationAttributeKind.OTHER) {
                    throw new IllegalArgumentException("closeLoop does not support attribute kind OTHER: " + pa.guid());
                }
                if (frames.isEmpty()) {
                    throw new IllegalArgumentException(
                            "No keyframes exist on attribute " + pa.guid() + " to close loop");
                }
                if (pa.kind() == AnimationAttributeKind.FLOAT && closeLoop.alignTangents()) {
                    requireMutableFloatSequence(pa, mutableSequences);
                }
                frames.add(closeLoop.startFrame());
                frames.add(closeLoop.endFrame());
                projectedBudget += 2;
            }
            if (projectedBudget > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                throw new IllegalArgumentException("batch materialized operation budget (" + projectedBudget
                        + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
            }
        }

        final List<Object> undoTargets = targetAttrs.values().stream()
                .map(ProjectedAttribute::nativeAttribute)
                .toList();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Map<String, BatchAttributeExpectation> expectations = new LinkedHashMap<>();
        final int[] materialized = {0};

        core.writeBatchWithLoopAssist(
                sceneDocument,
                sceneSource,
                undoTargets,
                "Turboism: Apply Animation Keyframe Batch",
                () -> {
                    final Set<Object> sequencesToForceUpdate = new LinkedHashSet<>();
                    final Set<Object> pointSequencesToMarkDirty = new LinkedHashSet<>();
                    final Set<Object> formTracksToInvalidate = new LinkedHashSet<>();
                    final Map<String, Map<Integer, Boolean>> pendingPointCorners = new LinkedHashMap<>();
                    for (final AnimationKeyframeBatchOperation op : operations) {
                        final ProjectedAttribute pa = targetAttrs.get(op.attributeGuid());
                        final Object nativeAttr = pa.nativeAttribute();
                        final BatchAttributeExpectation exp =
                                expectations.computeIfAbsent(pa.guid(), ignored -> new BatchAttributeExpectation(pa));
                        if (pa.invalidatesFormAnimation()) {
                            formTracksToInvalidate.add(pa.trackSource());
                        }
                        if (op instanceof AnimationKeyframeBatchOperation.SetScalar setScalar) {
                            final int frame = setScalar.frame();
                            final double value = setScalar.value();
                            if (pa.kind() == AnimationAttributeKind.INTEGER) {
                                core.handles().trackCurve().attrISetValueAuto().invoke(nativeAttr, frame, value);
                            } else if (setScalar.curveType().isPresent()) {
                                core.setFloatKeyframeWithCurveType(
                                        nativeAttr,
                                        frame,
                                        value,
                                        core.curveTypeConstant(
                                                setScalar.curveType().get()));
                                sequencesToForceUpdate.add(mutableSequences.get(pa.guid()));
                            } else {
                                core.handles().trackCurve().attrSetValueAuto().invoke(nativeAttr, frame, value);
                            }
                            txIndex.recordFrameAdded(nativeAttr, frame);
                            exp.recordScalar(frame, value, setScalar.curveType().orElse(null));
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.SetPoint setPoint) {
                            core.handles()
                                    .trackCurve()
                                    .attrPtSetValueAuto()
                                    .invoke(nativeAttr, setPoint.frame(), setPoint.x(), setPoint.y());
                            txIndex.recordFrameAdded(nativeAttr, setPoint.frame());
                            txIndex.invalidatePointSequence(pointSequences.get(pa.guid()));
                            exp.recordPoint(setPoint.frame(), new Point2(setPoint.x(), setPoint.y()));
                            if (setPoint.pointCorner().isPresent()) {
                                final boolean corner = setPoint.pointCorner().get();
                                pendingPointCorners
                                        .computeIfAbsent(pa.guid(), ignored -> new LinkedHashMap<>())
                                        .put(setPoint.frame(), corner);
                                exp.recordPointCorner(setPoint.frame(), corner);
                            }
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.SetPointCorner setPointCorner) {
                            pendingPointCorners
                                    .computeIfAbsent(pa.guid(), ignored -> new LinkedHashMap<>())
                                    .put(setPointCorner.frame(), setPointCorner.corner());
                            exp.recordPointCorner(setPointCorner.frame(), setPointCorner.corner());
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.RemoveKeyframe remove) {
                            if (txIndex.containsFrame(nativeAttr, remove.frame())) {
                                core.handles()
                                        .trackCurve()
                                        .attrRemoveValueAuto()
                                        .invoke(nativeAttr, remove.frame());
                                txIndex.recordFrameRemoved(nativeAttr, remove.frame());
                                if (pa.kind() == AnimationAttributeKind.POINT) {
                                    txIndex.invalidatePointSequence(pointSequences.get(pa.guid()));
                                }
                            }
                            final Map<Integer, Boolean> pending = pendingPointCorners.get(pa.guid());
                            if (pending != null) {
                                pending.remove(remove.frame());
                            }
                            exp.recordRemoval(remove.frame());
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.SetCurveType setCurveType) {
                            final Object sequence = mutableSequences.get(pa.guid());
                            core.handles()
                                    .trackCurve()
                                    .mutableSequenceSetCurveType()
                                    .invoke(
                                            sequence,
                                            setCurveType.frame(),
                                            core.curveTypeConstant(setCurveType.curveType()));
                            sequencesToForceUpdate.add(sequence);
                            exp.recordCurveType(setCurveType.frame(), setCurveType.curveType());
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.SetBezierHandles setHandles) {
                            final Object sequence = mutableSequences.get(pa.guid());
                            writeBezierHandlesOnSequence(
                                    pa,
                                    sequence,
                                    setHandles.frame(),
                                    setHandles.inHandle().orElse(null),
                                    setHandles.outHandle().orElse(null));
                            sequencesToForceUpdate.add(sequence);
                            exp.recordHandles(
                                    setHandles.frame(),
                                    setHandles.inHandle().orElse(null),
                                    setHandles.outHandle().orElse(null));
                            materialized[0]++;
                        } else if (op
                                instanceof AnimationKeyframeBatchOperation.SetForceFixSmoothHandle setSmoothLock) {
                            final Object sequence = mutableSequences.get(pa.guid());
                            final Object point = core.handles()
                                    .trackCurve()
                                    .mutableSequencePoint()
                                    .invoke(sequence, setSmoothLock.frame());
                            if (point == null) {
                                throw new IllegalStateException(
                                        "Keyframe disappeared before bezier smooth-handle lock write at frame "
                                                + setSmoothLock.frame());
                            }
                            core.requireInstance(
                                    "cubism.editor-model.bezier-point.class",
                                    point,
                                    "Editor animation bezier point is invalid.");
                            core.handles()
                                    .trackCurve()
                                    .bezierPointSetForceFixSmoothHandle()
                                    .invoke(point, setSmoothLock.forceFixSmoothHandle());
                            sequencesToForceUpdate.add(sequence);
                            exp.recordForceFixSmoothHandle(setSmoothLock.frame(), setSmoothLock.forceFixSmoothHandle());
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.ApplyEasingPreset applyEasing) {
                            final Object sequence = mutableSequences.get(pa.guid());
                            final double startVal = core.scalarValue(nativeAttr, applyEasing.startFrame());
                            final double endVal = core.scalarValue(nativeAttr, applyEasing.endFrame());
                            final AnimationBezierHandlePair pair = applyEasing
                                    .preset()
                                    .mapHandles(applyEasing.startFrame(), startVal, applyEasing.endFrame(), endVal);
                            core.handles()
                                    .trackCurve()
                                    .mutableSequenceSetCurveType()
                                    .invoke(
                                            sequence,
                                            applyEasing.startFrame(),
                                            core.curveTypeConstant(AnimationCurveType.BEZIER));
                            writeBezierHandlesOnSequence(
                                    pa, sequence, applyEasing.startFrame(), null, pair.outHandle());
                            writeBezierHandlesOnSequence(pa, sequence, applyEasing.endFrame(), pair.inHandle(), null);
                            sequencesToForceUpdate.add(sequence);
                            exp.recordCurveType(applyEasing.startFrame(), AnimationCurveType.BEZIER);
                            exp.recordHandles(applyEasing.startFrame(), null, pair.outHandle());
                            exp.recordHandles(applyEasing.endFrame(), pair.inHandle(), null);
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.TidyHandles tidy) {
                            final Object sequence = mutableSequences.get(pa.guid());
                            final double startVal = core.scalarValue(nativeAttr, tidy.startFrame());
                            final double endVal = core.scalarValue(nativeAttr, tidy.endFrame());
                            final AnimationBezierHandle currentOut =
                                    readHandleOnSequence(sequence, tidy.startFrame(), false);
                            final AnimationBezierHandle currentIn =
                                    readHandleOnSequence(sequence, tidy.endFrame(), true);
                            final AnimationBezierHandlePair tidied = AnimationCurveTools.tidyHandles(
                                    tidy.startFrame(), startVal, tidy.endFrame(), endVal, currentOut, currentIn);
                            writeBezierHandlesOnSequence(pa, sequence, tidy.startFrame(), null, tidied.outHandle());
                            writeBezierHandlesOnSequence(pa, sequence, tidy.endFrame(), tidied.inHandle(), null);
                            sequencesToForceUpdate.add(sequence);
                            exp.recordHandles(tidy.startFrame(), null, tidied.outHandle());
                            exp.recordHandles(tidy.endFrame(), tidied.inHandle(), null);
                            materialized[0]++;
                        } else if (op instanceof AnimationKeyframeBatchOperation.ApplyFrameStep frameStep) {
                            final Object sequence = mutableSequences.get(pa.guid());
                            final double startVal = core.scalarValue(nativeAttr, frameStep.startFrame());
                            final double endVal = core.scalarValue(nativeAttr, frameStep.endFrame());
                            final AnimationCurveType baseCurve = core.curveType(core.handles()
                                    .trackCurve()
                                    .mutableSequenceCurveType()
                                    .invoke(sequence, frameStep.startFrame()));
                            final AnimationBezierHandle outHandle =
                                    readHandleOnSequence(sequence, frameStep.startFrame(), false);
                            final AnimationBezierHandle inHandle =
                                    readHandleOnSequence(sequence, frameStep.endFrame(), true);
                            final List<AnimationKeyframe> samples = AnimationCurveTools.sampleFrameStep(
                                    frameStep.startFrame(),
                                    startVal,
                                    frameStep.endFrame(),
                                    endVal,
                                    baseCurve,
                                    outHandle,
                                    inHandle,
                                    frameStep.stepFrames());
                            final Object stepConstant = core.curveTypeConstant(AnimationCurveType.STEP);
                            for (final AnimationKeyframe sample : samples) {
                                final double sampleVal = sample.value().orElseThrow();
                                core.setFloatKeyframeWithCurveType(nativeAttr, sample.frame(), sampleVal, stepConstant);
                                txIndex.recordFrameAdded(nativeAttr, sample.frame());
                                exp.recordScalar(sample.frame(), sampleVal, AnimationCurveType.STEP);
                                materialized[0]++;
                            }
                            sequencesToForceUpdate.add(sequence);
                        } else if (op instanceof AnimationKeyframeBatchOperation.CloseLoop closeLoop) {
                            if (pa.kind() == AnimationAttributeKind.POINT) {
                                flushPendingPointCorners(
                                        pa.guid(),
                                        pendingPointCorners,
                                        pointSequences,
                                        txIndex,
                                        pointSequencesToMarkDirty);
                            }
                            executeCloseLoop(
                                    pa,
                                    nativeAttr,
                                    mutableSequences,
                                    pointSequences,
                                    txIndex,
                                    sequencesToForceUpdate,
                                    pointSequencesToMarkDirty,
                                    exp,
                                    closeLoop);
                            materialized[0] += 2;
                        }
                    }
                    for (final String attrGuid : new ArrayList<>(pendingPointCorners.keySet())) {
                        flushPendingPointCorners(
                                attrGuid, pendingPointCorners, pointSequences, txIndex, pointSequencesToMarkDirty);
                    }
                    for (final Object sequence : sequencesToForceUpdate) {
                        if (sequence != null) {
                            core.handles()
                                    .trackCurve()
                                    .mutableSequenceForceUpdate()
                                    .invoke(sequence);
                        }
                    }
                    for (final Object pointSequence : pointSequencesToMarkDirty) {
                        if (pointSequence != null) {
                            core.handles().pointCurve().xyTnsSequenceSetDirty().invoke(pointSequence);
                        }
                    }
                    for (final Object trackSrc : formTracksToInvalidate) {
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSrc);
                    }
                },
                () -> verifyBatchExpectations(expectations, mutableSequences, pointSequences));
        return new AnimationKeyframeBatchResult(operations.size(), targetAttrs.size(), materialized[0]);
    }

    private Object requireMutableFloatSequence(final ProjectedAttribute pa, final Map<String, Object> cache) {
        if (pa.kind() != AnimationAttributeKind.FLOAT) {
            throw new IllegalArgumentException(
                    "curve/handle/easing/frame-step operations only apply to float attributes: " + pa.guid());
        }
        Object sequence = cache.get(pa.guid());
        if (sequence == null) {
            sequence = core.mutableSequence(pa.nativeAttribute());
            if (sequence == null) {
                throw new IllegalStateException("Editor animation attribute sequence is not mutable: " + pa.guid());
            }
            cache.put(pa.guid(), sequence);
        }
        return sequence;
    }

    private Object requirePointSequence(final ProjectedAttribute pa, final Map<String, Object> cache) {
        if (pa.kind() != AnimationAttributeKind.POINT) {
            throw new IllegalArgumentException("point corner operations only apply to point attributes: " + pa.guid());
        }
        Object sequence = cache.get(pa.guid());
        if (sequence == null) {
            sequence = EditorTimelinePointSupport.pointSequence(core, pa.nativeAttribute());
            if (sequence == null) {
                throw new IllegalStateException(
                        "Editor animation point attribute sequence is not mutable: " + pa.guid());
            }
            cache.put(pa.guid(), sequence);
        }
        return sequence;
    }

    private static void requireIntervalEndpoints(
            final String attrGuid, final Set<Integer> frames, final int startFrame, final int endFrame) {
        if (!frames.contains(startFrame)) {
            throw new IllegalArgumentException(
                    "No keyframe exists at startFrame " + startFrame + " on attribute " + attrGuid);
        }
        if (!frames.contains(endFrame)) {
            throw new IllegalArgumentException(
                    "No keyframe exists at endFrame " + endFrame + " on attribute " + attrGuid);
        }
    }

    private void flushPendingPointCorners(
            final String attrGuid,
            final Map<String, Map<Integer, Boolean>> pendingPointCorners,
            final Map<String, Object> pointSequences,
            final TimelineTransactionIndex txIndex,
            final Set<Object> pointSequencesToMarkDirty) {
        final Map<Integer, Boolean> corners = pendingPointCorners.remove(attrGuid);
        if (corners == null || corners.isEmpty()) {
            return;
        }
        final Object pointSequence = pointSequences.get(attrGuid);
        final Map<Integer, Object> byFrame = txIndex.pointTnsByFrame(pointSequence);
        for (final Map.Entry<Integer, Boolean> entry : corners.entrySet()) {
            final Object point = byFrame.get(entry.getKey());
            if (point == null) {
                throw new IllegalStateException(
                        "Keyframe disappeared before point corner write at frame " + entry.getKey());
            }
            core.handles().pointCurve().ptTnsSetCorner().invoke(point, entry.getValue());
        }
        pointSequencesToMarkDirty.add(pointSequence);
    }

    private void executeCloseLoop(
            final ProjectedAttribute pa,
            final Object nativeAttr,
            final Map<String, Object> mutableSequences,
            final Map<String, Object> pointSequences,
            final TimelineTransactionIndex txIndex,
            final Set<Object> sequencesToForceUpdate,
            final Set<Object> pointSequencesToMarkDirty,
            final BatchAttributeExpectation exp,
            final AnimationKeyframeBatchOperation.CloseLoop closeLoop) {
        final int startFrame = closeLoop.startFrame();
        final int endFrame = closeLoop.endFrame();
        final List<Integer> existingFrames = new ArrayList<>(txIndex.liveFrames(nativeAttr));
        existingFrames.sort(Integer::compareTo);
        if (existingFrames.isEmpty()) {
            throw new IllegalStateException("Keyframes disappeared before closeLoop on attribute " + pa.guid());
        }
        if (pa.kind() == AnimationAttributeKind.POINT) {
            Object pointSequence = pointSequences.get(pa.guid());
            if (pointSequence == null) {
                pointSequence = EditorTimelinePointSupport.pointSequence(core, nativeAttr);
                if (pointSequence != null) {
                    pointSequences.put(pa.guid(), pointSequence);
                }
            }
            final Map<Integer, Boolean> existingCorners =
                    EditorTimelinePointSupport.pointCornersByFrame(core, txIndex.pointTnsByFrame(pointSequence));
            final Point2 startPt = readPointAtOrNearest(nativeAttr, existingFrames, startFrame);
            final Point2 endPt = readPointAtOrNearest(nativeAttr, existingFrames, endFrame);
            final Point2 closed = AnimationCurveTools.closePointLoop(startPt, endPt, closeLoop.anchor());
            core.handles().trackCurve().attrPtSetValueAuto().invoke(nativeAttr, startFrame, closed.x(), closed.y());
            core.handles().trackCurve().attrPtSetValueAuto().invoke(nativeAttr, endFrame, closed.x(), closed.y());
            txIndex.recordFrameAdded(nativeAttr, startFrame);
            txIndex.recordFrameAdded(nativeAttr, endFrame);
            txIndex.invalidatePointSequence(pointSequence);
            exp.recordPoint(startFrame, closed);
            exp.recordPoint(endFrame, closed);
            if (pointSequence != null) {
                boolean touchedCorner = false;
                if (existingCorners.containsKey(startFrame)) {
                    final boolean startCorner = existingCorners.get(startFrame);
                    final Object startPoint = txIndex.findPointTns(pointSequence, startFrame);
                    if (startPoint != null) {
                        core.handles().pointCurve().ptTnsSetCorner().invoke(startPoint, startCorner);
                        exp.recordPointCorner(startFrame, startCorner);
                        touchedCorner = true;
                    }
                }
                if (existingCorners.containsKey(endFrame)) {
                    final boolean endCorner = existingCorners.get(endFrame);
                    final Object endPoint = txIndex.findPointTns(pointSequence, endFrame);
                    if (endPoint != null) {
                        core.handles().pointCurve().ptTnsSetCorner().invoke(endPoint, endCorner);
                        exp.recordPointCorner(endFrame, endCorner);
                        touchedCorner = true;
                    }
                }
                if (touchedCorner) {
                    pointSequencesToMarkDirty.add(pointSequence);
                }
            }
            return;
        }
        if (pa.kind() == AnimationAttributeKind.INTEGER) {
            final List<AnimationKeyframe> keys = new ArrayList<>(existingFrames.size());
            for (final int f : existingFrames) {
                keys.add(AnimationKeyframe.scalar(
                        f,
                        core.scalarValue(nativeAttr, f),
                        AnimationCurveType.STEP,
                        Optional.empty(),
                        Optional.empty()));
            }
            final double startVal = AnimationCurveTools.evaluateScalarTrack(keys, startFrame);
            final double endVal = AnimationCurveTools.evaluateScalarTrack(keys, endFrame);
            final double closed =
                    (double) Math.round(AnimationCurveTools.closeScalarValue(startVal, endVal, closeLoop.anchor()));
            core.handles().trackCurve().attrISetValueAuto().invoke(nativeAttr, startFrame, closed);
            core.handles().trackCurve().attrISetValueAuto().invoke(nativeAttr, endFrame, closed);
            txIndex.recordFrameAdded(nativeAttr, startFrame);
            txIndex.recordFrameAdded(nativeAttr, endFrame);
            exp.recordScalar(startFrame, closed, null);
            exp.recordScalar(endFrame, closed, null);
            return;
        }
        final Object sequence = mutableSequences.get(pa.guid());
        final List<AnimationKeyframe> keys = new ArrayList<>(existingFrames.size());
        AnimationCurveType startExistingCurve = null;
        AnimationCurveType endExistingCurve = null;
        for (final int f : existingFrames) {
            final double val = core.scalarValue(nativeAttr, f);
            final AnimationCurveType curveType = sequence != null
                    ? core.curveType(core.handles()
                            .trackCurve()
                            .mutableSequenceCurveType()
                            .invoke(sequence, f))
                    : AnimationCurveType.LINEAR;
            final AnimationBezierHandle inHandle = sequence != null ? readHandleOnSequence(sequence, f, true) : null;
            final AnimationBezierHandle outHandle = sequence != null ? readHandleOnSequence(sequence, f, false) : null;
            if (f == startFrame) {
                startExistingCurve = curveType;
            }
            if (f == endFrame) {
                endExistingCurve = curveType;
            }
            keys.add(AnimationKeyframe.scalar(
                    f, val, curveType, Optional.ofNullable(inHandle), Optional.ofNullable(outHandle)));
        }
        final AnimationCurveTools.ScalarLoopClosure closure = AnimationCurveTools.closeScalarLoop(
                keys, startFrame, endFrame, closeLoop.anchor(), closeLoop.alignTangents());
        final double closedVal = closure.closedValue();
        writeClosedFloatBoundary(nativeAttr, startFrame, closedVal, startExistingCurve, exp);
        writeClosedFloatBoundary(nativeAttr, endFrame, closedVal, endExistingCurve, exp);
        txIndex.recordFrameAdded(nativeAttr, startFrame);
        txIndex.recordFrameAdded(nativeAttr, endFrame);
        if (sequence != null) {
            if (closure.tangentAligned()) {
                if (closure.startOutHandle().isPresent()) {
                    final AnimationBezierHandle outHandle =
                            closure.startOutHandle().get();
                    writeBezierHandlesOnSequence(pa, sequence, startFrame, null, outHandle);
                    exp.recordHandles(startFrame, null, outHandle);
                }
                if (closure.endInHandle().isPresent()) {
                    final AnimationBezierHandle inHandle = closure.endInHandle().get();
                    writeBezierHandlesOnSequence(pa, sequence, endFrame, inHandle, null);
                    exp.recordHandles(endFrame, inHandle, null);
                }
            }
            sequencesToForceUpdate.add(sequence);
        }
    }

    private void writeClosedFloatBoundary(
            final Object nativeAttr,
            final int frame,
            final double value,
            final AnimationCurveType existingCurveType,
            final BatchAttributeExpectation exp) {
        if (existingCurveType != null) {
            core.setFloatKeyframeWithCurveType(nativeAttr, frame, value, core.curveTypeConstant(existingCurveType));
            exp.recordScalar(frame, value, existingCurveType);
        } else {
            core.handles().trackCurve().attrSetValueAuto().invoke(nativeAttr, frame, value);
            exp.recordScalar(frame, value, null);
        }
    }

    private Point2 readPointAtOrNearest(
            final Object nativeAttr, final List<Integer> sortedFrames, final int targetFrame) {
        int chosen = sortedFrames.get(0);
        for (final int f : sortedFrames) {
            if (f == targetFrame) {
                chosen = f;
                break;
            }
            if (f < targetFrame) {
                chosen = f;
            } else {
                break;
            }
        }
        final float[] xy = core.pointValueOf(nativeAttr, chosen);
        return new Point2(xy[0], xy[1]);
    }

    private void writeBezierHandlesOnSequence(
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

    private AnimationBezierHandle readHandleOnSequence(final Object sequence, final int frame, final boolean incoming) {
        final Object point = core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return null;
        }
        core.requireInstance(
                "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
        final HandleData hd = handleData(
                core,
                (incoming
                                ? core.handles().trackCurve().bezierPointPrev()
                                : core.handles().trackCurve().bezierPointNext())
                        .invoke(point));
        return hd == null ? null : new AnimationBezierHandle(hd.frame(), hd.value(), hd.corner());
    }

    private boolean verifyBatchExpectations(
            final Map<String, BatchAttributeExpectation> expectations,
            final Map<String, Object> mutableSequences,
            final Map<String, Object> pointSequences) {
        final TimelineTransactionIndex verifyIndex = new TimelineTransactionIndex(core);
        for (final BatchAttributeExpectation exp : expectations.values()) {
            final ProjectedAttribute pa = exp.attribute;
            final Set<Integer> actualFrameSet = verifyIndex.liveFrames(pa.nativeAttribute());
            for (final int absent : exp.absentFrames) {
                if (actualFrameSet.contains(absent)) {
                    return false;
                }
            }
            for (final Map.Entry<Integer, Double> entry : exp.scalarValues.entrySet()) {
                if (!pa.matchesScalarKeyframe(actualFrameSet, entry.getKey(), entry.getValue())) {
                    return false;
                }
            }
            for (final Map.Entry<Integer, Point2> entry : exp.pointValues.entrySet()) {
                final Point2 pt = entry.getValue();
                if (!pa.matchesPointKeyframe(actualFrameSet, entry.getKey(), pt.x(), pt.y())) {
                    return false;
                }
            }
            Object sequence = mutableSequences.get(pa.guid());
            if (!exp.curveTypes.isEmpty()) {
                if (sequence == null) {
                    sequence = core.mutableSequence(pa.nativeAttribute());
                }
                if (sequence == null) {
                    return false;
                }
                for (final Map.Entry<Integer, AnimationCurveType> entry : exp.curveTypes.entrySet()) {
                    if (!pa.matchesCurveType(sequence, entry.getKey(), core.curveTypeConstant(entry.getValue()))) {
                        return false;
                    }
                }
            }
            if (sequence != null) {
                for (final Map.Entry<Integer, AnimationBezierHandle> entry : exp.inHandles.entrySet()) {
                    if (!pa.matchesBezierHandles(sequence, entry.getKey(), entry.getValue(), null)) {
                        return false;
                    }
                }
                for (final Map.Entry<Integer, AnimationBezierHandle> entry : exp.outHandles.entrySet()) {
                    if (!pa.matchesBezierHandles(sequence, entry.getKey(), null, entry.getValue())) {
                        return false;
                    }
                }
                for (final Map.Entry<Integer, Boolean> entry : exp.forceFixSmoothHandles.entrySet()) {
                    if (!pa.matchesForceFixSmoothHandle(sequence, entry.getKey(), entry.getValue())) {
                        return false;
                    }
                }
            }
            if (!exp.pointCorners.isEmpty()) {
                Object pointSequence = pointSequences.get(pa.guid());
                if (pointSequence == null) {
                    pointSequence = EditorTimelinePointSupport.pointSequence(core, pa.nativeAttribute());
                }
                if (pointSequence == null) {
                    return false;
                }
                final Map<Integer, Object> pointTnsByFrame = verifyIndex.pointTnsByFrame(pointSequence);
                for (final Map.Entry<Integer, Boolean> entry : exp.pointCorners.entrySet()) {
                    if (!pa.matchesPointCorner(pointTnsByFrame, entry.getKey(), entry.getValue())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static void collectProjectedAttributes(
            final List<AnimationTrack> candidates, final Map<String, ProjectedAttribute> byGuid) {
        for (final AnimationTrack track : candidates) {
            for (final AnimationAttribute attr : track.attributes()) {
                if (attr instanceof ProjectedAttribute pa) {
                    byGuid.put(pa.guid(), pa);
                }
            }
            collectProjectedAttributes(track.children(), byGuid);
        }
    }

    private static final class BatchAttributeExpectation {
        final ProjectedAttribute attribute;
        final Set<Integer> absentFrames = new HashSet<>();
        final Map<Integer, Double> scalarValues = new HashMap<>();
        final Map<Integer, Point2> pointValues = new HashMap<>();
        final Map<Integer, AnimationCurveType> curveTypes = new HashMap<>();
        final Map<Integer, AnimationBezierHandle> inHandles = new HashMap<>();
        final Map<Integer, AnimationBezierHandle> outHandles = new HashMap<>();
        final Map<Integer, Boolean> forceFixSmoothHandles = new HashMap<>();
        final Map<Integer, Boolean> pointCorners = new HashMap<>();

        BatchAttributeExpectation(final ProjectedAttribute attribute) {
            this.attribute = attribute;
        }

        void recordScalar(final int frame, final double value, final AnimationCurveType curveType) {
            absentFrames.remove(frame);
            scalarValues.put(frame, value);
            if (curveType != null) {
                curveTypes.put(frame, curveType);
            }
        }

        void recordPoint(final int frame, final Point2 point) {
            absentFrames.remove(frame);
            pointValues.put(frame, point);
        }

        void recordRemoval(final int frame) {
            absentFrames.add(frame);
            scalarValues.remove(frame);
            pointValues.remove(frame);
            curveTypes.remove(frame);
            inHandles.remove(frame);
            outHandles.remove(frame);
            forceFixSmoothHandles.remove(frame);
            pointCorners.remove(frame);
        }

        void recordCurveType(final int frame, final AnimationCurveType curveType) {
            absentFrames.remove(frame);
            curveTypes.put(frame, curveType);
        }

        void recordHandles(
                final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
            absentFrames.remove(frame);
            if (inHandle != null) {
                inHandles.put(frame, inHandle);
            }
            if (outHandle != null) {
                outHandles.put(frame, outHandle);
            }
        }

        void recordForceFixSmoothHandle(final int frame, final boolean forceFixSmoothHandle) {
            absentFrames.remove(frame);
            forceFixSmoothHandles.put(frame, forceFixSmoothHandle);
        }

        void recordPointCorner(final int frame, final boolean corner) {
            absentFrames.remove(frame);
            pointCorners.put(frame, corner);
        }
    }
}
