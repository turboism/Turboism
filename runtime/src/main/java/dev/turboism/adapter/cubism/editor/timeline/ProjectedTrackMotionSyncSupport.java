package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.editor.transaction.NativeMotionSyncLifecycleSupport;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.animation.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/** Track-scoped temporary MotionSync read, write, and async bake helpers for {@link ProjectedTrack}. */
final class ProjectedTrackMotionSyncSupport {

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
            return track.runTrackWrite(
                    AnimationTimelineLifecycleEvent.Operation.LOAD_TRACK_TEMPORARY_MOTION_SYNC,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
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
                                    final AnimationTrackMotionSyncState after =
                                            NativeMotionSyncBridge.readTrackMotionSyncState(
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
                        return NativeMotionSyncBridge.readTrackMotionSyncState(
                                core.resolver, track.sceneSource, trackGuid);
                    });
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
            return track.runTrackWrite(
                    AnimationTimelineLifecycleEvent.Operation.RESET_TRACK_TEMPORARY_MOTION_SYNC,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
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
                                    final AnimationTrackMotionSyncState after =
                                            NativeMotionSyncBridge.readTrackMotionSyncState(
                                                    core.resolver, track.sceneSource, trackGuid);
                                    final boolean targetInReferred =
                                            after.referredSettings().stream().anyMatch(s -> targetId.equals(s.id()));
                                    if (!targetInReferred) {
                                        return false;
                                    }
                                    if (!targetId.equals(settingId)) {
                                        final boolean targetIsTemporary = after.temporarySettings().stream()
                                                .anyMatch(s -> targetId.equals(s.id()));
                                        final boolean originalStillReferred = after.referredSettings().stream()
                                                .anyMatch(s -> settingId.equals(s.id()));
                                        return targetIsTemporary && originalStillReferred;
                                    }
                                    return !wasTemporary
                                            || after.temporarySettings().stream()
                                                    .anyMatch(s -> targetId.equals(s.id()));
                                });
                        return Optional.ofNullable(updatedId.get());
                    });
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
            track.runTrackWrite(
                    AnimationTimelineLifecycleEvent.Operation.CLEAR_TRACK_TEMPORARY_MOTION_SYNC,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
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
                                    final AnimationTrackMotionSyncState after =
                                            NativeMotionSyncBridge.readTrackMotionSyncState(
                                                    core.resolver, track.sceneSource, trackGuid);
                                    return !after.hasTemporarySettings() && !after.accessibleSettingTemporary();
                                });
                        return null;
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
        final record TrackBakeContext(Object trackGuid, Optional<String> sceneGuid) {}
        final TrackBakeContext ctx = EditorHostThread.dispatch("Bake MotionSync curves", () -> {
            core.requireCurrent();
            return new TrackBakeContext(trackGuidObject(track), track.resolveSceneGuidOnEdt());
        });
        return NativeMotionSyncLifecycleSupport.withBakeContext(
                core.bakeEvents(),
                ctx.sceneGuid(),
                () -> NativeMotionSyncBridge.bakeTrackAsync(
                        core.resolver,
                        core.modelGuard(),
                        core.identity(),
                        core.model(),
                        track.sceneSource,
                        ctx.trackGuid(),
                        track,
                        request));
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
                matched.add(new MatchedBakeAttribute(attr, nativeAttr, frames, minFrame, maxFrame));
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
                        for (final MatchedBakeAttribute item : matched) {
                            for (final Map.Entry<Integer, Double> kf :
                                    item.frames().entrySet()) {
                                core.handles()
                                        .trackCurve()
                                        .attrSetValueAuto()
                                        .invoke(item.nativeAttr(), kf.getKey(), kf.getValue());
                            }
                            applyNativeCurvePostProcess(core, item.nativeAttr(), options.makingCurve());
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

    private static void applyNativeCurvePostProcess(
            final EditorTimelineAccessCore core, final Object nativeAttr, final boolean makingCurve) {
        final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
        if (!tc.hasAttrFValueData() || !tc.hasMutableSequenceClass() || !tc.hasMutableSequenceCompanion()) {
            return;
        }
        final Object sequence = tc.attrFValueData().invoke(nativeAttr);
        if (sequence == null || !tc.mutableSequenceClass().isInstance(sequence)) {
            return;
        }
        final Object companion = tc.mutableSequenceCompanion().readStatic();
        if (companion == null) {
            return;
        }
        if (makingCurve) {
            if (tc.hasMutableSequenceOptimizeCurve()) {
                tc.mutableSequenceOptimizeCurve().invoke(companion, sequence, null);
                if (tc.hasMutableSequenceForceUpdate()) {
                    tc.mutableSequenceForceUpdate().invoke(sequence);
                }
            }
            return;
        }
        if (tc.hasMutableSequenceSimplifyCurve()) {
            final Object simplified = tc.mutableSequenceSimplifyCurve().invoke(companion, sequence);
            final Object activeSequence;
            if (simplified != null && simplified != sequence && tc.hasAttrFSetValueData()) {
                tc.attrFSetValueData().invoke(nativeAttr, simplified);
                activeSequence = simplified;
            } else {
                activeSequence = sequence;
            }
            if (tc.hasMutableSequenceForceUpdate()) {
                tc.mutableSequenceForceUpdate().invoke(activeSequence);
            }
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
            boolean hasInRange = false;
            for (final int frame : persisted) {
                if (frame >= item.minFrame() && frame <= item.maxFrame()) {
                    hasInRange = true;
                    break;
                }
            }
            if (!hasInRange) {
                return false;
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
            ProjectedAttribute attribute, Object nativeAttr, Map<Integer, Double> frames, int minFrame, int maxFrame) {}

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

    static void applyBakedLipSyncCurveOnEdt(
            final EditorTimelineAccessCore core,
            final Object soundLevelAttr,
            final Object valueData,
            final int bakeStart,
            final int bakeEnd,
            final Map<Integer, Double> bakedKeyframes,
            final boolean fitCurve,
            final Object seqCompanion,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter) {
        final var curve = core.handles().trackCurve();
        if (!fitCurve) {
            for (int frame = bakeStart; frame <= bakeEnd; frame++) {
                curve.mutableSequenceRemoveDoubleValueAuto().invoke(valueData, frame);
            }
            for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
                curve.mutableSequenceSetDoubleValueAuto().invoke(valueData, entry.getKey(), entry.getValue());
            }
            curve.mutableSequenceForceUpdate().invoke(valueData);
            return;
        }
        if (hasOutOfRangeBefore || hasOutOfRangeAfter) {
            final BoundaryHandleSnapshot startPrevSnapshot =
                    hasOutOfRangeBefore ? snapshotBezierHandleOnEdt(core, valueData, bakeStart, true) : null;
            final BoundaryHandleSnapshot endNextSnapshot =
                    hasOutOfRangeAfter ? snapshotBezierHandleOnEdt(core, valueData, bakeEnd, false) : null;
            final Object endOutgoingCurveType =
                    hasOutOfRangeAfter ? curve.mutableSequenceCurveType().invoke(valueData, bakeEnd) : null;
            for (int frame = bakeStart; frame <= bakeEnd; frame++) {
                curve.mutableSequenceRemoveDoubleValueAuto().invoke(valueData, frame);
            }
            optimizeAndSplicePartialRangeOnEdt(
                    core,
                    soundLevelAttr,
                    valueData,
                    bakeStart,
                    bakeEnd,
                    bakedKeyframes,
                    seqCompanion,
                    hasOutOfRangeBefore,
                    hasOutOfRangeAfter);
            if (startPrevSnapshot != null) {
                restoreBezierHandleOnEdt(core, valueData, bakeStart, true, startPrevSnapshot);
            }
            if (endNextSnapshot != null) {
                restoreBezierHandleOnEdt(core, valueData, bakeEnd, false, endNextSnapshot);
            }
            if (endOutgoingCurveType != null) {
                curve.mutableSequenceSetCurveType().invoke(valueData, bakeEnd, endOutgoingCurveType);
            }
            curve.mutableSequenceForceUpdate().invoke(valueData);
            return;
        }
        curve.mutableSequenceClear().invoke(valueData);
        for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
            curve.mutableSequenceSetDoubleValueAuto().invoke(valueData, entry.getKey(), entry.getValue());
        }
        curve.mutableSequenceOptimizeCurve().invoke(seqCompanion, valueData, null);
        curve.mutableSequenceForceUpdate().invoke(valueData);
    }

    private static void optimizeAndSplicePartialRangeOnEdt(
            final EditorTimelineAccessCore core,
            final Object soundLevelAttr,
            final Object targetSequence,
            final int fromFrame,
            final int toFrame,
            final Map<Integer, Double> bakedKeyframes,
            final Object seqCompanion,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter) {
        final var curve = core.handles().trackCurve();
        final double baseValue = bakedKeyframes.isEmpty()
                ? 0.0
                : bakedKeyframes.values().iterator().next();
        final Object tempSequence = curve.mutableSequenceCreate().construct(soundLevelAttr, baseValue);
        for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
            curve.mutableSequenceSetDoubleValueAuto().invoke(tempSequence, entry.getKey(), entry.getValue());
        }
        curve.mutableSequenceOptimizeCurve().invoke(seqCompanion, tempSequence, null);
        final Object rawPoints = curve.mutableSequencePoints().invoke(tempSequence);
        if (rawPoints instanceof Object[] optimizedPoints && optimizedPoints.length > 0) {
            final List<SplicedBezierPoint> splicedPoints = new ArrayList<>(optimizedPoints.length);
            for (final Object point : optimizedPoints) {
                if (point == null) {
                    continue;
                }
                final int frame = core.intValue(curve.bezierPointPos().invoke(point), "optimized keyframe frame");
                if (frame < fromFrame || frame > toFrame) {
                    continue;
                }
                final double value =
                        core.doubleValue(curve.bezierPointValue().invoke(point), "optimized keyframe value");
                curve.mutableSequenceSetDoubleValueAuto().invoke(targetSequence, frame, value);
                if (frame < toFrame) {
                    final Object curveType = curve.mutableSequenceCurveType().invoke(tempSequence, frame);
                    if (curveType != null) {
                        curve.mutableSequenceSetCurveType().invoke(targetSequence, frame, curveType);
                    }
                }
                splicedPoints.add(new SplicedBezierPoint(frame, point));
            }
            for (final SplicedBezierPoint spliced : splicedPoints) {
                final Object targetPoint = curve.mutableSequencePoint().invoke(targetSequence, spliced.frame());
                if (targetPoint == null) {
                    continue;
                }
                final boolean copyPrev = !(spliced.frame() == fromFrame && hasOutOfRangeBefore);
                final boolean copyNext = !(spliced.frame() == toFrame && hasOutOfRangeAfter);
                if (copyPrev) {
                    copyBezierHandleOnEdt(
                            core,
                            curve.bezierPointPrev().invoke(spliced.sourcePoint()),
                            curve.bezierPointPrev().invoke(targetPoint));
                }
                if (copyNext) {
                    copyBezierHandleOnEdt(
                            core,
                            curve.bezierPointNext().invoke(spliced.sourcePoint()),
                            curve.bezierPointNext().invoke(targetPoint));
                }
            }
        } else {
            for (final Map.Entry<Integer, Double> entry : bakedKeyframes.entrySet()) {
                curve.mutableSequenceSetDoubleValueAuto().invoke(targetSequence, entry.getKey(), entry.getValue());
            }
        }
    }

    private static BoundaryHandleSnapshot snapshotBezierHandleOnEdt(
            final EditorTimelineAccessCore core, final Object sequence, final int frame, final boolean prev) {
        final var curve = core.handles().trackCurve();
        final Object point = curve.mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return null;
        }
        final Object ctrlPoint = prev
                ? curve.bezierPointPrev().invoke(point)
                : curve.bezierPointNext().invoke(point);
        if (ctrlPoint == null) {
            return null;
        }
        final float pos = (float) core.doubleValue(curve.bezierCtrlPointPos().invoke(ctrlPoint), "handle pos");
        final double value = core.doubleValue(curve.bezierCtrlPointValue().invoke(ctrlPoint), "handle value");
        final boolean corner = core.flag(curve.bezierCtrlPointCorner().invoke(ctrlPoint), "handle corner");
        return new BoundaryHandleSnapshot(pos, value, corner);
    }

    private static void restoreBezierHandleOnEdt(
            final EditorTimelineAccessCore core,
            final Object sequence,
            final int frame,
            final boolean prev,
            final BoundaryHandleSnapshot snapshot) {
        final var curve = core.handles().trackCurve();
        final Object point = curve.mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return;
        }
        final Object ctrlPoint = prev
                ? curve.bezierPointPrev().invoke(point)
                : curve.bezierPointNext().invoke(point);
        if (ctrlPoint == null) {
            return;
        }
        curve.bezierCtrlPointSetPos().invoke(ctrlPoint, snapshot.pos());
        curve.bezierCtrlPointSetValue().invoke(ctrlPoint, snapshot.value());
        curve.bezierCtrlPointSetCorner().invoke(ctrlPoint, snapshot.corner());
    }

    private static void copyBezierHandleOnEdt(
            final EditorTimelineAccessCore core, final Object sourceCtrlPoint, final Object targetCtrlPoint) {
        if (sourceCtrlPoint == null || targetCtrlPoint == null) {
            return;
        }
        final var curve = core.handles().trackCurve();
        final float pos = (float) core.doubleValue(curve.bezierCtrlPointPos().invoke(sourceCtrlPoint), "handle pos");
        final double value = core.doubleValue(curve.bezierCtrlPointValue().invoke(sourceCtrlPoint), "handle value");
        final boolean corner = core.flag(curve.bezierCtrlPointCorner().invoke(sourceCtrlPoint), "handle corner");
        curve.bezierCtrlPointSetPos().invoke(targetCtrlPoint, pos);
        curve.bezierCtrlPointSetValue().invoke(targetCtrlPoint, value);
        curve.bezierCtrlPointSetCorner().invoke(targetCtrlPoint, corner);
    }

    private record BoundaryHandleSnapshot(float pos, double value, boolean corner) {}

    private record SplicedBezierPoint(int frame, Object sourcePoint) {}
}
