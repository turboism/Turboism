package dev.turboism.adapter.cubism.command.lipsync;

import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * LipSync audio keyframe baking and volume-type helper for animation effect command execution.
 */
public final class VerifiedAnimationLipSyncBakeSupport {

    /** Option-param key storing the LipSync volume type on {@code ATTR_SOUND_LEVEL}. */
    public static final String OPTION_KEY_LIP_SYNC_VOLUME_TYPE = "lipSyncVolumeType";

    private static final double ATTR_VALUE_TOLERANCE = 1e-6;
    private static final double SOUND_MUTE_DB_THRESHOLD = -48.0;

    private final Supplier<BakeCallSites> callSitesSupplier;

    /**
     * Creates a LipSync baking helper backed by verified host call sites.
     *
     * @param callSitesSupplier supplier resolving verified call sites on demand
     */
    public VerifiedAnimationLipSyncBakeSupport(final Supplier<BakeCallSites> callSitesSupplier) {
        this.callSitesSupplier = Objects.requireNonNull(callSitesSupplier, "callSitesSupplier");
    }

    /**
     * Resolves the {@code ATTR_SOUND_LEVEL} attribute object from a native LipSync effect.
     *
     * @param lipSyncEffect native {@code CMvEffect_LipSync} instance
     * @return native {@code CAttr_F} for sound level, or {@code null} if unavailable
     */
    public Object resolveLipSyncSoundLevelAttr(final Object lipSyncEffect) {
        final BakeCallSites sites = callSitesSupplier.get();
        final Object companion = sites.lipsyncCompanionField().readStatic();
        if (companion == null) {
            return null;
        }
        final Object attrId = sites.lipsyncAttrSoundLevel().invoke(companion);
        if (attrId == null) {
            return null;
        }
        return sites.effectGetAttr().invoke(lipSyncEffect, attrId);
    }

