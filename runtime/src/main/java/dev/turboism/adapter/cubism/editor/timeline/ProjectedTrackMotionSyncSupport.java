package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.editor.timeline.bake.RangeScopedCurveBakeSupport;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/** Track-scoped temporary MotionSync read, write, and async bake helpers for {@link ProjectedTrack}. */
final class ProjectedTrackMotionSyncSupport {

    private static final String LIVE2D_PARAM_ATTR_PREFIX = "live2dParam_";

    private ProjectedTrackMotionSyncSupport() {}

    static Optional<AnimationTrackMotionSyncState> motionSyncState(final ProjectedTrack track) {
        if (track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3) {
            return Optional.empty();
        }
        final EditorTimelineAccessCore core = track.core;
        core.requireTemporaryMotionSyncReadAuthorization();
        return EditorHostThread.dispatch("Read track MotionSync state", () -> {
            core.requireCurrent();
            return Optional.of(NativeMotionSyncBridge.readTrackMotionSyncState(
                    core.resolver, track.sceneSource, trackGuidObject(track)));
        });
    }

    static AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final ProjectedTrack track, final List<MotionSyncSettings.Setting> settings) {
        Objects.requireNonNull(settings, "settings");
        if (settings.isEmpty()) {
            throw new IllegalArgumentException("settings must be non-empty");
        }
        new MotionSyncSettings.DocumentSpec(settings);
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        return EditorHostThread.dispatch("Load temporary MotionSync settings", () -> {
            core.requireTemporaryMotionSyncWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
            final Object trackGuid = trackGuidObject(track);
            final Object temporaryMap =
                    NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, track.sceneSource);
            final AnimationTrackMotionSyncState before =
                    NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, track.sceneSource, trackGuid);
            final Set<String> existingIds = new HashSet<>();
            for (final MotionSyncSettings.Setting existing : before.referredSettings()) {
                existingIds.add(existing.id());
            }
            final Set<String> expectedUncollidedIds = new HashSet<>();
            for (final MotionSyncSettings.Setting requested : settings) {
                if (!existingIds.contains(requested.id())) {
                    expectedUncollidedIds.add(requested.id());
                }
            }
            final int expectedMinTemporaryCount = before.temporarySettings().size() + settings.size();
            final List<Object> nativeSettings = NativeMotionSyncBridge.toNativeSettings(core.resolver, settings);
            final String label = "Turboism: Load Temporary MotionSync Settings";
            core.writeWithUndos(
                    sceneDocument,
                    label,
                    List.of(
                            () -> core.handles()
                                    .animation()
                                    .newSimpleUndoCreate()
                                    .construct(label, temporaryMap, null),
                            () -> core.handles()
                                    .editLifecycle()
                                    .tempMotionSyncMapTempoInfoListUndo()
                                    .invoke(temporaryMap)),
                    () -> core.handles()
                            .editLifecycle()
                            .tempMotionSyncMapLoadSources()
                            .invoke(temporaryMap, trackGuid, nativeSettings),
                    () -> {
                        final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                        if (!after.hasTemporarySettings()
                                || after.temporarySettings().size() < expectedMinTemporaryCount) {
                            return false;
                        }
                        final Set<String> afterTempIds = new HashSet<>();
                        for (final MotionSyncSettings.Setting temp : after.temporarySettings()) {
                            afterTempIds.add(temp.id());
                        }
                        return afterTempIds.containsAll(expectedUncollidedIds);
                    });
            return NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, track.sceneSource, trackGuid);
        });
    }

    static Optional<String> resetTemporaryMotionSyncTarget(final ProjectedTrack track, final String settingId) {
        if (settingId == null || settingId.isBlank()) {
            throw new IllegalArgumentException("settingId must be non-blank");
        }
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        return EditorHostThread.dispatch("Reset temporary MotionSync target", () -> {
            core.requireTemporaryMotionSyncWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
            final Object trackGuid = trackGuidObject(track);
            final Object temporaryMap =
                    NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, track.sceneSource);
            final Object nativeSource = NativeMotionSyncBridge.findTemporaryTrackSettingById(
                    core.resolver, temporaryMap, trackGuid, settingId);
            if (nativeSource == null) {
                throw new IllegalArgumentException("Unknown track MotionSync setting id: " + settingId);
            }
            final boolean wasTemporary = Boolean.TRUE.equals(core.handles()
                    .editLifecycle()
                    .tempMotionSyncMapIsTemporary()
                    .invoke(temporaryMap, trackGuid, nativeSource));
            final AtomicReference<String> updatedId = new AtomicReference<>();
            final String label = "Turboism: Reset Temporary MotionSync Target";
            core.writeWithUndos(
                    sceneDocument,
                    label,
                    List.of(
                            () -> core.handles()
                                    .animation()
                                    .newSimpleUndoCreate()
                                    .construct(label, temporaryMap, null),
                            () -> core.handles()
                                    .editLifecycle()
                                    .tempMotionSyncMapTempoInfoListUndo()
                                    .invoke(temporaryMap)),
                    () -> {
                        final Object raw = core.handles()
                                .editLifecycle()
                                .tempMotionSyncMapResetSourceListAndUpdateTargetId()
                                .invoke(temporaryMap, trackGuid, nativeSource);
                        updatedId.set(raw instanceof String s && !s.isBlank() ? s : null);
                    },
                    () -> {
                        final String targetId = updatedId.get();
                        if (targetId == null) {
                            return false;
                        }
                        final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                        final boolean targetInReferred =
                                after.referredSettings().stream().anyMatch(s -> targetId.equals(s.id()));
                        if (!targetInReferred) {
                            return false;
                        }
                        if (!targetId.equals(settingId)) {
                            final boolean targetIsTemporary =
                                    after.temporarySettings().stream().anyMatch(s -> targetId.equals(s.id()));
                            final boolean originalStillReferred =
                                    after.referredSettings().stream().anyMatch(s -> settingId.equals(s.id()));
                            return targetIsTemporary && originalStillReferred;
                        }
                        return !wasTemporary
                                || after.temporarySettings().stream().anyMatch(s -> targetId.equals(s.id()));
                    });
            return Optional.ofNullable(updatedId.get());
        });
    }

    static void clearTemporaryMotionSyncSettings(final ProjectedTrack track) {
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        EditorHostThread.dispatch("Clear temporary MotionSync settings", () -> {
            core.requireTemporaryMotionSyncWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
            final Object trackGuid = trackGuidObject(track);
            final Object temporaryMap =
                    NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, track.sceneSource);
            final String label = "Turboism: Clear Temporary MotionSync Settings";
            core.writeWithUndos(
                    sceneDocument,
                    label,
                    List.of(
                            () -> core.handles()
                                    .animation()
                                    .newSimpleUndoCreate()
                                    .construct(label, temporaryMap, null),
                            () -> core.handles()
                                    .editLifecycle()
                                    .tempMotionSyncMapTempoInfoListUndo()
                                    .invoke(temporaryMap)),
                    () -> core.handles()
                            .editLifecycle()
                            .tempMotionSyncMapRemoveAllTemporarySources()
                            .invoke(temporaryMap, trackGuid),
                    () -> {
                        final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                        return !after.hasTemporarySettings() && !after.accessibleSettingTemporary();
                    });
            return null;
        });
    }

    static CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final ProjectedTrack track, final MotionSyncSettings.TrackBakeRequest request) {
        Objects.requireNonNull(request, "request");
        requireTemporaryMotionSyncTrack(track);
        final EditorTimelineAccessCore core = track.core;
        core.requireTrackMotionSyncBakeAuthorization(request.commitToTrack());
        final Object trackGuid = EditorHostThread.dispatch("Bake MotionSync curves", () -> {
            core.requireCurrent();
            return trackGuidObject(track);
        });
        return NativeMotionSyncBridge.bakeTrackAsync(
                core.resolver,
                core.modelGuard(),
                core.identity(),
                core.model(),
                track.sceneSource,
                trackGuid,
                track,
                request);
    }

    static int commitMotionSyncBake(
            final ProjectedTrack track,
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes,
            final int startFrame,
            final int frameCount,
            final MotionSyncSettings.BakeOptions options) {
        Objects.requireNonNull(parameterKeyframes, "parameterKeyframes");
        Objects.requireNonNull(options, "options");
        return EditorHostThread.dispatch(
                "Cubism animation track MotionSync bake commit",
                () -> commitMotionSyncBakeOnEdt(track, parameterKeyframes, startFrame, frameCount, options));
    }

    private static int commitMotionSyncBakeOnEdt(
            final ProjectedTrack track,
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes,
            final int startFrame,
            final int frameCount,
            final MotionSyncSettings.BakeOptions options) {
        final EditorTimelineAccessCore core = track.core;
        core.requireWriteAuthorization();
        core.requireCurrent();
        final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(track.trackSource, AnimationBakingBridge.BakeKind.MOTION_SYNC);
        try {
            final Map<ParameterId, ProjectedAttribute> attrsByParam = new LinkedHashMap<>();
            for (final AnimationAttribute attr : track.attributes) {
                if (attr instanceof ProjectedAttribute projected) {
                    projected.parameterId().ifPresent(paramId -> attrsByParam.putIfAbsent(paramId, projected));
                }
            }

            final List<MatchedBakeAttribute> matched = new ArrayList<>();
            final List<Object> undoTargets = new ArrayList<>();
            final IdentityHashMap<Object, Boolean> seenTargets = new IdentityHashMap<>();

            final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
            final GeneratedTimelineSceneMovieCallSites sm = core.handles().sceneMovie();
            final boolean adjustLength = options.adjustTrackLength();
            final int requiredEnd = startFrame + frameCount;
            final boolean hasTrackStart = tc.hasTrackSourceStart();
            final boolean hasTrackSetStart = tc.hasTrackSourceSetStart();
            final boolean hasTrackDuration = tc.hasTrackSourceDuration();
            final boolean hasTrackSetDuration = tc.hasTrackSourceSetDuration();
            final int currentTrackStart = adjustLength && hasTrackStart
                    ? core.intValue(
                            tc.trackSourceStart().invoke(track.trackSource), "Editor animation track start frame")
                    : track.startFrame();
            final int currentTrackDuration = adjustLength && hasTrackDuration
                    ? core.intValue(
                            tc.trackSourceDuration().invoke(track.trackSource), "Editor animation track duration")
                    : track.durationFrames();
            final int targetTrackStart =
                    adjustLength && hasTrackSetStart ? Math.min(currentTrackStart, startFrame) : currentTrackStart;
            final int targetTrackEnd = adjustLength
                    ? Math.max(currentTrackStart + currentTrackDuration, requiredEnd)
                    : currentTrackStart + currentTrackDuration;
            final int targetTrackDuration =
                    adjustLength ? Math.max(1, targetTrackEnd - targetTrackStart) : currentTrackDuration;
            final boolean updateTrackStart = adjustLength && hasTrackSetStart && targetTrackStart != currentTrackStart;
            final boolean updateTrackDuration =
                    adjustLength && hasTrackSetDuration && targetTrackDuration != currentTrackDuration;

            final boolean hasSceneMovieInfo = sm.hasSceneSourceMovieInfo();
            final Object movieInfo = adjustLength && hasSceneMovieInfo
                    ? sm.sceneSourceMovieInfo().invoke(track.sceneSource)
                    : null;
            final boolean canUpdateSceneDuration =
                    movieInfo != null && sm.hasMovieInfoDuration() && sm.hasMovieInfoSetDuration();
            final int currentSceneDuration = canUpdateSceneDuration
                    ? core.intValue(sm.movieInfoDuration().invoke(movieInfo), "Editor animation scene duration")
                    : 0;
            final int targetSceneDuration =
                    canUpdateSceneDuration ? Math.max(currentSceneDuration, requiredEnd) : currentSceneDuration;
            final boolean canUpdateWorkspaceStart =
                    movieInfo != null && sm.hasMovieInfoWorkspaceStart() && sm.hasMovieInfoSetWorkspaceStart();
            final int currentWorkspaceStart = canUpdateWorkspaceStart
                    ? core.intValue(
                            sm.movieInfoWorkspaceStart().invoke(movieInfo), "Editor animation scene workspace start")
                    : 0;
            final int targetWorkspaceStart =
                    canUpdateWorkspaceStart ? Math.min(currentWorkspaceStart, startFrame) : currentWorkspaceStart;
            final boolean canUpdateWorkspaceEnd =
                    movieInfo != null && sm.hasMovieInfoWorkspaceEnd() && sm.hasMovieInfoSetWorkspaceEnd();
            final int currentWorkspaceEnd = canUpdateWorkspaceEnd
                    ? core.intValue(
                            sm.movieInfoWorkspaceEnd().invoke(movieInfo), "Editor animation scene workspace end")
                    : 0;
            final int targetWorkspaceEnd =
                    canUpdateWorkspaceEnd ? Math.max(currentWorkspaceEnd, requiredEnd) : currentWorkspaceEnd;
            final boolean updateSceneDuration = canUpdateSceneDuration && targetSceneDuration != currentSceneDuration;
            final boolean updateWorkspaceStart =
                    canUpdateWorkspaceStart && targetWorkspaceStart != currentWorkspaceStart;
            final boolean updateWorkspaceEnd = canUpdateWorkspaceEnd && targetWorkspaceEnd != currentWorkspaceEnd;
            final boolean updateMovieInfo = updateSceneDuration || updateWorkspaceStart || updateWorkspaceEnd;

            if ((updateTrackStart || updateTrackDuration)
                    && seenTargets.putIfAbsent(track.trackSource, Boolean.TRUE) == null) {
                undoTargets.add(track.trackSource);
            }
            if (updateMovieInfo && seenTargets.putIfAbsent(movieInfo, Boolean.TRUE) == null) {
                undoTargets.add(movieInfo);
            }

            for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
                final Map<Integer, Double> frames = entry.getValue();
                if (frames == null || frames.isEmpty()) {
                    continue;
                }
                final ProjectedAttribute attr = AnimationBakingBridge.resolveParameterTrack(
                        track.trackSource, entry.getKey(), () -> attrsByParam.get(entry.getKey()));
                if (attr == null) {
                    continue;
                }
                attr.validateScalarWritable();
                int minFrame = Integer.MAX_VALUE;
                int maxFrame = Integer.MIN_VALUE;
                for (final Map.Entry<Integer, Double> kf : frames.entrySet()) {
                    final int frame = Objects.requireNonNull(kf.getKey(), "frame");
                    final double value = Objects.requireNonNull(kf.getValue(), "value");
                    if (!Double.isFinite(value)) {
                        throw new IllegalArgumentException("keyframe value must be finite");
                    }
                    if (frame < minFrame) {
                        minFrame = frame;
                    }
                    if (frame > maxFrame) {
                        maxFrame = frame;
                    }
                }
                final Object nativeAttr =
                        AnimationBakingBridge.resolveCurveBuilder(track.trackSource, attr, attr::nativeAttribute);
                final RangeScopedCurveBakeSupport.OutOfRangeKeyframes outOfRange =
                        inspectOutOfRangeKeyframesOnEdt(core, nativeAttr, minFrame, maxFrame);
                matched.add(new MatchedBakeAttribute(attr, nativeAttr, frames, minFrame, maxFrame, outOfRange));
                if (seenTargets.putIfAbsent(nativeAttr, Boolean.TRUE) == null) {
                    undoTargets.add(nativeAttr);
                }
            }

            if (undoTargets.isEmpty()) {
                return 0;
            }

            final int[] written = {0};
            core.writeBatch(
                    sceneDocument,
                    undoTargets,
                    "Turboism: Bake MotionSync Curves",
                    () -> {
                        if (updateTrackStart) {
                            core.handles()
                                    .trackCurve()
                                    .trackSourceSetStart()
                                    .invoke(track.trackSource, targetTrackStart);
                        }
                        if (updateTrackDuration) {
                            core.handles()
                                    .trackCurve()
                                    .trackSourceSetDuration()
                                    .invoke(track.trackSource, targetTrackDuration);
                        }
                        if (updateSceneDuration) {
                            core.handles().sceneMovie().movieInfoSetDuration().invoke(movieInfo, targetSceneDuration);
                        }
                        if (updateWorkspaceStart) {
                            core.handles()
                                    .sceneMovie()
                                    .movieInfoSetWorkspaceStart()
                                    .invoke(movieInfo, targetWorkspaceStart);
                        }
                        if (updateWorkspaceEnd) {
                            core.handles()
                                    .sceneMovie()
                                    .movieInfoSetWorkspaceEnd()
                                    .invoke(movieInfo, targetWorkspaceEnd);
                        }
                        final GeneratedTimelineTrackCurveCallSites curve =
                                core.handles().trackCurve();
                        final IdentityHashMap<Object, Boolean> writtenAttrs = new IdentityHashMap<>();
                        for (final MatchedBakeAttribute item : matched) {
                            final Object valueData = curve.hasAttrFValueData()
                                    ? curve.attrFValueData().invoke(item.nativeAttr())
                                    : null;
                            final RangeScopedCurveBakeSupport.OutOfRangeKeyframes outOfRange =
                                    writtenAttrs.putIfAbsent(item.nativeAttr(), Boolean.TRUE) == null
                                            ? item.outOfRange()
                                            : inspectOutOfRangeKeyframesOnEdt(
                                                    core, item.nativeAttr(), item.minFrame(), item.maxFrame());
                            applyRangeScopedBakedCurveOnEdt(
                                    core,
                                    item.nativeAttr(),
                                    valueData,
                                    item.minFrame(),
                                    item.maxFrame(),
                                    item.frames(),
                                    options.makingCurve(),
                                    null,
                                    outOfRange);
                            written[0] += countPersistedKeyframesInRange(
                                    core,
                                    item.nativeAttr(),
                                    item.minFrame(),
                                    item.maxFrame(),
                                    item.frames().size());
                        }
                    },
                    () -> verifyMotionSyncBakeApplied(
                            core,
                            track.trackSource,
                            movieInfo,
                            updateTrackStart,
                            targetTrackStart,
                            updateTrackDuration,
                            targetTrackDuration,
                            updateSceneDuration,
                            targetSceneDuration,
                            updateWorkspaceStart,
                            targetWorkspaceStart,
                            updateWorkspaceEnd,
                            targetWorkspaceEnd,
                            matched));
            return written[0];
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    private static int countPersistedKeyframesInRange(
            final EditorTimelineAccessCore core,
            final Object nativeAttr,
            final int minFrame,
            final int maxFrame,
            final int fallbackCount) {
        final Object rawFrames = core.handles().trackCurve().attrKeyFrames().invoke(nativeAttr);
        if (!(rawFrames instanceof int[] persisted) || persisted.length == 0) {
            return fallbackCount;
        }
        int inRange = 0;
        for (final int frame : persisted) {
            if (frame >= minFrame && frame <= maxFrame) {
                inRange++;
            }
        }
        return inRange > 0 ? inRange : fallbackCount;
    }

    private static boolean verifyMotionSyncBakeApplied(
            final EditorTimelineAccessCore core,
            final Object trackSource,
            final Object movieInfo,
            final boolean updateTrackStart,
            final int targetTrackStart,
            final boolean updateTrackDuration,
            final int targetTrackDuration,
            final boolean updateSceneDuration,
            final int targetSceneDuration,
            final boolean updateWorkspaceStart,
            final int targetWorkspaceStart,
            final boolean updateWorkspaceEnd,
            final int targetWorkspaceEnd,
            final List<MatchedBakeAttribute> matched) {
        if (updateTrackStart
                && core.intValue(
                                core.handles().trackCurve().trackSourceStart().invoke(trackSource),
                                "Editor animation track start frame")
                        != targetTrackStart) {
            return false;
        }
        if (updateTrackDuration
                && core.intValue(
                                core.handles()
                                        .trackCurve()
                                        .trackSourceDuration()
                                        .invoke(trackSource),
                                "Editor animation track duration")
                        != targetTrackDuration) {
            return false;
        }
        if (updateSceneDuration
                && core.intValue(
                                core.handles().sceneMovie().movieInfoDuration().invoke(movieInfo),
                                "Editor animation scene duration")
                        != targetSceneDuration) {
            return false;
        }
        if (updateWorkspaceStart
                && core.intValue(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoWorkspaceStart()
                                        .invoke(movieInfo),
                                "Editor animation scene workspace start")
                        != targetWorkspaceStart) {
            return false;
        }
        if (updateWorkspaceEnd
                && core.intValue(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoWorkspaceEnd()
                                        .invoke(movieInfo),
                                "Editor animation scene workspace end")
                        != targetWorkspaceEnd) {
            return false;
        }
        for (final MatchedBakeAttribute item : matched) {
            final Object rawFrames = core.handles().trackCurve().attrKeyFrames().invoke(item.nativeAttr());
            if (!(rawFrames instanceof int[] persisted) || persisted.length == 0) {
                return false;
            }
            final Set<Integer> persistedFrames = new LinkedHashSet<>(persisted.length);
            boolean hasInRange = false;
            for (final int frame : persisted) {
                persistedFrames.add(frame);
                if (frame >= item.minFrame() && frame <= item.maxFrame()) {
                    hasInRange = true;
                }
            }
            if (!hasInRange) {
                return false;
            }
            for (final int preservedFrame : item.outOfRange().preservedFrames()) {
                if (!persistedFrames.contains(preservedFrame)) {
                    return false;
                }
            }
            final Object startVal = core.handles().trackCurve().attrValue().invoke(item.nativeAttr(), item.minFrame());
            final Object endVal = core.handles().trackCurve().attrValue().invoke(item.nativeAttr(), item.maxFrame());
            if (!(startVal instanceof Number sNum)
                    || !Double.isFinite(sNum.doubleValue())
                    || !(endVal instanceof Number eNum)
                    || !Double.isFinite(eNum.doubleValue())) {
                return false;
            }
        }
        return true;
    }

    private record MatchedBakeAttribute(
            ProjectedAttribute attribute,
            Object nativeAttr,
            Map<Integer, Double> frames,
            int minFrame,
            int maxFrame,
            RangeScopedCurveBakeSupport.OutOfRangeKeyframes outOfRange) {}

    static RangeScopedCurveBakeSupport.OutOfRangeKeyframes inspectOutOfRangeKeyframesOnEdt(
            final EditorTimelineAccessCore core, final Object nativeAttr, final int minFrame, final int maxFrame) {
        return RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(
                curveBakeHost(core), nativeAttr, minFrame, maxFrame);
    }

    private static void requireTemporaryMotionSyncTrack(final ProjectedTrack track) {
        if (track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Temporary MotionSync settings are only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + track.kind);
        }
    }

    private static Object trackGuidObject(final ProjectedTrack track) {
        final Object rawGuid =
                track.core.handles().trackCurve().trackSourceGuid().invoke(track.trackSource);
        if (rawGuid == null) {
            throw track.core.unavailable("Editor animation track guid is unavailable.");
        }
        return rawGuid;
    }

    static void requireLipSyncCurveFitHandlesOnEdt(final EditorTimelineAccessCore core, final boolean partialRange) {
        final var curve = core.handles().trackCurve();
        curve.mutableSequenceCompanion();
        curve.mutableSequenceOptimizeCurve();
        curve.mutableSequencePoints();
        curve.bezierPointPos();
        curve.bezierPointValue();
        if (partialRange) {
            curve.mutableSequenceCreate();
            curve.mutableSequencePoint();
            curve.mutableSequenceCurveType();
            curve.mutableSequenceSetCurveType();
            curve.bezierPointPrev();
            curve.bezierPointNext();
            curve.bezierCtrlPointPos();
            curve.bezierCtrlPointValue();
            curve.bezierCtrlPointCorner();
            curve.bezierCtrlPointSetPos();
            curve.bezierCtrlPointSetValue();
            curve.bezierCtrlPointSetCorner();
        } else {
            curve.mutableSequenceClear();
        }
    }

    static void applyRangeScopedBakedCurveOnEdt(
            final EditorTimelineAccessCore core,
            final Object nativeAttr,
            final Object valueData,
            final int bakeStart,
            final int bakeEnd,
            final Map<Integer, Double> bakedKeyframes,
            final boolean fitCurve,
            final Object seqCompanion,
            final RangeScopedCurveBakeSupport.OutOfRangeKeyframes outOfRange) {
        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                curveBakeHost(core),
                nativeAttr,
                valueData,
                bakeStart,
                bakeEnd,
                bakedKeyframes,
                fitCurve,
                seqCompanion,
                outOfRange);
    }

    private static RangeScopedCurveBakeSupport.CurveBakeHost curveBakeHost(final EditorTimelineAccessCore core) {
        final GeneratedTimelineTrackCurveCallSites curve = core.handles().trackCurve();
        return new TimelineCurveBakeHost(core, curve);
    }

    private static final class TimelineCurveBakeHost implements RangeScopedCurveBakeSupport.CurveBakeHost {
        private final EditorTimelineAccessCore core;
        private final GeneratedTimelineTrackCurveCallSites curve;

        private TimelineCurveBakeHost(
                final EditorTimelineAccessCore core, final GeneratedTimelineTrackCurveCallSites curve) {
            this.core = core;
            this.curve = curve;
        }

        @Override
        public Object attrKeyFrames(final Object nativeAttr) {
            return curve.attrKeyFrames().invoke(nativeAttr);
        }

        @Override
        public boolean isMutableSequence(final Object valueData) {
            return valueData != null
                    && curve.hasMutableSequenceClass()
                    && curve.mutableSequenceClass().isInstance(valueData);
        }

        @Override
        public boolean hasAttrRemoveValueAuto() {
            return curve.hasAttrRemoveValueAuto();
        }

        @Override
        public void attrRemoveValueAuto(final Object nativeAttr, final int frame) {
            curve.attrRemoveValueAuto().invoke(nativeAttr, frame);
        }

        @Override
        public void attrSetValueAuto(final Object nativeAttr, final int frame, final double value) {
            curve.attrSetValueAuto().invoke(nativeAttr, frame, value);
        }

        @Override
        public boolean hasMutableSequenceRemoveDoubleValueAuto() {
            return curve.hasMutableSequenceRemoveDoubleValueAuto();
        }

        @Override
        public void mutableSequenceRemoveDoubleValueAuto(final Object sequence, final int frame) {
            curve.mutableSequenceRemoveDoubleValueAuto().invoke(sequence, frame);
        }

        @Override
        public boolean hasMutableSequenceSetDoubleValueAuto() {
            return curve.hasMutableSequenceSetDoubleValueAuto();
        }

        @Override
        public void mutableSequenceSetDoubleValueAuto(final Object sequence, final int frame, final double value) {
            curve.mutableSequenceSetDoubleValueAuto().invoke(sequence, frame, value);
        }

        @Override
        public boolean hasMutableSequenceClear() {
            return curve.hasMutableSequenceClear();
        }

        @Override
        public void mutableSequenceClear(final Object sequence) {
            curve.mutableSequenceClear().invoke(sequence);
        }

        @Override
        public boolean hasMutableSequenceForceUpdate() {
            return curve.hasMutableSequenceForceUpdate();
        }

        @Override
        public void mutableSequenceForceUpdate(final Object sequence) {
            curve.mutableSequenceForceUpdate().invoke(sequence);
        }

        @Override
        public Object readMutableSequenceCompanion() {
            return curve.hasMutableSequenceCompanion()
                    ? curve.mutableSequenceCompanion().readStatic()
                    : null;
        }

        @Override
        public boolean hasMutableSequenceOptimizeCurve() {
            return curve.hasMutableSequenceOptimizeCurve();
        }

        @Override
        public void mutableSequenceOptimizeCurve(final Object companion, final Object sequence) {
            curve.mutableSequenceOptimizeCurve().invoke(companion, sequence, null);
        }

        @Override
        public boolean hasOutgoingCurveTypeHandles() {
            return curve.hasMutableSequenceCurveType() && curve.hasMutableSequenceSetCurveType();
        }

        @Override
        public Object mutableSequenceCurveType(final Object sequence, final int frame) {
            return curve.mutableSequenceCurveType().invoke(sequence, frame);
        }

        @Override
        public void mutableSequenceSetCurveType(final Object sequence, final int frame, final Object curveType) {
            curve.mutableSequenceSetCurveType().invoke(sequence, frame, curveType);
        }

        @Override
        public boolean hasMutableSequencePoint() {
            return curve.hasMutableSequencePoint();
        }

        @Override
        public Object mutableSequencePoint(final Object sequence, final int frame) {
            return curve.mutableSequencePoint().invoke(sequence, frame);
        }

        @Override
        public boolean hasBoundaryHandleHandles() {
            return curve.hasMutableSequencePoint()
                    && curve.hasBezierPointPrev()
                    && curve.hasBezierPointNext()
                    && curve.hasBezierCtrlPointPos()
                    && curve.hasBezierCtrlPointValue()
                    && curve.hasBezierCtrlPointCorner()
                    && curve.hasBezierCtrlPointSetPos()
                    && curve.hasBezierCtrlPointSetValue()
                    && curve.hasBezierCtrlPointSetCorner();
        }

        @Override
        public boolean hasPartialRangeSpliceHandles() {
            return curve.hasMutableSequenceCreate()
                    && curve.hasMutableSequencePoints()
                    && curve.hasMutableSequenceSetDoubleValueAuto()
                    && hasOutgoingCurveTypeHandles()
                    && curve.hasBezierPointPos()
                    && curve.hasBezierPointValue()
                    && hasBoundaryHandleHandles();
        }

        @Override
        public Object createMutableSequence(final Object nativeAttr, final double baseValue) {
            return curve.mutableSequenceCreate().construct(nativeAttr, baseValue);
        }

        @Override
        public Object mutableSequencePoints(final Object sequence) {
            return curve.mutableSequencePoints().invoke(sequence);
        }

        @Override
        public int bezierPointPos(final Object point) {
            return core.intValue(curve.bezierPointPos().invoke(point), "optimized keyframe frame");
        }

        @Override
        public double bezierPointValue(final Object point) {
            return core.doubleValue(curve.bezierPointValue().invoke(point), "optimized keyframe value");
        }

        @Override
        public Object bezierPointPrev(final Object point) {
            return curve.bezierPointPrev().invoke(point);
        }

        @Override
        public Object bezierPointNext(final Object point) {
            return curve.bezierPointNext().invoke(point);
        }

        @Override
        public float bezierCtrlPointPos(final Object ctrlPoint) {
            return (float) core.doubleValue(curve.bezierCtrlPointPos().invoke(ctrlPoint), "handle pos");
        }

        @Override
        public double bezierCtrlPointValue(final Object ctrlPoint) {
            return core.doubleValue(curve.bezierCtrlPointValue().invoke(ctrlPoint), "handle value");
        }

        @Override
        public boolean bezierCtrlPointCorner(final Object ctrlPoint) {
            return core.flag(curve.bezierCtrlPointCorner().invoke(ctrlPoint), "handle corner");
        }

        @Override
        public void writeBezierCtrlPoint(
                final Object ctrlPoint, final float pos, final double value, final boolean corner) {
            curve.bezierCtrlPointSetPos().invoke(ctrlPoint, pos);
            curve.bezierCtrlPointSetValue().invoke(ctrlPoint, value);
            curve.bezierCtrlPointSetCorner().invoke(ctrlPoint, corner);
        }
    }

    static AnimationTrack.EffectParameterBakeResult bakeEffectToParameters(
            final ProjectedTrack track, final boolean lipSync, final boolean clearSourceEffect) {
        final String effectName = lipSync ? "LipSync" : "EyeBlink";
        final EditorTimelineAccessCore core = track.core;
        return EditorHostThread.dispatch("Cubism animation " + effectName + " parameter bake", () -> {
            requireEffectParameterBakeAuthorization(core);
            core.requireCurrent();
            final var tc = core.handles().trackCurve();
            if ((track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3)
                    || !tc.trackMotionExportableClass().isInstance(track.trackSource)) {
                throw new IllegalStateException("Track is not a motion-exportable model track: " + track.guid);
            }
            final Object nativeEffect =
                    (lipSync ? tc.trackModelLipSync() : tc.trackModelEyeBlink()).invoke(track.trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException(
                        "Motion-exportable track has no " + effectName + " effect: " + track.guid);
            }
            core.requireInstance(
                    lipSync
                            ? "cubism.editor-model.effect-lip-sync.class"
                            : "cubism.editor-model.effect-eye-blink.class",
                    nativeEffect,
                    "Editor animation " + effectName + " effect is invalid.");
            final List<ParameterId> paramIds = decodeEffectParameterIds(
                    core,
                    (lipSync ? tc.effectLipSyncParamAttrIds() : tc.effectEyeBlinkParamAttrIds()).invoke(nativeEffect));
            final Object keyParamEffect = tc.trackMotionExportableKeyParam().invoke(track.trackSource);
            final Map<String, Object> keyParamByAttrId = new LinkedHashMap<>();
            if (keyParamEffect != null) {
                for (final Object attr : core.objectArray(
                        tc.effectAttrs().invoke(keyParamEffect), "Editor animation parameter attributes")) {
                    if (attr != null) {
                        keyParamByAttrId.putIfAbsent(
                                core.text(
                                        core.handles()
                                                .sceneMovie()
                                                .idValue()
                                                .invoke(tc.attrId().invoke(attr)),
                                        "attr id"),
                                attr);
                    }
                }
            }
            final Map<ParameterId, Object> targetAttrs = new LinkedHashMap<>();
            for (final ParameterId paramId : paramIds) {
                final Object attr = keyParamByAttrId.get(LIVE2D_PARAM_ATTR_PREFIX + paramId.value());
                if (attr != null) {
                    targetAttrs.putIfAbsent(paramId, attr);
                }
            }
            final Object baker = tc.timelineEffectBakeSingleton().readStatic();
            if (baker == null) {
                throw new IllegalStateException("Cubism timeline effect baker singleton is unavailable.");
            }
            if (targetAttrs.isEmpty()) {
                return new AnimationTrack.EffectParameterBakeResult(List.of(), Map.of(), false);
            }
            final List<Object> sourceEffectAttrs = clearSourceEffect
                    ? core.objectArray(
                            tc.effectAttrs().invoke(nativeEffect),
                            "Editor animation " + effectName + " effect attributes")
                    : List.of();
            final List<Object> undoTargets = new ArrayList<>();
            final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
            for (final Object attr : targetAttrs.values()) {
                if (seen.putIfAbsent(attr, Boolean.TRUE) == null) {
                    undoTargets.add(attr);
                }
            }
            if (clearSourceEffect && seen.putIfAbsent(nativeEffect, Boolean.TRUE) == null) {
                undoTargets.add(nativeEffect);
            }
            core.writeBatch(
                    core.sceneDocument(track.fileContent, track.sceneSource),
                    undoTargets,
                    "Turboism: Bake " + effectName + " to Parameters",
                    () -> {
                        (lipSync ? tc.timelineEffectBakeLipSync() : tc.timelineEffectBakeEyeBlink())
                                .invoke(baker, track.trackSource);
                        for (final Object attr : sourceEffectAttrs) {
                            if (attr != null) {
                                tc.attrClearValue().invoke(attr);
                            }
                        }
                    },
                    () -> {
                        for (final Object attr : sourceEffectAttrs) {
                            if (attr != null && !core.keyframeFrames(attr).isEmpty()) {
                                return false;
                            }
                        }
                        return true;
                    });
            final Map<ParameterId, Integer> counts = new LinkedHashMap<>();
            for (final Map.Entry<ParameterId, Object> entry : targetAttrs.entrySet()) {
                counts.put(entry.getKey(), core.keyframeFrames(entry.getValue()).size());
            }
            return new AnimationTrack.EffectParameterBakeResult(
                    List.copyOf(targetAttrs.keySet()), counts, clearSourceEffect);
        });
    }

    private static void requireEffectParameterBakeAuthorization(final EditorTimelineAccessCore core) {
        if (!core.writeAuthorized()
                || !core.resolver.authorizesFeature(
                        EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                        EditorAnimationTimelineEditSelectorContract.EFFECT_PARAMETER_BAKE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation track effect parameter baking is unavailable without exact verified host evidence.");
        }
    }

    private static List<ParameterId> decodeEffectParameterIds(
            final EditorTimelineAccessCore core, final Object rawList) {
        if (rawList == null) {
            return List.of();
        }
        final List<?> items = core.list(rawList, "Editor animation effect parameter attribute ids");
        final List<ParameterId> result = new ArrayList<>(items.size());
        for (final Object attrId : items) {
            if (attrId == null) {
                continue;
            }
            final String raw = core.text(
                    core.handles().sceneMovie().idValue().invoke(attrId),
                    "Editor animation effect parameter attribute id");
            final String paramId =
                    raw.startsWith(LIVE2D_PARAM_ATTR_PREFIX) ? raw.substring(LIVE2D_PARAM_ATTR_PREFIX.length()) : raw;
            if (!paramId.isBlank()) {
                result.add(new ParameterId(paramId));
            }
        }
        return List.copyOf(result);
    }
}
