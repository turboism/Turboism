package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.KeyData;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.timeline.EditorTimelinePointSupport.TimelineTransactionIndex;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlanRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationPasteKeyEntry;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Supplier;

/** Atomic Bezier-segment offset paste planning and execution for {@link ProjectedScene}. */
final class ProjectedScenePasteSupport {

    private static final String UNDO_LABEL = "Turboism: Paste Keys With Curves";

    private final ProjectedScene scene;
    private final EditorTimelineAccessCore core;
    private final TrackAccessor trackAccessor;

    private ProjectedScenePasteSupport(final ProjectedScene scene) {
        this.scene = scene;
        this.core = scene.core;
        this.trackAccessor = new TrackAccessor(scene);
    }

    static AnimationBezierKeyPastePlan planBezierKeyPaste(
            final ProjectedScene scene, final AnimationBezierKeyPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation bezier key paste plan", () -> {
            scene.core.requireCurrent();
            return new ProjectedScenePasteSupport(scene).computePlan(request).plan();
        });
    }

    static AnimationBezierKeyPasteResult pasteKeysWithCurves(
            final ProjectedScene scene, final AnimationBezierKeyPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism animation bezier key paste", () -> {
            scene.core.requireWriteAuthorization();
            scene.core.requireCurrent();
            return new ProjectedScenePasteSupport(scene).execute(request);
        });
    }

    private record ComputedPaste(
            AnimationBezierKeyPastePlan plan,
            Map<String, ProjectedTrack> trackByGuid,
            Map<String, ProjectedAttribute> attrByGuid,
            Map<String, Map<String, ProjectedAttribute>> paramAttrByTrackAndParamId,
            Map<String, Map<String, Object>> paramSourceByTrackAndParamId) {}

    private ComputedPaste computePlan(final AnimationBezierKeyPasteRequest request) {
        final Map<String, ProjectedTrack> trackByGuid = new LinkedHashMap<>();
        final Map<String, ProjectedAttribute> attrByGuid = new LinkedHashMap<>();
        final Map<String, Map<String, ProjectedAttribute>> paramAttrByTrackAndParamId = new LinkedHashMap<>();
        trackAccessor.collectLiveTracks(scene.tracks, trackByGuid, attrByGuid, paramAttrByTrackAndParamId);

        final Map<String, Map<String, Object>> paramSourceByTrackAndParamId = new LinkedHashMap<>();
        final Set<String> seenTargetKeys = new LinkedHashSet<>();
        final List<AnimationBezierKeyPastePlanRequest.TargetAttribute> targets = new ArrayList<>();

        for (final AnimationPasteKeyEntry entry : request.entries()) {
            final ProjectedTrack pt = trackByGuid.get(entry.trackGuid());
            if (pt == null) {
                continue;
            }
            if (entry.attributeGuid().isPresent()) {
                final String guid = entry.attributeGuid().get();
                final String key = "attr:" + pt.guid() + ":" + guid;
                if (!seenTargetKeys.add(key)) {
                    continue;
                }
                final ProjectedAttribute pa = attrByGuid.get(guid);
                if (pa == null || pa.trackSource != pt.trackSource) {
                    continue;
                }
                targets.add(buildExistingTarget(pt, pa, paramSourceByTrackAndParamId));
            } else if (entry.parameterId().isPresent()) {
                final ParameterId paramId = entry.parameterId().get();
                final String key = "param:" + pt.guid() + ":" + paramId.value();
                if (!seenTargetKeys.add(key)) {
                    continue;
                }
                final ProjectedAttribute existing = paramAttrByTrackAndParamId
                        .getOrDefault(pt.guid(), Map.of())
                        .get(paramId.value());
                if (existing != null) {
                    targets.add(buildExistingTarget(pt, existing, paramSourceByTrackAndParamId));
                } else {
                    final Object paramSource =
                            lookupModelParameterSource(pt, paramId.value(), paramSourceByTrackAndParamId);
                    final boolean definedInModel = paramSource != null;
                    final double[] range = paramSource != null ? readParameterSourceRange(paramSource) : null;
                    targets.add(new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                            pt.guid(),
                            Optional.empty(),
                            Optional.of(paramId),
                            AnimationAttributeKind.FLOAT,
                            trackAccessor.readTrackStart(pt.trackSource, pt.startFrame()),
                            trackAccessor.readTrackDuration(pt.trackSource, pt.durationFrames()),
                            trackAccessor.readTrackEditable(pt.trackSource, pt.editable()),
                            true,
                            false,
                            false,
                            definedInModel,
                            range != null ? OptionalDouble.of(range[0]) : OptionalDouble.empty(),
                            range != null ? OptionalDouble.of(range[1]) : OptionalDouble.empty(),
                            List.of()));
                }
            }
        }

        final AnimationBezierKeyPastePlanRequest planRequest = new AnimationBezierKeyPastePlanRequest(
                scene.startFrame,
                scene.durationFrames,
                trackAccessor.readLiveBezierRestricted(),
                request.offsetFrame(),
                request.replaceExistingInRange(),
                request.missingParameterPolicy(),
                targets,
                request.entries());
        final AnimationBezierKeyPastePlan plan = AnimationCurveTools.planBezierKeyPaste(planRequest);
        return new ComputedPaste(
                plan, trackByGuid, attrByGuid, paramAttrByTrackAndParamId, paramSourceByTrackAndParamId);
    }

    private AnimationBezierKeyPastePlanRequest.TargetAttribute buildExistingTarget(
            final ProjectedTrack pt,
            final ProjectedAttribute pa,
            final Map<String, Map<String, Object>> paramSourceByTrackAndParamId) {
        double[] range = readAttrRange(pa);
        if (range == null && pa.parameterId().isPresent()) {
            final Object paramSource =
                    lookupModelParameterSource(pt, pa.parameterId().get().value(), paramSourceByTrackAndParamId);
            if (paramSource != null) {
                range = readParameterSourceRange(paramSource);
            }
        }
        return new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                pt.guid(),
                Optional.of(pa.guid()),
                pa.parameterId(),
                pa.kind(),
                trackAccessor.readTrackStart(pt.trackSource, pt.startFrame()),
                trackAccessor.readTrackDuration(pt.trackSource, pt.durationFrames()),
                trackAccessor.readTrackEditable(pt.trackSource, pt.editable()),
                trackAccessor.readAttributeEditable(pa.nativeAttribute(), pa.editable()),
                readAttributeActive(pa.nativeAttribute(), pa.active()),
                true,
                pa.parameterId().isPresent(),
                range != null ? OptionalDouble.of(range[0]) : OptionalDouble.empty(),
                range != null ? OptionalDouble.of(range[1]) : OptionalDouble.empty(),
                trackAccessor.readLiveKeyframes(pa));
    }

    private AnimationBezierKeyPasteResult execute(final AnimationBezierKeyPasteRequest request) {
        final ComputedPaste computed = computePlan(request);
        final AnimationBezierKeyPastePlan plan = computed.plan();
        if (!plan.isValid()) {
            throw new AnimationTimelineEditException(plan.issues());
        }
        if (plan.attributePlans().isEmpty()) {
            return new AnimationBezierKeyPasteResult(plan.offsetFrame(), 0, 0, 0, 0, plan.unmatchedParameters());
        }

        final List<Supplier<Object>> undoFactories = new ArrayList<>();
        final Map<String, Object> paramEffectByTrackGuid = new LinkedHashMap<>();
        final Set<Object> undoParamEffects = new LinkedHashSet<>();
        final Set<Object> formTracksToInvalidate = new LinkedHashSet<>();

        for (final AnimationBezierKeyPastePlan.AttributePastePlan attrPlan : plan.attributePlans()) {
            if (attrPlan.requiresAttributeCreation()) {
                final ProjectedTrack pt = computed.trackByGuid().get(attrPlan.trackGuid());
                if (pt == null) {
                    throw new IllegalStateException("Track disappeared before paste: " + attrPlan.trackGuid());
                }
                final Object paramEffect =
                        paramEffectByTrackGuid.computeIfAbsent(pt.guid(), ignored -> requireParameterEffect(pt));
                if (undoParamEffects.add(paramEffect)) {
                    undoFactories.add(() ->
                            core.handles().editLifecycle().simpleUndoCreate().construct(UNDO_LABEL, paramEffect, null));
                }
            } else {
                final String guid = attrPlan.attributeGuid().orElseThrow();
                final ProjectedAttribute pa = computed.attrByGuid().get(guid);
                if (pa == null) {
                    throw new IllegalStateException("Attribute disappeared before paste: " + guid);
                }
                undoFactories.add(() -> core.handles()
                        .editLifecycle()
                        .simpleUndoCreate()
                        .construct(UNDO_LABEL, pa.nativeAttribute(), null));
                if (pa.invalidateFormAnimationOnMutation) {
                    formTracksToInvalidate.add(pa.trackSource);
                }
            }
        }

        final Map<AnimationBezierKeyPastePlan.AttributePastePlan, Object> resolvedNativeAttrs = new LinkedHashMap<>();
        final Map<AnimationBezierKeyPastePlan.AttributePastePlan, Object> resolvedSequences = new LinkedHashMap<>();
        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);

        core.writeWithUndosWithLoopAssist(
                sceneDocument,
                scene.sceneSource,
                UNDO_LABEL,
                undoFactories,
                () -> {
                    final Set<Object> sequencesToUpdate = new LinkedHashSet<>();
                    final TimelineTransactionIndex txIndex = new TimelineTransactionIndex(core);
                    for (final AnimationBezierKeyPastePlan.AttributePastePlan attrPlan : plan.attributePlans()) {
                        final Object nativeAttr;
                        if (attrPlan.requiresAttributeCreation()) {
                            final ProjectedTrack pt = computed.trackByGuid().get(attrPlan.trackGuid());
                            final Object paramEffect = paramEffectByTrackGuid.get(pt.guid());
                            final String paramIdVal =
                                    attrPlan.parameterId().orElseThrow().value();
                            final Object paramSource =
                                    lookupModelParameterSource(pt, paramIdVal, computed.paramSourceByTrackAndParamId());
                            if (paramSource == null) {
                                throw new IllegalStateException(
                                        "Model parameter disappeared before paste: " + paramIdVal);
                            }
                            core.handles()
                                    .pasteParameter()
                                    .effectParameterAddAttr()
                                    .invoke(paramEffect, paramSource);
                            nativeAttr = core.handles()
                                    .pasteParameter()
                                    .effectParameterAttrByParamId()
                                    .invoke(paramEffect, paramSource);
                            if (nativeAttr == null) {
                                throw new IllegalStateException(
                                        "Cubism did not return newly created attribute for parameter: " + paramIdVal);
                            }
                        } else {
                            final ProjectedAttribute pa = computed.attrByGuid()
                                    .get(attrPlan.attributeGuid().orElseThrow());
                            nativeAttr = pa.nativeAttribute();
                        }
                        resolvedNativeAttrs.put(attrPlan, nativeAttr);

                        if (attrPlan.requiresAttributeCreation() || attrPlan.requiresAttributeActivation()) {
                            core.handles().trackCurve().attrSetActive().invoke(nativeAttr, Boolean.TRUE);
                        }
                        for (final int removeFrame : attrPlan.framesToRemove()) {
                            core.handles().trackCurve().attrRemoveValueAuto().invoke(nativeAttr, removeFrame);
                        }
                        for (final AnimationKeyframe kf : attrPlan.keyframesToWrite()) {
                            trackAccessor.writeKeyframe(attrPlan.kind(), nativeAttr, kf);
                        }

                        if (attrPlan.kind() == AnimationAttributeKind.FLOAT) {
                            final Object sequence = core.mutableSequence(nativeAttr);
                            if (sequence != null) {
                                resolvedSequences.put(attrPlan, sequence);
                                for (final AnimationBezierKeyPastePlan.AdjacentHandleUpdate adj :
                                        attrPlan.adjacentHandleUpdates()) {
                                    if (adj.curveType().isPresent()) {
                                        core.handles()
                                                .trackCurve()
                                                .mutableSequenceSetCurveType()
                                                .invoke(
                                                        sequence,
                                                        adj.frame(),
                                                        core.curveTypeConstant(
                                                                adj.curveType().get()));
                                    }
                                    if (adj.outHandle().isPresent()) {
                                        trackAccessor.writeBezierHandles(
                                                sequence,
                                                adj.frame(),
                                                null,
                                                adj.outHandle().get());
                                    }
                                }
                                for (final AnimationKeyframe kf : attrPlan.keyframesToWrite()) {
                                    if (kf.inHandle().isPresent()
                                            || kf.outHandle().isPresent()
                                            || kf.forceFixSmoothHandle().isPresent()) {
                                        trackAccessor.writeBezierState(
                                                sequence,
                                                kf.frame(),
                                                kf.inHandle().orElse(null),
                                                kf.outHandle().orElse(null),
                                                kf.forceFixSmoothHandle().orElse(null));
                                    }
                                }
                                sequencesToUpdate.add(sequence);
                            }
                        } else if (attrPlan.kind() == AnimationAttributeKind.POINT) {
                            trackAccessor.writePointCorners(nativeAttr, attrPlan.keyframesToWrite(), txIndex);
                        }
                    }
                    for (final Object seq : sequencesToUpdate) {
                        core.handles().trackCurve().mutableSequenceForceUpdate().invoke(seq);
                    }
                    for (final Object trackSrc : formTracksToInvalidate) {
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSrc);
                    }
                },
                () -> verifyApplied(plan, resolvedNativeAttrs, resolvedSequences));

        return new AnimationBezierKeyPasteResult(
                plan.offsetFrame(),
                plan.attributePlans().size(),
                plan.totalWrittenKeyframes(),
                plan.createdAttributes(),
                plan.activatedAttributes(),
                plan.unmatchedParameters());
    }

    private boolean verifyApplied(
            final AnimationBezierKeyPastePlan plan,
            final Map<AnimationBezierKeyPastePlan.AttributePastePlan, Object> resolvedNativeAttrs,
            final Map<AnimationBezierKeyPastePlan.AttributePastePlan, Object> resolvedSequences) {
        final TimelineTransactionIndex verifyIndex = new TimelineTransactionIndex(core);
        for (final AnimationBezierKeyPastePlan.AttributePastePlan attrPlan : plan.attributePlans()) {
            final Object nativeAttr = resolvedNativeAttrs.get(attrPlan);
            if (nativeAttr == null) {
                return false;
            }
            if (attrPlan.requiresAttributeActivation() && !readAttributeActive(nativeAttr, true)) {
                return false;
            }
            final Set<Integer> actualFrames = verifyIndex.liveFrames(nativeAttr);
            final Object sequence = resolvedSequences.get(attrPlan);
            for (final AnimationKeyframe kf : attrPlan.keyframesToWrite()) {
                if (!actualFrames.contains(kf.frame())) {
                    return false;
                }
                if (attrPlan.kind() == AnimationAttributeKind.POINT) {
                    final Point2 pt = kf.pointValue().orElseThrow();
                    final float[] actual = core.pointValueOf(nativeAttr, kf.frame());
                    if (Float.compare(actual[0], pt.x()) != 0 || Float.compare(actual[1], pt.y()) != 0) {
                        return false;
                    }
                    if (kf.pointCorner().isPresent()
                            && !trackAccessor.matchesPointCorner(
                                    nativeAttr, kf.frame(), kf.pointCorner().get(), verifyIndex)) {
                        return false;
                    }
                } else {
                    final double actual = core.scalarValue(nativeAttr, kf.frame());
                    final double expected = kf.value().orElseThrow();
                    if (attrPlan.kind() == AnimationAttributeKind.INTEGER) {
                        if (Math.round(actual) != Math.round(expected)) {
                            return false;
                        }
                    } else if (Math.abs(actual - expected) > 1e-4) {
                        return false;
                    }
                    if (attrPlan.kind() == AnimationAttributeKind.FLOAT && sequence != null) {
                        if (kf.curveType().isPresent()) {
                            final Object actualCurve = core.handles()
                                    .trackCurve()
                                    .mutableSequenceCurveType()
                                    .invoke(sequence, kf.frame());
                            if (actualCurve
                                    != core.curveTypeConstant(kf.curveType().get())) {
                                return false;
                            }
                        }
                        if (!matchesHandles(
                                sequence,
                                kf.frame(),
                                kf.inHandle().orElse(null),
                                kf.outHandle().orElse(null),
                                kf.forceFixSmoothHandle().orElse(null))) {
                            return false;
                        }
                    }
                }
            }
            if (sequence != null) {
                for (final AnimationBezierKeyPastePlan.AdjacentHandleUpdate adj : attrPlan.adjacentHandleUpdates()) {
                    if (adj.curveType().isPresent()) {
                        final Object actualCurve = core.handles()
                                .trackCurve()
                                .mutableSequenceCurveType()
                                .invoke(sequence, adj.frame());
                        if (actualCurve
                                != core.curveTypeConstant(adj.curveType().get())) {
                            return false;
                        }
                    }
                    if (adj.outHandle().isPresent()
                            && !matchesHandles(
                                    sequence, adj.frame(), null, adj.outHandle().get(), null)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean matchesHandles(
            final Object sequence,
            final int frame,
            final AnimationBezierHandle expectedIn,
            final AnimationBezierHandle expectedOut,
            final Boolean expectedForceFixSmoothHandle) {
        if (expectedIn == null && expectedOut == null && expectedForceFixSmoothHandle == null) {
            return true;
        }
        final Object point = core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return false;
        }
        if (expectedIn != null) {
            final HandleData actualIn = handleData(
                    core, core.handles().trackCurve().bezierPointPrev().invoke(point));
            if (!matchesHandle(actualIn, expectedIn)) {
                return false;
            }
        }
        if (expectedOut != null) {
            final HandleData actualOut = handleData(
                    core, core.handles().trackCurve().bezierPointNext().invoke(point));
            if (!matchesHandle(actualOut, expectedOut)) {
                return false;
            }
        }
        if (expectedForceFixSmoothHandle != null
                && !trackAccessor.matchesForceFixSmoothHandlePoint(point, expectedForceFixSmoothHandle)) {
            return false;
        }
        return true;
    }

    private static boolean matchesHandle(final HandleData actual, final AnimationBezierHandle expected) {
        if (actual == null) {
            return false;
        }
        return Math.abs(actual.frame() - expected.frame()) <= 1e-3f
                && Math.abs(actual.value() - expected.value()) <= 1e-4
                && actual.corner() == expected.corner();
    }

    private Object requireParameterEffect(final ProjectedTrack pt) {
        final Object effectManager =
                core.handles().trackCurve().trackSourceEffectManager().invoke(pt.trackSource);
        if (effectManager == null) {
            throw new IllegalStateException("Track has no effect manager: " + pt.guid());
        }
        final List<?> effects = core.list(
                core.handles().pasteParameter().effectManagerEffects().invoke(effectManager),
                "Editor animation track effects");
        for (final Object effect : effects) {
            if (effect != null
                    && core.handles().pasteParameter().effectParameterClass().isInstance(effect)) {
                return effect;
            }
        }
        throw new IllegalStateException("LIVE2D_MODEL track has no Live2DParameter effect: " + pt.guid());
    }

    private Object lookupModelParameterSource(
            final ProjectedTrack pt, final String paramId, final Map<String, Map<String, Object>> cache) {
        if (pt.kind() != AnimationTrackKind.LIVE2D_MODEL) {
            return null;
        }
        final Map<String, Object> trackCache = cache.computeIfAbsent(pt.guid(), k -> new LinkedHashMap<>());
        if (trackCache.containsKey(paramId)) {
            return trackCache.get(paramId);
        }
        if (!core.handles().trackCurve().hasTrackModelModel()
                || !core.handles().pasteParameter().hasModelSourceParameterSourceSet()
                || !core.handles().pasteParameter().hasParameterSourceSetGetById()) {
            trackCache.put(paramId, null);
            return null;
        }
        final Object modelSource = core.handles().trackCurve().trackModelModel().invoke(pt.trackSource);
        if (modelSource == null) {
            trackCache.put(paramId, null);
            return null;
        }
        final Object paramSet =
                core.handles().pasteParameter().modelSourceParameterSourceSet().invoke(modelSource);
        if (paramSet == null) {
            trackCache.put(paramId, null);
            return null;
        }
        final Object paramIdObj =
                core.handles().pasteParameter().parameterIdCreate().construct(paramId);
        final Object paramSource =
                core.handles().pasteParameter().parameterSourceSetGetById().invoke(paramSet, paramIdObj);
        trackCache.put(paramId, paramSource);
        return paramSource;
    }

    private double[] readAttrRange(final ProjectedAttribute pa) {
        if (pa.kind() != AnimationAttributeKind.FLOAT
                || !core.handles().pasteParameter().hasAttrFRangeMin()
                || !core.handles().pasteParameter().hasAttrFRangeMax()) {
            return null;
        }
        final Object minObj = core.handles().pasteParameter().attrFRangeMin().invoke(pa.nativeAttribute());
        final Object maxObj = core.handles().pasteParameter().attrFRangeMax().invoke(pa.nativeAttribute());
        if (minObj instanceof Number minN && maxObj instanceof Number maxN) {
            final double min = minN.doubleValue();
            final double max = maxN.doubleValue();
            if (Double.isFinite(min) && Double.isFinite(max) && max >= min) {
                return new double[] {min, max};
            }
        }
        return null;
    }

    private double[] readParameterSourceRange(final Object paramSource) {
        if (!core.handles().pasteParameter().hasParameterSourceMinimum()
                || !core.handles().pasteParameter().hasParameterSourceMaximum()) {
            return null;
        }
        final Object minObj =
                core.handles().pasteParameter().parameterSourceMinimum().invoke(paramSource);
        final Object maxObj =
                core.handles().pasteParameter().parameterSourceMaximum().invoke(paramSource);
        if (minObj instanceof Number minN && maxObj instanceof Number maxN) {
            final double min = minN.doubleValue();
            final double max = maxN.doubleValue();
            if (Double.isFinite(min) && Double.isFinite(max) && max >= min) {
                return new double[] {min, max};
            }
        }
        return null;
    }

    private boolean readAttributeActive(final Object nativeAttr, final boolean fallback) {
        if (!core.handles().trackCurve().hasAttrActive()) {
            return fallback;
        }
        final Object raw = core.handles().trackCurve().attrActive().invoke(nativeAttr);
        return raw instanceof Boolean b ? b : fallback;
    }

    /** Shared live track traversal, metadata, keyframe, and Bezier handle accessor for {@link ProjectedScene}. */
    static final class TrackAccessor {

        private final ProjectedScene scene;
        private final EditorTimelineAccessCore core;

        TrackAccessor(final ProjectedScene scene) {
            this.scene = scene;
            this.core = scene.core;
        }

        void writeKeyframe(final AnimationAttributeKind kind, final Object nativeAttr, final AnimationKeyframe kf) {
            if (kind == AnimationAttributeKind.POINT) {
                final Point2 pt = kf.pointValue().orElseThrow();
                core.handles().trackCurve().attrPtSetValueAuto().invoke(nativeAttr, kf.frame(), pt.x(), pt.y());
                return;
            }
            final double val = kf.value().orElseThrow();
            if (kind == AnimationAttributeKind.INTEGER) {
                core.handles().trackCurve().attrISetValueAuto().invoke(nativeAttr, kf.frame(), val);
                return;
            }
            final Object curveConst = core.curveTypeConstant(kf.curveType().orElse(AnimationCurveType.LINEAR));
            core.setFloatKeyframeWithCurveType(nativeAttr, kf.frame(), val, curveConst);
        }

        void writeBezierHandles(
                final Object sequence,
                final int frame,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle) {
            writeBezierState(sequence, frame, inHandle, outHandle, null);
        }

        void writeBezierState(
                final Object sequence,
                final int frame,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle,
                final Boolean forceFixSmoothHandle) {
            if (inHandle == null && outHandle == null && forceFixSmoothHandle == null) {
                return;
            }
            final Object point =
                    core.handles().trackCurve().mutableSequencePoint().invoke(sequence, frame);
            if (point == null) {
                throw new IllegalStateException("Keyframe disappeared before bezier handle write at frame " + frame);
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
            if (inHandle != null) {
                writeControlPoint(core.handles().trackCurve().bezierPointPrev().invoke(point), inHandle);
            }
            if (outHandle != null) {
                writeControlPoint(core.handles().trackCurve().bezierPointNext().invoke(point), outHandle);
            }
            if (forceFixSmoothHandle != null) {
                core.handles().trackCurve().bezierPointSetForceFixSmoothHandle().invoke(point, forceFixSmoothHandle);
            }
        }

        void writePointCorners(
                final Object nativeAttr,
                final List<AnimationKeyframe> keyframes,
                final TimelineTransactionIndex txIndex) {
            Object pointSequence = null;
            boolean dirty = false;
            for (final AnimationKeyframe kf : keyframes) {
                if (kf.pointCorner().isEmpty()) {
                    continue;
                }
                if (pointSequence == null) {
                    pointSequence = EditorTimelinePointSupport.pointSequence(core, nativeAttr);
                    if (pointSequence == null) {
                        throw new IllegalStateException("Editor animation point attribute sequence is not mutable.");
                    }
                }
                final Object point = txIndex.findPointTns(pointSequence, kf.frame());
                if (point == null) {
                    throw new IllegalStateException(
                            "Keyframe disappeared before point corner write at frame " + kf.frame());
                }
                core.handles()
                        .pointCurve()
                        .ptTnsSetCorner()
                        .invoke(point, kf.pointCorner().get());
                dirty = true;
            }
            if (dirty) {
                core.handles().pointCurve().xyTnsSequenceSetDirty().invoke(pointSequence);
            }
        }

        boolean matchesForceFixSmoothHandlePoint(final Object bezierPoint, final boolean expected) {
            core.requireInstance(
                    "cubism.editor-model.bezier-point.class", bezierPoint, "Editor animation bezier point is invalid.");
            return core.flag(
                            core.handles()
                                    .trackCurve()
                                    .bezierPointForceFixSmoothHandle()
                                    .invoke(bezierPoint),
                            "Editor animation bezier force-fix smooth handle")
                    == expected;
        }

        boolean matchesPointCorner(
                final Object nativeAttr,
                final int frame,
                final boolean expected,
                final TimelineTransactionIndex verifyIndex) {
            final Object pointSequence = EditorTimelinePointSupport.pointSequence(core, nativeAttr);
            if (pointSequence == null) {
                return false;
            }
            return EditorTimelinePointSupport.matchesPointCorner(
                    core, verifyIndex.pointTnsByFrame(pointSequence), frame, expected);
        }

        private void writeControlPoint(final Object controlPoint, final AnimationBezierHandle handle) {
            if (controlPoint == null) {
                throw new IllegalStateException("Bezier control point is unavailable for handle write.");
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-ctrl-point.class",
                    controlPoint,
                    "Editor animation bezier control point is invalid.");
            core.handles().trackCurve().bezierCtrlPointSetPos().invoke(controlPoint, handle.frame());
            core.handles().trackCurve().bezierCtrlPointSetValue().invoke(controlPoint, handle.value());
            core.handles().trackCurve().bezierCtrlPointSetCorner().invoke(controlPoint, handle.corner());
        }

        List<AnimationKeyframe> readLiveKeyframes(final ProjectedAttribute pa) {
            final List<KeyData> keys = pa.captureKeys();
            final List<AnimationKeyframe> result = new ArrayList<>(keys.size());
            for (final KeyData key : keys) {
                if (pa.kind() == AnimationAttributeKind.POINT) {
                    result.add(AnimationKeyframe.point(
                            key.frame(), key.pointX(), key.pointY(), Optional.ofNullable(key.pointCorner())));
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
                            key.frame(),
                            key.value(),
                            curve,
                            Optional.ofNullable(inH),
                            Optional.ofNullable(outH),
                            Optional.ofNullable(key.forceFixSmoothHandle())));
                }
            }
            return result;
        }

        void collectLiveTracks(
                final List<AnimationTrack> sourceTracks,
                final Map<String, ProjectedTrack> trackByGuid,
                final Map<String, ProjectedAttribute> attrByGuid) {
            collectLiveTracks(sourceTracks, trackByGuid, attrByGuid, null, null);
        }

        void collectLiveTracks(
                final List<AnimationTrack> sourceTracks,
                final Map<String, ProjectedTrack> trackByGuid,
                final Map<String, ProjectedAttribute> attrByGuid,
                final Map<String, Map<String, ProjectedAttribute>> paramAttrByTrackAndParamId) {
            collectLiveTracks(sourceTracks, trackByGuid, attrByGuid, paramAttrByTrackAndParamId, null);
        }

        void collectLiveTracksWithOwners(
                final List<AnimationTrack> sourceTracks,
                final Map<String, ProjectedTrack> trackByGuid,
                final Map<String, ProjectedTrack> attrOwnerByGuid,
                final Map<String, ProjectedAttribute> attrByGuid) {
            collectLiveTracks(sourceTracks, trackByGuid, attrByGuid, null, attrOwnerByGuid);
        }

        private void collectLiveTracks(
                final List<AnimationTrack> sourceTracks,
                final Map<String, ProjectedTrack> trackByGuid,
                final Map<String, ProjectedAttribute> attrByGuid,
                final Map<String, Map<String, ProjectedAttribute>> paramAttrByTrackAndParamId,
                final Map<String, ProjectedTrack> attrOwnerByGuid) {
            for (final AnimationTrack track : sourceTracks) {
                if (track instanceof ProjectedTrack pt) {
                    trackByGuid.put(pt.guid(), pt);
                    final Map<String, ProjectedAttribute> byParam = paramAttrByTrackAndParamId != null
                            ? paramAttrByTrackAndParamId.computeIfAbsent(pt.guid(), k -> new LinkedHashMap<>())
                            : null;
                    for (final AnimationAttribute attr : pt.attributes()) {
                        if (attr instanceof ProjectedAttribute pa) {
                            attrByGuid.put(pa.guid(), pa);
                            if (byParam != null && pa.parameterId().isPresent()) {
                                byParam.put(pa.parameterId().get().value(), pa);
                            }
                            if (attrOwnerByGuid != null) {
                                attrOwnerByGuid.put(pa.guid(), pt);
                            }
                        }
                    }
                }
                collectLiveTracks(
                        track.children(), trackByGuid, attrByGuid, paramAttrByTrackAndParamId, attrOwnerByGuid);
            }
        }

        boolean readLiveBezierRestricted() {
            if (!core.handles().sceneMovie().hasSceneSourceMovieInfo()
                    || !core.handles().sceneMovie().hasMovieInfoBezierRestricted()) {
                return false;
            }
            final Object info =
                    core.handles().sceneMovie().sceneSourceMovieInfo().invoke(scene.sceneSource);
            if (info == null) {
                return false;
            }
            final Object flag =
                    core.handles().sceneMovie().movieInfoBezierRestricted().invoke(info);
            return flag instanceof Boolean b && b;
        }

        int readTrackStart(final Object trackSource, final int fallback) {
            if (!core.handles().trackCurve().hasTrackSourceStart()) {
                return fallback;
            }
            final Object raw = core.handles().trackCurve().trackSourceStart().invoke(trackSource);
            return raw instanceof Number n ? n.intValue() : fallback;
        }

        int readTrackDuration(final Object trackSource, final int fallback) {
            if (!core.handles().trackCurve().hasTrackSourceDuration()) {
                return fallback;
            }
            final Object raw = core.handles().trackCurve().trackSourceDuration().invoke(trackSource);
            return raw instanceof Number n ? n.intValue() : fallback;
        }

        boolean readTrackEditable(final Object trackSource, final boolean fallback) {
            if (!core.handles().trackCurve().hasTrackSourceEditable()) {
                return fallback;
            }
            final Object raw = core.handles().trackCurve().trackSourceEditable().invoke(trackSource);
            return raw instanceof Boolean b ? b : fallback;
        }

        boolean readAttributeEditable(final Object nativeAttr, final boolean fallback) {
            if (!core.handles().trackCurve().hasAttrEditable()) {
                return fallback;
            }
            final Object raw = core.handles().trackCurve().attrEditable().invoke(nativeAttr);
            return raw instanceof Boolean b ? b : fallback;
        }
    }
}