    /**
     * Resolves the native integer constant for the requested {@link AnimationLipSyncEffect.VolumeType}.
     *
     * @param volumeType SDK volume type enum
     * @return native volume type constant
     */
    public int resolveNativeVolumeType(final AnimationLipSyncEffect.VolumeType volumeType) {
        final BakeCallSites sites = callSitesSupplier.get();
        final Object raw =
                switch (volumeType) {
                    case TRACK_OUTPUT -> sites.volumeTypeTrackOutput().invokeStatic();
                    case SOUND_SOURCE -> sites.volumeTypeSoundSource().invokeStatic();
                };
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException("Verified LipSync volume type constant is not a Number: " + raw);
        }
        return number.intValue();
    }

    /**
     * Decodes a raw native option-param value into an {@link AnimationLipSyncEffect.VolumeType}.
     *
     * @param rawOption raw value read from {@code ATTR_SOUND_LEVEL}'s option map
     * @return decoded volume type (defaults to {@link AnimationLipSyncEffect.VolumeType#TRACK_OUTPUT})
     */
    public AnimationLipSyncEffect.VolumeType decodeVolumeTypeOption(final Object rawOption) {
        if (rawOption instanceof Number number) {
            final int soundSourceCode = resolveNativeVolumeType(AnimationLipSyncEffect.VolumeType.SOUND_SOURCE);
            if (number.intValue() == soundSourceCode) {
                return AnimationLipSyncEffect.VolumeType.SOUND_SOURCE;
            }
        }
        return AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT;
    }

    /**
     * Finds the unique sound track matching {@code targetGuid}, or {@code null} if missing or ambiguous.
     *
     * @param tracks scene track list
     * @param targetGuid native track GUID object
     * @return matching sound track, or {@code null}
     */
    public Object findUniqueSoundTrackByGuid(final List<?> tracks, final Object targetGuid) {
        if (targetGuid == null) {
            return null;
        }
        final BakeCallSites sites = callSitesSupplier.get();
        Object matched = null;
        for (Object track : tracks) {
            if (track == null || !sites.soundTrackClass().isInstance(track)) {
                continue;
            }
            final Object guid = sites.trackGetGuid().invoke(track);
            if (Objects.equals(targetGuid, guid)) {
                if (matched != null) {
                    return null;
                }
                matched = track;
            }
        }
        return matched;
    }

    /**
     * Pre-samples audio levels and snapshots existing keyframes before opening a native edit transaction.
     *
     * @param movieInfo native {@code MovieInfo}
     * @param soundTrack native sound track ({@code CMvTrack_JavaSoundTrack_Source} or {@code CMvTrack_Scene_Source})
     * @param soundLevelAttr native {@code ATTR_SOUND_LEVEL} attribute
     * @param volumeType effective volume type for baking
     * @param request LipSync command request
     * @return prepared bake plan, or {@code null} if state preconditions fail
     */
    public LipSyncBakePlan prepareLipSyncBakePlan(
            final Object movieInfo,
            final Object soundTrack,
            final Object soundLevelAttr,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final EditorLipSyncRequest request) {
        final BakeCallSites sites = callSitesSupplier.get();
        final Object rawFps = sites.movieInfoGetFps().invoke(movieInfo);
        if (!(rawFps instanceof Number fpsNumber)
                || !Double.isFinite(fpsNumber.doubleValue())
                || fpsNumber.doubleValue() <= 0.0) {
            return null;
        }
        final double fps = fpsNumber.doubleValue();

        final Object progressProxy = sites.progressClass().createNoOpProxy();
        final Object movieSoundLevel;
        if (sites.javaSoundTrackClass().isInstance(soundTrack)) {
            movieSoundLevel = sites.javaSoundTrackGetSoundLevel().invoke(soundTrack, progressProxy);
        } else if (sites.sceneTrackClass().isInstance(soundTrack)) {
            movieSoundLevel = sites.sceneTrackGetSoundLevel().invoke(soundTrack, progressProxy);
        } else {
            return null;
        }
        if (movieSoundLevel == null) {
            return null;
        }

        final Object rawTrackStart = sites.trackGetStart().invoke(soundTrack);
        final Object rawTrackEnd = sites.trackGetEnd().invoke(soundTrack);
        final Object rawSoundStartFrame = sites.soundTrackGetStartFrame().invoke(soundTrack);
        if (!(rawTrackStart instanceof Number trackStartNum)
                || !(rawTrackEnd instanceof Number trackEndNum)
                || !(rawSoundStartFrame instanceof Number soundStartNum)) {
            return null;
        }
        final int bakeStart = request.bakeStartFrame().orElse(trackStartNum.intValue());
        final int bakeEnd = request.bakeEndFrame().orElse(trackEndNum.intValue());
        if (bakeStart > bakeEnd) {
            return null;
        }
        final int soundStartFrame = soundStartNum.intValue();

        final Object valueData = sites.attrFGetValueData().invoke(soundLevelAttr);
        if (valueData == null || !sites.mutableSequenceClass().isInstance(valueData)) {
            return null;
        }

        final Map<Integer, Double> preBakeKeyframes = new LinkedHashMap<>();
        final Object rawExistingFrames = sites.attrFGetKeyFrames().invoke(soundLevelAttr);
        if (rawExistingFrames instanceof int[] existingFrames) {
            for (int frame : existingFrames) {
                if (frame >= bakeStart && frame <= bakeEnd) {
                    final Object val = sites.mutableSequenceGetDoubleValue().invoke(valueData, frame);
                    if (val instanceof Number number && Double.isFinite(number.doubleValue())) {
                        preBakeKeyframes.put(frame, number.doubleValue());
                    }
                }
            }
        }

        final boolean muted = Boolean.TRUE.equals(sites.trackGetMute().invoke(soundTrack));
        final Object soundEffect = sites.trackGetSoundEffect().invoke(soundTrack);
        final Object volumeAttr =
                soundEffect == null ? null : sites.soundEffectAttrVolumeField().read(soundEffect);

        final Map<Integer, Double> bakedKeyframes = new LinkedHashMap<>();
        final int step = request.bakeFrameStep();
        for (int frame = bakeStart; frame <= bakeEnd; frame += step) {
            final double timeSec = (frame - soundStartFrame) / fps;
            final Object rawLevel = sites.movieSoundLevelGetLevel01().invoke(movieSoundLevel, timeSec);
            final double level01 =
                    rawLevel instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0.0;
            final double finalLevel =
                    computeEffectiveLipSyncLevel(sites, level01, volumeType, muted, volumeAttr, frame);
            bakedKeyframes.put(frame, finalLevel);
        }
        return new LipSyncBakePlan(valueData, bakeStart, bakeEnd, preBakeKeyframes, bakedKeyframes);
    }

    private static double computeEffectiveLipSyncLevel(
            final BakeCallSites sites,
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
        final Object rawDb = sites.attrGetValue().invoke(volumeAttr, frame);
        if (!(rawDb instanceof Number dbNum) || !Double.isFinite(dbNum.doubleValue())) {
            return clamp01(rawLevel);
        }
        final double db = dbNum.doubleValue();
        final double gain = db <= SOUND_MUTE_DB_THRESHOLD ? 0.0 : Math.pow(10.0, db / 20.0);
        return clamp01(rawLevel * gain);
    }

    /**
     * Clears keyframes in {@code [startFrame, endFrame]}, writes {@code keyframes}, and calls {@code forceUpdate()}.
     *
     * @param sequence native {@code CMutableSequence}
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param keyframes frame-to-value map to write
     */
    public void applyBakedCurve(
            final Object sequence, final int startFrame, final int endFrame, final Map<Integer, Double> keyframes) {
        final BakeCallSites sites = callSitesSupplier.get();
        for (int frame = startFrame; frame <= endFrame; frame++) {
            sites.mutableSequenceRemoveDoubleValueAuto().invoke(sequence, frame);
        }
        for (Map.Entry<Integer, Double> entry : keyframes.entrySet()) {
            sites.mutableSequenceSetDoubleValueAuto().invoke(sequence, entry.getKey(), entry.getValue());
        }
        sites.mutableSequenceForceUpdate().invoke(sequence);
    }

    /**
     * Verifies via readback that every expected baked keyframe matches within tolerance.
     *
     * @param sequence native {@code CMutableSequence}
     * @param expectedKeyframes expected frame-to-value map
     */
    public void verifyBakedCurve(final Object sequence, final Map<Integer, Double> expectedKeyframes) {
        final BakeCallSites sites = callSitesSupplier.get();
        for (Map.Entry<Integer, Double> entry : expectedKeyframes.entrySet()) {
            final Object actual = sites.mutableSequenceGetDoubleValue().invoke(sequence, entry.getKey());
            if (!(actual instanceof Number number)
                    || Math.abs(number.doubleValue() - entry.getValue()) > ATTR_VALUE_TOLERANCE) {
                throw new IllegalStateException("LipSync baked keyframe readback mismatch at frame " + entry.getKey()
                        + ": expected=" + entry.getValue() + " actual=" + actual);
            }
        }
    }

    private static double clamp01(final double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    /**
     * Verified host call sites required for LipSync audio keyframe baking and volume-type resolution.
     *
     * @param lipsyncCompanionField static companion field on {@code CMvEffect_LipSync}
     * @param lipsyncAttrSoundLevel {@code ATTR_SOUND_LEVEL} getter on companion
     * @param effectGetAttr {@code CMvEffect.getAttr}
     * @param volumeTypeTrackOutput static {@code TRACK_OUTPUT} volume type getter
     * @param volumeTypeSoundSource static {@code SOUND_SOURCE} volume type getter
     * @param soundTrackClass class check for {@code IMvSoundTrack}
     * @param trackGetGuid {@code CMvTrack_Source.getGuid}
     * @param movieInfoGetFps {@code MovieInfo.getFps}
     * @param progressClass class check for {@code Progress} interface
     * @param javaSoundTrackClass class check for {@code CMvTrack_JavaSoundTrack_Source}
     * @param javaSoundTrackGetSoundLevel {@code CMvTrack_JavaSoundTrack_Source.getSoundLevel}
     * @param sceneTrackClass class check for {@code CMvTrack_Scene_Source}
     * @param sceneTrackGetSoundLevel {@code CMvTrack_Scene_Source.getSoundLevel}
     * @param trackGetStart {@code CMvTrack_Source.getStart}
     * @param trackGetEnd {@code CMvTrack_Source.getEnd}
     * @param soundTrackGetStartFrame {@code IMvSoundTrack.getSoundStartFrame}
     * @param attrFGetValueData {@code CAttr_F.getValueData}
     * @param attrFGetKeyFrames {@code CAttr_F.getKeyFrames}
     * @param mutableSequenceClass class check for {@code CMutableSequence}
     * @param mutableSequenceGetDoubleValue {@code CMutableSequence.getDoubleValue}
     * @param mutableSequenceRemoveDoubleValueAuto {@code CMutableSequence.removeDoubleValueAuto}
     * @param mutableSequenceSetDoubleValueAuto {@code CMutableSequence.setDoubleValueAuto}
     * @param mutableSequenceForceUpdate {@code CMutableSequence.forceUpdate}
     * @param trackGetMute {@code CMvTrack_Source.isMuted}
     * @param trackGetSoundEffect {@code CMvTrack_Source.getSoundEffect}
     * @param soundEffectAttrVolumeField {@code CMvEffect_Sound.attrVolume}
     * @param movieSoundLevelGetLevel01 {@code MovieSoundLevel.getLevel01}
     * @param attrGetValue {@code CAttr.getValue}
     */
    public record BakeCallSites(
            VerifiedFieldHandle lipsyncCompanionField,
            VerifiedMethodCallSite lipsyncAttrSoundLevel,
            VerifiedMethodCallSite effectGetAttr,
            VerifiedMethodCallSite volumeTypeTrackOutput,
            VerifiedMethodCallSite volumeTypeSoundSource,
            VerifiedClassCheck soundTrackClass,
            VerifiedMethodCallSite trackGetGuid,
            VerifiedMethodCallSite movieInfoGetFps,
            VerifiedClassCheck progressClass,
            VerifiedClassCheck javaSoundTrackClass,
            VerifiedMethodCallSite javaSoundTrackGetSoundLevel,
            VerifiedClassCheck sceneTrackClass,
            VerifiedMethodCallSite sceneTrackGetSoundLevel,
            VerifiedMethodCallSite trackGetStart,
            VerifiedMethodCallSite trackGetEnd,
            VerifiedMethodCallSite soundTrackGetStartFrame,
            VerifiedMethodCallSite attrFGetValueData,
            VerifiedMethodCallSite attrFGetKeyFrames,
            VerifiedClassCheck mutableSequenceClass,
            VerifiedMethodCallSite mutableSequenceGetDoubleValue,
            VerifiedMethodCallSite mutableSequenceRemoveDoubleValueAuto,
            VerifiedMethodCallSite mutableSequenceSetDoubleValueAuto,
            VerifiedMethodCallSite mutableSequenceForceUpdate,
            VerifiedMethodCallSite trackGetMute,
            VerifiedMethodCallSite trackGetSoundEffect,
            VerifiedFieldHandle soundEffectAttrVolumeField,
            VerifiedMethodCallSite movieSoundLevelGetLevel01,
            VerifiedMethodCallSite attrGetValue) {}

    /**
     * Pre-sampled LipSync audio bake plan and pre-bake snapshot for exact Undo/Redo.
     *
     * @param sequence native {@code CMutableSequence}
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param preBakeKeyframes existing keyframes in {@code [startFrame, endFrame]} before baking
     * @param bakedKeyframes target keyframes to write
     */
    public record LipSyncBakePlan(
            Object sequence,
            int startFrame,
            int endFrame,
            Map<Integer, Double> preBakeKeyframes,
            Map<Integer, Double> bakedKeyframes) {}
}
