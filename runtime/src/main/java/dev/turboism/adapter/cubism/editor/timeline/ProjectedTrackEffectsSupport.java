package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Eye-blink, lip-sync, form-edit, and scene-track effect helpers for {@link ProjectedTrack}. */
final class ProjectedTrackEffectsSupport {

    private static final String OPTION_KEY_LIP_SYNC_VOLUME_TYPE = "lipSyncVolumeType";
    private static final double BAKE_VALUE_TOLERANCE = 1e-6;
    private static final double SOUND_MUTE_DB_THRESHOLD = -48.0;

    private final ProjectedTrack track;
    private final EditorTimelineAccessCore core;
    private final Object trackSource;
    private final Object sceneSource;
    private final Object fileContent;
    private final AnimationTrackKind kind;
    private final String guid;
    private final EditorAnimationTimelineAccess projector;

    private ProjectedTrackEffectsSupport(final ProjectedTrack track) {
        this.track = track;
        this.core = track.core;
        this.trackSource = track.trackSource;
        this.sceneSource = track.sceneSource;
        this.fileContent = track.fileContent;
        this.kind = track.kind;
        this.guid = track.guid;
        this.projector = track.projector;
    }

    static Optional<AnimationEyeBlinkEffect> eyeBlinkEffect(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).eyeBlinkEffect();
    }

    static void setEyeBlinkEffect(final ProjectedTrack track, final AnimationEyeBlinkEffect effect) {
        new ProjectedTrackEffectsSupport(track).setEyeBlinkEffect(effect);
    }

    static Optional<AnimationLipSyncEffect> lipSyncEffect(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).lipSyncEffect();
    }

    static void setLipSyncEffect(final ProjectedTrack track, final AnimationLipSyncEffect effect) {
        new ProjectedTrackEffectsSupport(track).setLipSyncEffect(effect);
    }

    static int bakeLipSyncKeyframes(
            final ProjectedTrack track,
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep,
            final boolean fitCurve) {
        return new ProjectedTrackEffectsSupport(track)
                .bakeLipSyncKeyframes(soundTrackGuid, volumeType, startFrame, endFrame, frameStep, fitCurve);
    }

    static Optional<AnimationFormEditEffect> formEditEffect(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).formEditEffect();
    }

    static void setFormEditEffect(final ProjectedTrack track, final AnimationFormEditEffect effect) {
        new ProjectedTrackEffectsSupport(track).setFormEditEffect(effect);
    }

    static Optional<AnimationSceneTrackSettings> sceneTrackSettings(final ProjectedTrack track) {
        return new ProjectedTrackEffectsSupport(track).sceneTrackSettings();
    }

    static void setWorkAreaReferenced(final ProjectedTrack track, final boolean referenced) {
        new ProjectedTrackEffectsSupport(track).setWorkAreaReferenced(referenced);
    }

    static void setTimeRemapped(final ProjectedTrack track, final boolean enabled) {
        new ProjectedTrackEffectsSupport(track).setTimeRemapped(enabled);
    }

    static void requireTextTrack(final ProjectedTrack track) {
        new ProjectedTrackEffectsSupport(track).requireTextTrack();
    }

    private void editTrack(final String label, final Runnable mutation, final BooleanSupplier verifyApplied) {
        track.editTrack(label, mutation, verifyApplied);
    }

    public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
        return EditorHostThread.dispatch("Cubism animation EyeBlink effect read", () -> {
            core.requireCurrent();
            if (!isMotionExportableTrack()) {
                return Optional.empty();
            }
            final Object effect =
                    core.handles().trackCurve().trackModelEyeBlink().invoke(trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.effect-eye-blink.class",
                    effect,
                    "Editor animation EyeBlink effect is invalid.");
            return Optional.of(readEyeBlinkEffectOnEdt(effect));
        });
    }

    private AnimationEyeBlinkEffect readEyeBlinkEffectOnEdt(final Object effect) {
        final boolean active = core.flag(
                core.handles().trackCurve().effectActive().invoke(effect), "Editor animation EyeBlink active flag");
        final Object rawName = core.handles().trackCurve().effectEyeBlinkName().invoke(effect);
        final String effectName = rawName instanceof String s ? s : "";
        final List<ParameterId> paramIds = decodeEffectParameterIds(
                core.handles().trackCurve().effectEyeBlinkParamAttrIds().invoke(effect));
        final boolean invert = core.flag(
                core.handles().trackCurve().effectEyeBlinkInvert().read(effect),
                "Editor animation EyeBlink invert flag");
        final boolean relative = core.flag(
                core.handles().trackCurve().effectEyeBlinkRelative().read(effect),
                "Editor animation EyeBlink relative flag");
        return new AnimationEyeBlinkEffect(active, effectName, paramIds, invert, relative);
    }

    void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EditorHostThread.dispatch("Cubism animation EyeBlink effect write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireMotionExportableTrack();
            final Object nativeEffect =
                    core.handles().trackCurve().trackModelEyeBlink().invoke(trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Motion-exportable track has no EyeBlink effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-eye-blink.class",
                    nativeEffect,
                    "Editor animation EyeBlink effect is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object attrIdList = encodeEffectParameterIds(effect.targetParameterIds());
            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Set EyeBlink Effect",
                    () -> {
                        core.handles().trackCurve().effectSetActive().invoke(nativeEffect, effect.active());
                        core.handles().trackCurve().effectEyeBlinkSetName().invoke(nativeEffect, effect.name());
                        core.handles()
                                .trackCurve()
                                .effectEyeBlinkSetParamAttrIds()
                                .invoke(nativeEffect, attrIdList);
                        core.handles().trackCurve().effectEyeBlinkInvert().write(nativeEffect, effect.invert());
                        core.handles().trackCurve().effectEyeBlinkRelative().write(nativeEffect, effect.relative());
                    },
                    () -> effect.equals(readEyeBlinkEffectOnEdt(nativeEffect)));
            return null;
        });
    }

    Optional<AnimationLipSyncEffect> lipSyncEffect() {
        return EditorHostThread.dispatch("Cubism animation LipSync effect read", () -> {
            core.requireCurrent();
            if (!isMotionExportableTrack()) {
                return Optional.empty();
            }
            final Object effect =
                    core.handles().trackCurve().trackModelLipSync().invoke(trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.effect-lip-sync.class", effect, "Editor animation LipSync effect is invalid.");
            return Optional.of(readLipSyncEffectOnEdt(effect));
        });
    }

    private AnimationLipSyncEffect readLipSyncEffectOnEdt(final Object effect) {
        final boolean active = core.flag(
                core.handles().trackCurve().effectActive().invoke(effect), "Editor animation LipSync active flag");
        final Object rawName = core.handles().trackCurve().effectLipSyncName().invoke(effect);
        final String effectName = rawName instanceof String s ? s : "";
        final List<ParameterId> paramIds = decodeEffectParameterIds(
                core.handles().trackCurve().effectLipSyncParamAttrIds().invoke(effect));
        final boolean invert = core.flag(
                core.handles().trackCurve().effectLipSyncInvert().invoke(effect),
                "Editor animation LipSync invert flag");
        final boolean relative = core.flag(
                core.handles().trackCurve().effectLipSyncRelative().invoke(effect),
                "Editor animation LipSync relative flag");
        final Object rawSyncGuid =
                core.handles().trackCurve().effectLipSyncSyncTrackGuid().read(effect);
        final Optional<String> syncGuid = rawSyncGuid == null
                ? Optional.empty()
                : Optional.of(core.guidValue(rawSyncGuid, "Editor animation LipSync sync track guid"));
        final AnimationLipSyncEffect.VolumeType volumeType = readLipSyncVolumeTypeOnEdt(effect);
        return new AnimationLipSyncEffect(active, effectName, paramIds, syncGuid, invert, relative, volumeType);
    }

    void setLipSyncEffect(final AnimationLipSyncEffect effect) {
        Objects.requireNonNull(effect, "effect");
        final UUID syncUuid;
        if (effect.syncTrackGuid().isPresent()) {
            try {
                syncUuid = UUID.fromString(effect.syncTrackGuid().get());
            } catch (final IllegalArgumentException ex) {
                throw new IllegalArgumentException(
                        "LipSync syncTrackGuid must be a valid UUID: "
                                + effect.syncTrackGuid().get(),
                        ex);
            }
        } else {
            syncUuid = null;
        }
        EditorHostThread.dispatch("Cubism animation LipSync effect write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireMotionExportableTrack();
            final Object nativeEffect =
                    core.handles().trackCurve().trackModelLipSync().invoke(trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Motion-exportable track has no LipSync effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-lip-sync.class",
                    nativeEffect,
                    "Editor animation LipSync effect is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object attrIdList = encodeEffectParameterIds(effect.targetParameterIds());
            final Object nativeSyncGuid = syncUuid == null
                    ? null
                    : core.handles().animation().newTrackGuidFromUuid().construct(syncUuid);
            final boolean writeVolumeType = hasVolumeTypeWriteSupport();
            if (!writeVolumeType && effect.volumeType() != AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT) {
                throw new UnsupportedOperationException(
                        "LipSync volumeType writes are unavailable without exact verified host evidence.");
            }
            final Object soundLevelAttr = writeVolumeType ? resolveLipSyncSoundLevelAttrOnEdt(nativeEffect) : null;
            final Integer nativeVolumeType = writeVolumeType && soundLevelAttr != null
                    ? resolveNativeVolumeTypeOnEdt(effect.volumeType())
                    : null;
            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Set LipSync Effect",
                    () -> {
                        core.handles().trackCurve().effectSetActive().invoke(nativeEffect, effect.active());
                        core.handles().trackCurve().effectLipSyncSetName().invoke(nativeEffect, effect.name());
                        core.handles()
                                .trackCurve()
                                .effectLipSyncSetParamAttrIds()
                                .invoke(nativeEffect, attrIdList);
                        core.handles().trackCurve().effectLipSyncSetInvert().invoke(nativeEffect, effect.invert());
                        core.handles().trackCurve().effectLipSyncSetRelative().invoke(nativeEffect, effect.relative());
                        core.handles().trackCurve().effectLipSyncSyncTrackGuid().write(nativeEffect, nativeSyncGuid);
                        if (soundLevelAttr != null && nativeVolumeType != null) {
                            core.handles()
                                    .trackCurve()
                                    .attrSetOptionParam()
                                    .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE, nativeVolumeType);
                        }
                    },
                    () -> effect.equals(readLipSyncEffectOnEdt(nativeEffect)));
            return null;
        });
    }

    int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep,
            final boolean fitCurve) {
        if (soundTrackGuid == null || soundTrackGuid.isBlank()) {
            throw new IllegalArgumentException("soundTrackGuid must be non-blank");
        }
        Objects.requireNonNull(volumeType, "volumeType");
        Objects.requireNonNull(startFrame, "startFrame");
        Objects.requireNonNull(endFrame, "endFrame");
        if (frameStep < 1) {
            throw new IllegalArgumentException("frameStep must be >= 1");
        }
        if (startFrame.isPresent() && endFrame.isPresent() && startFrame.getAsInt() > endFrame.getAsInt()) {
            throw new IllegalArgumentException("startFrame must be <= endFrame");
        }
        final UUID syncUuid;
        try {
            syncUuid = UUID.fromString(soundTrackGuid);
        } catch (final IllegalArgumentException ex) {
            throw new IllegalArgumentException("LipSync soundTrackGuid must be a valid UUID: " + soundTrackGuid, ex);
        }
        return EditorHostThread.dispatch("Cubism animation LipSync audio keyframe bake", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireMotionExportableTrack();
            final Object nativeEffect =
                    core.handles().trackCurve().trackModelLipSync().invoke(trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Motion-exportable track has no LipSync effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-lip-sync.class",
                    nativeEffect,
                    "Editor animation LipSync effect is invalid.");
            final Object soundTrack = findSoundTrackByGuidOnEdt(soundTrackGuid);
            if (soundTrack == null) {
                throw new IllegalStateException("Sound track not found in scene: " + soundTrackGuid);
            }
            final Object soundLevelAttr = resolveLipSyncSoundLevelAttrOnEdt(nativeEffect);
            if (soundLevelAttr == null) {
                throw new IllegalStateException("LipSync effect has no ATTR_SOUND_LEVEL attribute: " + guid);
            }
            final Object valueData =
                    core.handles().trackCurve().attrFValueData().invoke(soundLevelAttr);
            if (valueData == null
                    || !core.handles().trackCurve().mutableSequenceClass().isInstance(valueData)) {
                throw new IllegalStateException("LipSync ATTR_SOUND_LEVEL does not expose a CMutableSequence: " + guid);
            }

            final Object movieInfo =
                    core.handles().sceneMovie().sceneSourceMovieInfo().invoke(sceneSource);
            final Object rawFps = movieInfo == null
                    ? null
                    : core.handles().sceneMovie().movieInfoFps().invoke(movieInfo);
            if (!(rawFps instanceof Number fpsNum)
                    || !Double.isFinite(fpsNum.doubleValue())
                    || fpsNum.doubleValue() <= 0.0) {
                throw new IllegalStateException("Animation scene has invalid FPS: " + rawFps);
            }
            final double fps = fpsNum.doubleValue();

            final Object progressProxy =
                    core.handles().trackCurve().progressClass().createNoOpProxy();
            final Object movieSoundLevel;
            if (core.handles().trackCurve().trackSoundClass().isInstance(soundTrack)) {
                movieSoundLevel =
                        core.handles().trackCurve().trackSoundGetSoundLevel().invoke(soundTrack, progressProxy);
            } else if (core.handles().trackCurve().trackSceneClass().isInstance(soundTrack)) {
                movieSoundLevel =
                        core.handles().trackCurve().trackSceneGetSoundLevel().invoke(soundTrack, progressProxy);
            } else {
                throw new IllegalStateException(
                        "Sound track type is unsupported for LipSync baking: " + soundTrackGuid);
            }
            if (movieSoundLevel == null) {
                throw new IllegalStateException("Sound track did not provide MovieSoundLevel: " + soundTrackGuid);
            }

            final int trackStart = core.intValue(
                    core.handles().trackCurve().trackSourceStart().invoke(soundTrack),
                    "Editor animation sound track start frame");
            final int trackEnd = core.intValue(
                    core.handles().trackCurve().trackSourceEnd().invoke(soundTrack),
                    "Editor animation sound track end frame");
            final int soundStartFrame = core.intValue(
                    core.handles().trackCurve().soundTrackGetStartFrame().invoke(soundTrack),
                    "Editor animation sound track audio start frame");
            final int bakeStart = startFrame.orElse(trackStart);
            final int bakeEnd = endFrame.orElse(trackEnd);
            if (bakeStart > bakeEnd) {
                throw new IllegalStateException(
                        "Resolved LipSync bake range is empty: [" + bakeStart + ", " + bakeEnd + "]");
            }

            boolean hasOutOfRangeBefore = false;
            boolean hasOutOfRangeAfter = false;
            final Set<Integer> preservedOutOfRangeFrames = new LinkedHashSet<>();
            final Object rawExistingFrames =
                    core.handles().trackCurve().attrKeyFrames().invoke(soundLevelAttr);
            if (rawExistingFrames instanceof int[] existingFrames) {
                for (final int frame : existingFrames) {
                    if (frame < bakeStart) {
                        hasOutOfRangeBefore = true;
                        preservedOutOfRangeFrames.add(frame);
                    } else if (frame > bakeEnd) {
                        hasOutOfRangeAfter = true;
                        preservedOutOfRangeFrames.add(frame);
                    }
                }
            }
            final boolean outOfRangeBefore = hasOutOfRangeBefore;
            final boolean outOfRangeAfter = hasOutOfRangeAfter;
            final Set<Integer> preservedFrames = Set.copyOf(preservedOutOfRangeFrames);

            final Object seqCompanion;
            if (fitCurve) {
                requireCurveFitHandlesOnEdt(outOfRangeBefore || outOfRangeAfter);
                seqCompanion =
                        core.handles().trackCurve().mutableSequenceCompanion().readStatic();
                if (seqCompanion == null) {
                    throw new IllegalStateException(
                            "CMutableSequence.Companion is unavailable for LipSync curve fitting.");
                }
            } else {
                seqCompanion = null;
            }

            final boolean muted = core.flag(
                    core.handles().trackCurve().trackSourceMute().invoke(soundTrack),
                    "Editor animation sound track mute flag");
            final Object soundEffect =
                    core.handles().trackCurve().trackSourceSoundEffect().invoke(soundTrack);
            final Object volumeAttr = soundEffect == null
                    ? null
                    : core.handles().trackCurve().effectSoundDefaultAttrVolume().read(soundEffect);

            final Map<Integer, Double> bakedKeyframes = new LinkedHashMap<>();
            for (int frame = bakeStart; frame <= bakeEnd; frame += frameStep) {
                final double timeSec = (frame - soundStartFrame) / fps;
                final Object rawLevel =
                        core.handles().trackCurve().movieSoundLevelGetLevel01().invoke(movieSoundLevel, timeSec);
                final double level01 =
                        rawLevel instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0.0;
                final double finalLevel =
                        computeEffectiveLipSyncLevelOnEdt(level01, volumeType, muted, volumeAttr, frame);
                bakedKeyframes.put(frame, finalLevel);
            }

            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object nativeSyncGuid =
                    core.handles().animation().newTrackGuidFromUuid().construct(syncUuid);
            final int nativeVolumeType = resolveNativeVolumeTypeOnEdt(volumeType);
            final int[] persistedCount = new int[1];

            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Bake LipSync Audio Keyframes",
                    () -> {
                        core.handles().trackCurve().effectLipSyncSyncTrackGuid().write(nativeEffect, nativeSyncGuid);
                        core.handles()
                                .trackCurve()
                                .attrSetOptionParam()
                                .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE, nativeVolumeType);
                        applyBakedLipSyncCurveOnEdt(
                                soundLevelAttr,
                                valueData,
                                bakeStart,
                                bakeEnd,
                                bakedKeyframes,
                                fitCurve,
                                seqCompanion,
                                outOfRangeBefore,
                                outOfRangeAfter);
                    },
                    () -> {
                        final int verifiedCount = verifyBakedLipSyncOnEdt(
                                nativeEffect,
                                soundTrackGuid,
                                volumeType,
                                soundLevelAttr,
                                valueData,
                                bakeStart,
                                bakeEnd,
                                bakedKeyframes,
                                fitCurve,
                                preservedFrames);
                        if (verifiedCount <= 0) {
                            return false;
                        }
                        persistedCount[0] = verifiedCount;
                        return true;
                    });
            return persistedCount[0];
        });
    }

    private void requireCurveFitHandlesOnEdt(final boolean partialRange) {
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

    private void applyBakedLipSyncCurveOnEdt(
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
                    hasOutOfRangeBefore ? snapshotBezierHandleOnEdt(valueData, bakeStart, true) : null;
            final BoundaryHandleSnapshot endNextSnapshot =
                    hasOutOfRangeAfter ? snapshotBezierHandleOnEdt(valueData, bakeEnd, false) : null;
            final Object endOutgoingCurveType =
                    hasOutOfRangeAfter ? curve.mutableSequenceCurveType().invoke(valueData, bakeEnd) : null;
            for (int frame = bakeStart; frame <= bakeEnd; frame++) {
                curve.mutableSequenceRemoveDoubleValueAuto().invoke(valueData, frame);
            }
            optimizeAndSplicePartialRangeOnEdt(
                    soundLevelAttr,
                    valueData,
                    bakeStart,
                    bakeEnd,
                    bakedKeyframes,
                    seqCompanion,
                    hasOutOfRangeBefore,
                    hasOutOfRangeAfter);
            if (startPrevSnapshot != null) {
                restoreBezierHandleOnEdt(valueData, bakeStart, true, startPrevSnapshot);
            }
            if (endNextSnapshot != null) {
                restoreBezierHandleOnEdt(valueData, bakeEnd, false, endNextSnapshot);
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

    private void optimizeAndSplicePartialRangeOnEdt(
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
                            curve.bezierPointPrev().invoke(spliced.sourcePoint()),
                            curve.bezierPointPrev().invoke(targetPoint));
                }
                if (copyNext) {
                    copyBezierHandleOnEdt(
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

    private BoundaryHandleSnapshot snapshotBezierHandleOnEdt(
            final Object sequence, final int frame, final boolean prev) {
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

    private void restoreBezierHandleOnEdt(
            final Object sequence, final int frame, final boolean prev, final BoundaryHandleSnapshot snapshot) {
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

    private record BoundaryHandleSnapshot(float pos, double value, boolean corner) {}

    private void copyBezierHandleOnEdt(final Object sourceCtrlPoint, final Object targetCtrlPoint) {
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

    private record SplicedBezierPoint(int frame, Object sourcePoint) {}

    private boolean hasVolumeTypeReadSupport() {
        return core.resolver.hasAlias("cubism.editor-model.effect-lip-sync.attr-sound-level")
                && core.resolver.hasAlias("cubism.editor-model.effect.get-attr")
                && core.resolver.hasAlias("cubism.editor-model.attr.get-option-param")
                && core.resolver.hasAlias("cubism.editor-model.effect-lip-sync.volume-type-track-output")
                && core.resolver.hasAlias("cubism.editor-model.effect-lip-sync.volume-type-sound-source");
    }

    private boolean hasVolumeTypeWriteSupport() {
        return hasVolumeTypeReadSupport() && core.resolver.hasAlias("cubism.editor-model.attr.set-option-param");
    }

    private Object resolveLipSyncSoundLevelAttrOnEdt(final Object nativeEffect) {
        final Object attrId =
                core.handles().trackCurve().effectLipSyncAttrSoundLevel().invokeStatic();
        if (attrId == null) {
            return null;
        }
        return core.handles().trackCurve().effectGetAttr().invoke(nativeEffect, attrId);
    }

    private int resolveNativeVolumeTypeOnEdt(final AnimationLipSyncEffect.VolumeType volumeType) {
        final Object raw =
                switch (volumeType) {
                    case TRACK_OUTPUT ->
                        core.handles()
                                .trackCurve()
                                .effectLipSyncVolumeTypeTrackOutput()
                                .invokeStatic();
                    case SOUND_SOURCE ->
                        core.handles()
                                .trackCurve()
                                .effectLipSyncVolumeTypeSoundSource()
                                .invokeStatic();
                };
        return core.intValue(raw, "Editor animation LipSync volume type constant");
    }

    private AnimationLipSyncEffect.VolumeType readLipSyncVolumeTypeOnEdt(final Object nativeEffect) {
        if (!hasVolumeTypeReadSupport()) {
            return AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT;
        }
        final Object soundLevelAttr = resolveLipSyncSoundLevelAttrOnEdt(nativeEffect);
        if (soundLevelAttr == null) {
            return AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT;
        }
        final Object rawOption = core.handles()
                .trackCurve()
                .attrGetOptionParam()
                .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE);
        if (rawOption instanceof Number number) {
            final int soundSourceCode = resolveNativeVolumeTypeOnEdt(AnimationLipSyncEffect.VolumeType.SOUND_SOURCE);
            if (number.intValue() == soundSourceCode) {
                return AnimationLipSyncEffect.VolumeType.SOUND_SOURCE;
            }
        }
        return AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT;
    }

    private Object findSoundTrackByGuidOnEdt(final String targetGuid) {
        final Object rootTrack =
                core.handles().sceneMovie().sceneSourceRootTrack().invoke(sceneSource);
        if (rootTrack == null) {
            return null;
        }
        return findSoundTrackRecursiveOnEdt(rootTrack, targetGuid);
    }

    private Object findSoundTrackRecursiveOnEdt(final Object candidate, final String targetGuid) {
        if (candidate == null) {
            return null;
        }
        if (core.handles().trackCurve().soundTrackClass().isInstance(candidate)) {
            final Object rawGuid = core.handles().trackCurve().trackSourceGuid().invoke(candidate);
            if (rawGuid != null && targetGuid.equals(core.guidValue(rawGuid, "Editor animation sound track guid"))) {
                return candidate;
            }
        }
        if (core.handles().trackCurve().trackGroupClass().isInstance(candidate)) {
            final Object rawChildren =
                    core.handles().trackCurve().trackGroupChildren().invoke(candidate);
            if (rawChildren != null) {
                for (final Object child : core.list(rawChildren, "Editor animation group children")) {
                    final Object found = findSoundTrackRecursiveOnEdt(child, targetGuid);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    private double computeEffectiveLipSyncLevelOnEdt(
            final double rawLevel,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final boolean muted,
            final Object volumeAttr,
            final int frame) {
        if (volumeType == AnimationLipSyncEffect.VolumeType.SOUND_SOURCE) {
            return clamp01(rawLevel);
        }
        if (muted) {
            return 0.0;
        }
        if (volumeAttr == null) {
            return clamp01(rawLevel);
        }
        final Object rawDb = core.handles().trackCurve().attrValue().invoke(volumeAttr, frame);
        if (!(rawDb instanceof Number dbNum) || !Double.isFinite(dbNum.doubleValue())) {
            return clamp01(rawLevel);
        }
        final double db = dbNum.doubleValue();
        final double gain = db <= SOUND_MUTE_DB_THRESHOLD ? 0.0 : Math.pow(10.0, db / 20.0);
        return clamp01(rawLevel * gain);
    }

    private int verifyBakedLipSyncOnEdt(
            final Object nativeEffect,
            final String expectedSoundTrackGuid,
            final AnimationLipSyncEffect.VolumeType expectedVolumeType,
            final Object soundLevelAttr,
            final Object valueData,
            final int bakeStart,
            final int bakeEnd,
            final Map<Integer, Double> expectedKeyframes,
            final boolean fitCurve,
            final Set<Integer> preservedOutOfRangeFrames) {
        final Object rawGuid =
                core.handles().trackCurve().effectLipSyncSyncTrackGuid().read(nativeEffect);
        if (rawGuid == null
                || !expectedSoundTrackGuid.equals(
                        core.guidValue(rawGuid, "Editor animation LipSync sync track guid"))) {
            return 0;
        }
        if (readLipSyncVolumeTypeOnEdt(nativeEffect) != expectedVolumeType) {
            return 0;
        }
        final Set<Integer> persistedFrames = readPersistedFramesOnEdt(soundLevelAttr);
        for (final int preservedFrame : preservedOutOfRangeFrames) {
            if (!persistedFrames.contains(preservedFrame)) {
                return 0;
            }
        }
        if (!fitCurve) {
            for (final Map.Entry<Integer, Double> entry : expectedKeyframes.entrySet()) {
                final Object actual =
                        core.handles().trackCurve().mutableSequenceDoubleValue().invoke(valueData, entry.getKey());
                if (!(actual instanceof Number number)
                        || !Double.isFinite(number.doubleValue())
                        || Math.abs(number.doubleValue() - entry.getValue()) > BAKE_VALUE_TOLERANCE) {
                    return 0;
                }
            }
            return expectedKeyframes.size();
        }
        final Object rawPoints =
                core.handles().trackCurve().mutableSequencePoints().invoke(valueData);
        if (!(rawPoints instanceof Object[] points) || points.length == 0) {
            return 0;
        }
        int inRangePointCount = 0;
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            final int frame =
                    core.intValue(core.handles().trackCurve().bezierPointPos().invoke(point), "baked keyframe frame");
            final double value = core.doubleValue(
                    core.handles().trackCurve().bezierPointValue().invoke(point), "baked keyframe value");
            if (!Double.isFinite(value)) {
                return 0;
            }
            if (frame >= bakeStart && frame <= bakeEnd && persistedFrames.contains(frame)) {
                inRangePointCount++;
            }
        }
        return inRangePointCount;
    }

    private Set<Integer> readPersistedFramesOnEdt(final Object soundLevelAttr) {
        final Object rawFrames = core.handles().trackCurve().attrKeyFrames().invoke(soundLevelAttr);
        if (!(rawFrames instanceof int[] frames) || frames.length == 0) {
            return Set.of();
        }
        final Set<Integer> result = new LinkedHashSet<>(frames.length);
        for (final int frame : frames) {
            result.add(frame);
        }
        return result;
    }

    private static double clamp01(final double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    Optional<AnimationFormEditEffect> formEditEffect() {
        return EditorHostThread.dispatch("Cubism animation FormEdit effect read", () -> {
            core.requireCurrent();
            if (!isLive2dModelTrack()) {
                return Optional.empty();
            }
            final Object effect =
                    core.handles().trackCurve().trackModelFormEdit().invoke(trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.effect-form-edit.class",
                    effect,
                    "Editor animation FormEdit effect is invalid.");
            return Optional.of(readFormEditEffectOnEdt(effect));
        });
    }

    private AnimationFormEditEffect readFormEditEffectOnEdt(final Object effect) {
        final boolean applyEditResult = core.flag(
                core.handles().trackCurve().effectFormEditApplyEditResult().invoke(effect),
                "Editor animation FormEdit applyEditResult flag");
        final boolean localFormAnimation = core.flag(
                core.handles().trackCurve().effectFormEditLocalFormAnimation().invoke(effect),
                "Editor animation FormEdit localFormAnimation flag");
        final boolean flattenView = core.flag(
                core.handles().trackCurve().effectFormEditFlattenView().invoke(effect),
                "Editor animation FormEdit flattenView flag");
        return new AnimationFormEditEffect(applyEditResult, localFormAnimation, flattenView);
    }

    void setFormEditEffect(final AnimationFormEditEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EditorHostThread.dispatch("Cubism animation FormEdit effect write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireLive2dModelTrack();
            final Object nativeEffect =
                    core.handles().trackCurve().trackModelFormEdit().invoke(trackSource);
            if (nativeEffect == null) {
                throw new IllegalStateException("Live2D model track has no FormEdit effect: " + guid);
            }
            core.requireInstance(
                    "cubism.editor-model.effect-form-edit.class",
                    nativeEffect,
                    "Editor animation FormEdit effect is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    nativeEffect,
                    "Turboism: Set FormEdit Effect",
                    () -> {
                        core.handles()
                                .trackCurve()
                                .effectFormEditSetApplyEditResult()
                                .invoke(nativeEffect, effect.applyEditResult());
                        core.handles()
                                .trackCurve()
                                .effectFormEditSetLocalFormAnimation()
                                .invoke(nativeEffect, effect.localFormAnimation());
                        core.handles()
                                .trackCurve()
                                .effectFormEditSetFlattenView()
                                .invoke(nativeEffect, effect.flattenView());
                        AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                    },
                    () -> effect.equals(readFormEditEffectOnEdt(nativeEffect)));
            return null;
        });
    }

    private boolean isLive2dModelTrack() {
        return kind == AnimationTrackKind.LIVE2D_MODEL
                && core.handles().trackCurve().trackModelClass().isInstance(trackSource);
    }

    private boolean isMotionExportableTrack() {
        return (kind == AnimationTrackKind.LIVE2D_MODEL || kind == AnimationTrackKind.MOC3)
                && core.handles().trackCurve().trackMotionExportableClass().isInstance(trackSource);
    }

    Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
        if (kind != AnimationTrackKind.SCENE) {
            return Optional.empty();
        }
        return EditorHostThread.dispatch("Cubism animation scene track settings read", () -> {
            core.requireCurrent();
            return projector.sceneTrackSettings(trackSource);
        });
    }

    void setWorkAreaReferenced(final boolean referenced) {
        EditorHostThread.dispatch("Cubism animation scene track work-area write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireSceneTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Set Scene Track Work Area Reference",
                    () -> core.handles()
                            .trackCurve()
                            .trackSceneSetWorkAreaReferenced()
                            .invoke(trackSource, referenced),
                    () -> core.flag(
                                    core.handles()
                                            .trackCurve()
                                            .trackSceneWorkAreaReferenced()
                                            .invoke(trackSource),
                                    "Editor animation scene track work-area reference flag")
                            == referenced);
            return null;
        });
    }

    void setTimeRemapped(final boolean enabled) {
        EditorHostThread.dispatch("Cubism animation scene track time remapping write", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireSceneTrack();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    trackSource,
                    "Turboism: Set Scene Track Time Remapping",
                    () -> {
                        if (enabled) {
                            core.handles()
                                    .trackCurve()
                                    .trackSceneAddTimeRemapEffect()
                                    .invoke(trackSource, Boolean.FALSE);
                        } else {
                            core.handles()
                                    .trackCurve()
                                    .trackSceneRemoveTimeRemapEffect()
                                    .invoke(trackSource);
                        }
                    },
                    () -> core.flag(
                                    core.handles()
                                            .trackCurve()
                                            .trackSceneTimeRemapped()
                                            .invoke(trackSource),
                                    "Editor animation scene track time remapping flag")
                            == enabled);
            return null;
        });
    }

    void requireTextTrack() {
        if (kind != AnimationTrackKind.TEXT
                || !core.handles().trackCurve().trackTextClass().isInstance(trackSource)) {
            throw new IllegalStateException("Track is not a text track: " + guid);
        }
    }

    private void requireSceneTrack() {
        if (kind != AnimationTrackKind.SCENE
                || !core.handles().trackCurve().trackSceneClass().isInstance(trackSource)) {
            throw new IllegalStateException("Track is not a nested scene track: " + guid);
        }
    }

    private void requireLive2dModelTrack() {
        if (!isLive2dModelTrack()) {
            throw new IllegalStateException("Track is not a Live2D model track: " + guid);
        }
    }

    private void requireMotionExportableTrack() {
        if (!isMotionExportableTrack()) {
            throw new IllegalStateException("Track is not a motion-exportable model track: " + guid);
        }
    }

    private List<ParameterId> decodeEffectParameterIds(final Object rawList) {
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
            final String paramId = raw.startsWith("live2dParam_") ? raw.substring("live2dParam_".length()) : raw;
            if (!paramId.isBlank()) {
                result.add(new ParameterId(paramId));
            }
        }
        return List.copyOf(result);
    }

    private Object encodeEffectParameterIds(final List<ParameterId> parameterIds) {
        final List<Object> list = newNativeList(core, "Editor animation effect parameter attribute ids");
        for (final ParameterId parameterId : parameterIds) {
            final Object attrId =
                    core.handles().animation().newAttrIdCreate().construct("live2dParam_" + parameterId.value());
            list.add(attrId);
        }
        return list;
    }
}
