package dev.turboism.adapter.cubism.command.lipsync;

import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * LipSync audio keyframe baking and volume-type helper for animation effect command execution.
 */
public final class VerifiedAnimationLipSyncBakeSupport {

    /** Option-param key storing the LipSync volume type on {@code ATTR_SOUND_LEVEL}. */
    public static final String OPTION_KEY_LIP_SYNC_VOLUME_TYPE = "lipSyncVolumeType";

    private static final double ATTR_VALUE_TOLERANCE = 1e-6;
    private static final double SOUND_MUTE_DB_THRESHOLD = -48.0;
    private static final int MAX_VERIFY_SAMPLE_COUNT = 8;

    private final Supplier<GeneratedLipSyncCommandCallSites> callSitesSupplier;

    /**
     * Creates a LipSync baking helper backed by verified host call sites.
     *
     * @param callSitesSupplier supplier resolving verified call sites on demand
     */
    public VerifiedAnimationLipSyncBakeSupport(final Supplier<GeneratedLipSyncCommandCallSites> callSitesSupplier) {
        this.callSitesSupplier = Objects.requireNonNull(callSitesSupplier, "callSitesSupplier");
    }

    /**
     * Resolves the {@code ATTR_SOUND_LEVEL} attribute object from a native LipSync effect.
     *
     * @param lipSyncEffect native {@code CMvEffect_LipSync} instance
     * @return native {@code CAttr_F} for sound level, or {@code null} if unavailable
     */
    public Object resolveLipSyncSoundLevelAttr(final Object lipSyncEffect) {
        final GeneratedLipSyncCommandCallSites sites = callSitesSupplier.get();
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
        final GeneratedLipSyncCommandCallSites sites = callSitesSupplier.get();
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
        final GeneratedLipSyncCommandCallSites sites = callSitesSupplier.get();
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
        final GeneratedLipSyncCommandCallSites sites = callSitesSupplier.get();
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

        boolean hasOutOfRangeBefore = false;
        boolean hasOutOfRangeAfter = false;
        final Set<Integer> preservedOutOfRangeFrames = new LinkedHashSet<>();
        final Object rawExistingFrames = sites.attrFGetKeyFrames().invoke(soundLevelAttr);
        if (rawExistingFrames instanceof int[] existingFrames) {
            for (int frame : existingFrames) {
                if (frame < bakeStart) {
                    hasOutOfRangeBefore = true;
                    preservedOutOfRangeFrames.add(frame);
                } else if (frame > bakeEnd) {
                    hasOutOfRangeAfter = true;
                    preservedOutOfRangeFrames.add(frame);
                }
            }
        }

        final boolean muted = Boolean.TRUE.equals(sites.trackGetMute().invoke(soundTrack));
        final Object soundEffect = sites.trackGetSoundEffect().invoke(soundTrack);
        final Object volumeAttr =
                soundEffect == null ? null : sites.soundEffectAttrVolumeField().read(soundEffect);
        final Double constantTrackGain = resolveConstantTrackGain(sites, volumeType, muted, volumeAttr, bakeStart);

        final Map<Integer, Double> bakedKeyframes = new LinkedHashMap<>();
        final int step = request.bakeFrameStep();
        for (int frame = bakeStart; frame <= bakeEnd; frame += step) {
            final double timeSec = (frame - soundStartFrame) / fps;
            final Object rawLevel = sites.movieSoundLevelGetLevel01().invoke(movieSoundLevel, timeSec);
            final double level01 =
                    rawLevel instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0.0;
            final double gain = constantTrackGain != null
                    ? constantTrackGain
                    : computeVolumeGain(sites.attrGetValue().invoke(volumeAttr, frame));
            bakedKeyframes.put(frame, clamp01(level01 * gain));
        }
        return new LipSyncBakePlan(
                soundLevelAttr,
                valueData,
                bakeStart,
                bakeEnd,
                bakedKeyframes,
                request.fitCurve(),
                hasOutOfRangeBefore,
                hasOutOfRangeAfter,
                Set.copyOf(preservedOutOfRangeFrames));
    }

    private static Double resolveConstantTrackGain(
            final GeneratedLipSyncCommandCallSites sites,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final boolean muted,
            final Object volumeAttr,
            final int sampleFrame) {
        if (volumeType == AnimationLipSyncEffect.VolumeType.SOUND_SOURCE) {
            return 1.0;
        }
        if (muted) {
            return 0.0;
        }
        if (volumeAttr == null) {
            return 1.0;
        }
        final Object rawVolumeFrames = sites.attrFGetKeyFrames().invoke(volumeAttr);
        if (rawVolumeFrames instanceof int[] volumeFrames && volumeFrames.length <= 1) {
            return computeVolumeGain(sites.attrGetValue().invoke(volumeAttr, sampleFrame));
        }
        return null;
    }

    private static double computeVolumeGain(final Object rawDb) {
        if (!(rawDb instanceof Number dbNum) || !Double.isFinite(dbNum.doubleValue())) {
            return 1.0;
        }
        final double db = dbNum.doubleValue();
        return db <= SOUND_MUTE_DB_THRESHOLD ? 0.0 : Math.pow(10.0, db / 20.0);
    }

    /**
     * Applies baked audio keyframes to {@code plan.sequence()}, optionally running native Cubism
     * {@code CMutableSequence$a.a} Bezier curve fitting with partial-range handle splicing when
     * out-of-range keyframes exist, and finishes with {@code forceUpdate()}.
     *
     * @param plan prepared LipSync bake plan
     */
    public void applyBakedCurve(final LipSyncBakePlan plan) {
        final GeneratedLipSyncCommandCallSites sites = callSitesSupplier.get();
        final Object sequence = plan.sequence();
        final int startFrame = plan.startFrame();
        final int endFrame = plan.endFrame();
        final Map<Integer, Double> keyframes = plan.bakedKeyframes();
        if (!plan.fitCurve()) {
            removeStaleKeyframesInRange(sites, plan.soundLevelAttr(), sequence, startFrame, endFrame, keyframes);
            for (Map.Entry<Integer, Double> entry : keyframes.entrySet()) {
                sites.mutableSequenceSetDoubleValueAuto().invoke(sequence, entry.getKey(), entry.getValue());
            }
            sites.mutableSequenceForceUpdate().invoke(sequence);
            return;
        }
        final Object companion = sites.mutableSequenceCompanion().readStatic();
        if (companion == null) {
            throw new IllegalStateException("CMutableSequence.Companion is unavailable for LipSync curve fitting.");
        }
        if (plan.hasOutOfRangeBefore() || plan.hasOutOfRangeAfter()) {
            final BoundaryHandleSnapshot startPrevSnapshot =
                    plan.hasOutOfRangeBefore() ? snapshotBezierHandle(sites, sequence, startFrame, true) : null;
            final BoundaryHandleSnapshot endNextSnapshot =
                    plan.hasOutOfRangeAfter() ? snapshotBezierHandle(sites, sequence, endFrame, false) : null;
            final Object endOutgoingCurveType =
                    plan.hasOutOfRangeAfter() ? sites.mutableSequenceCurveType().invoke(sequence, endFrame) : null;
            removeStaleKeyframesInRange(sites, plan.soundLevelAttr(), sequence, startFrame, endFrame, Map.of());
            optimizeAndSplicePartialRange(sites, plan, companion);
            if (startPrevSnapshot != null) {
                restoreBezierHandle(sites, sequence, startFrame, true, startPrevSnapshot);
            }
            if (endNextSnapshot != null) {
                restoreBezierHandle(sites, sequence, endFrame, false, endNextSnapshot);
            }
            if (endOutgoingCurveType != null) {
                sites.mutableSequenceSetCurveType().invoke(sequence, endFrame, endOutgoingCurveType);
            }
            sites.mutableSequenceForceUpdate().invoke(sequence);
            return;
        }
        sites.mutableSequenceClear().invoke(sequence);
        for (Map.Entry<Integer, Double> entry : keyframes.entrySet()) {
            sites.mutableSequenceSetDoubleValueAuto().invoke(sequence, entry.getKey(), entry.getValue());
        }
        sites.mutableSequenceOptimizeCurve().invoke(companion, sequence, null);
        sites.mutableSequenceForceUpdate().invoke(sequence);
    }

    private static void removeStaleKeyframesInRange(
            final GeneratedLipSyncCommandCallSites sites,
            final Object soundLevelAttr,
            final Object sequence,
            final int startFrame,
            final int endFrame,
            final Map<Integer, Double> keptKeyframes) {
        final Object rawExistingFrames =
                soundLevelAttr == null ? null : sites.attrFGetKeyFrames().invoke(soundLevelAttr);
        if (rawExistingFrames instanceof int[] existingFrames) {
            for (int frame : existingFrames) {
                if (frame >= startFrame && frame <= endFrame && !keptKeyframes.containsKey(frame)) {
                    sites.mutableSequenceRemoveDoubleValueAuto().invoke(sequence, frame);
                }
            }
        } else {
            for (int frame = startFrame; frame <= endFrame; frame++) {
                if (!keptKeyframes.containsKey(frame)) {
                    sites.mutableSequenceRemoveDoubleValueAuto().invoke(sequence, frame);
                }
            }
        }
    }

    private static void optimizeAndSplicePartialRange(
            final GeneratedLipSyncCommandCallSites sites, final LipSyncBakePlan plan, final Object companion) {
        final Map<Integer, Double> keyframes = plan.bakedKeyframes();
        final double baseValue =
                keyframes.isEmpty() ? 0.0 : keyframes.values().iterator().next();
        final Object tempSequence = sites.mutableSequenceCreate().construct(plan.soundLevelAttr(), baseValue);
        for (Map.Entry<Integer, Double> entry : keyframes.entrySet()) {
            sites.mutableSequenceSetDoubleValueAuto().invoke(tempSequence, entry.getKey(), entry.getValue());
        }
        sites.mutableSequenceOptimizeCurve().invoke(companion, tempSequence, null);
        final Object rawPoints = sites.mutableSequencePoints().invoke(tempSequence);
        final Object targetSequence = plan.sequence();
        final int fromFrame = plan.startFrame();
        final int toFrame = plan.endFrame();
        if (rawPoints instanceof Object[] optimizedPoints && optimizedPoints.length > 0) {
            final List<SplicedBezierPoint> splicedPoints = new ArrayList<>(optimizedPoints.length);
            for (final Object point : optimizedPoints) {
                if (point == null) {
                    continue;
                }
                final int frame = requireInt(sites.bezierPointPos().invoke(point), "optimized keyframe frame");
                if (frame < fromFrame || frame > toFrame) {
                    continue;
                }
                final double value = requireDouble(sites.bezierPointValue().invoke(point), "optimized keyframe value");
                sites.mutableSequenceSetDoubleValueAuto().invoke(targetSequence, frame, value);
                if (frame < toFrame) {
                    final Object curveType = sites.mutableSequenceCurveType().invoke(tempSequence, frame);
                    if (curveType != null) {
                        sites.mutableSequenceSetCurveType().invoke(targetSequence, frame, curveType);
                    }
                }
                splicedPoints.add(new SplicedBezierPoint(frame, point));
            }
            for (final SplicedBezierPoint spliced : splicedPoints) {
                final Object targetPoint = sites.mutableSequencePoint().invoke(targetSequence, spliced.frame());
                if (targetPoint == null) {
                    continue;
                }
                final boolean copyPrev = !(spliced.frame() == fromFrame && plan.hasOutOfRangeBefore());
                final boolean copyNext = !(spliced.frame() == toFrame && plan.hasOutOfRangeAfter());
                if (copyPrev) {
                    copyBezierHandle(
                            sites,
                            sites.bezierPointPrev().invoke(spliced.sourcePoint()),
                            sites.bezierPointPrev().invoke(targetPoint));
                }
                if (copyNext) {
                    copyBezierHandle(
                            sites,
                            sites.bezierPointNext().invoke(spliced.sourcePoint()),
                            sites.bezierPointNext().invoke(targetPoint));
                }
            }
        } else {
            for (Map.Entry<Integer, Double> entry : keyframes.entrySet()) {
                sites.mutableSequenceSetDoubleValueAuto().invoke(targetSequence, entry.getKey(), entry.getValue());
            }
        }
    }

    private static void verifyKeyframeValue(
            final GeneratedLipSyncCommandCallSites sites,
            final Object sequence,
            final int frame,
            final double expectedValue) {
        final Object actual = sites.mutableSequenceGetDoubleValue().invoke(sequence, frame);
        if (!(actual instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || Math.abs(number.doubleValue() - expectedValue) > ATTR_VALUE_TOLERANCE) {
            throw new IllegalStateException("LipSync baked keyframe readback mismatch at frame " + frame + ": expected="
                    + expectedValue + " actual=" + actual);
        }
    }

    private static BoundaryHandleSnapshot snapshotBezierHandle(
            final GeneratedLipSyncCommandCallSites sites, final Object sequence, final int frame, final boolean prev) {
        final Object point = sites.mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return null;
        }
        final Object ctrlPoint = prev
                ? sites.bezierPointPrev().invoke(point)
                : sites.bezierPointNext().invoke(point);
        if (ctrlPoint == null) {
            return null;
        }
        final float pos = requireFloat(sites.bezierCtrlPointPos().invoke(ctrlPoint), "bezier handle pos");
        final double value = requireDouble(sites.bezierCtrlPointValue().invoke(ctrlPoint), "bezier handle value");
        final boolean corner = requireBoolean(sites.bezierCtrlPointCorner().invoke(ctrlPoint), "bezier handle corner");
        return new BoundaryHandleSnapshot(pos, value, corner);
    }

    private static void restoreBezierHandle(
            final GeneratedLipSyncCommandCallSites sites,
            final Object sequence,
            final int frame,
            final boolean prev,
            final BoundaryHandleSnapshot snapshot) {
        final Object point = sites.mutableSequencePoint().invoke(sequence, frame);
        if (point == null) {
            return;
        }
        final Object ctrlPoint = prev
                ? sites.bezierPointPrev().invoke(point)
                : sites.bezierPointNext().invoke(point);
        if (ctrlPoint == null) {
            return;
        }
        sites.bezierCtrlPointSetPos().invoke(ctrlPoint, snapshot.pos());
        sites.bezierCtrlPointSetValue().invoke(ctrlPoint, snapshot.value());
        sites.bezierCtrlPointSetCorner().invoke(ctrlPoint, snapshot.corner());
    }

    private record BoundaryHandleSnapshot(float pos, double value, boolean corner) {}

    private static void copyBezierHandle(
            final GeneratedLipSyncCommandCallSites sites, final Object sourceCtrlPoint, final Object targetCtrlPoint) {
        if (sourceCtrlPoint == null || targetCtrlPoint == null) {
            return;
        }
        final float pos = requireFloat(sites.bezierCtrlPointPos().invoke(sourceCtrlPoint), "bezier handle pos");
        final double value = requireDouble(sites.bezierCtrlPointValue().invoke(sourceCtrlPoint), "bezier handle value");
        final boolean corner =
                requireBoolean(sites.bezierCtrlPointCorner().invoke(sourceCtrlPoint), "bezier handle corner");
        sites.bezierCtrlPointSetPos().invoke(targetCtrlPoint, pos);
        sites.bezierCtrlPointSetValue().invoke(targetCtrlPoint, value);
        sites.bezierCtrlPointSetCorner().invoke(targetCtrlPoint, corner);
    }

    /**
     * Verifies via readback that baked keyframes match the expected raw or fitted semantics and
     * that all out-of-range keyframes remain preserved.
     *
     * @param plan prepared LipSync bake plan
     * @return number of persisted keyframes in {@code [plan.startFrame(), plan.endFrame()]}
     */
    public int verifyBakedCurve(final LipSyncBakePlan plan) {
        final GeneratedLipSyncCommandCallSites sites = callSitesSupplier.get();
        final Object sequence = plan.sequence();
        final Object rawActualFrames =
                plan.soundLevelAttr() == null ? null : sites.attrFGetKeyFrames().invoke(plan.soundLevelAttr());
        final Set<Integer> persistedFrames = toFrameSet(rawActualFrames);
        for (final int preservedFrame : plan.preservedOutOfRangeFrames()) {
            if (!persistedFrames.contains(preservedFrame)) {
                throw new IllegalStateException(
                        "LipSync bake partial-range readback failed: out-of-range keyframe at frame "
                                + preservedFrame
                                + " was not preserved.");
            }
        }
        if (!plan.fitCurve()) {
            final Map<Integer, Double> expectedKeyframes = plan.bakedKeyframes();
            if (rawActualFrames instanceof int[] actualFrames) {
                int actualCountInRange = 0;
                for (int frame : actualFrames) {
                    if (frame >= plan.startFrame() && frame <= plan.endFrame()) {
                        actualCountInRange++;
                    }
                }
                if (actualCountInRange != expectedKeyframes.size()) {
                    throw new IllegalStateException("LipSync baked keyframe count mismatch in [" + plan.startFrame()
                            + ", " + plan.endFrame() + "]: expected=" + expectedKeyframes.size()
                            + " actual=" + actualCountInRange);
                }
            }
            if (expectedKeyframes.isEmpty()) {
                return 0;
            }
            final List<Map.Entry<Integer, Double>> entries = new ArrayList<>(expectedKeyframes.entrySet());
            final int size = entries.size();
            if (size <= MAX_VERIFY_SAMPLE_COUNT) {
                for (Map.Entry<Integer, Double> entry : entries) {
                    verifyKeyframeValue(sites, sequence, entry.getKey(), entry.getValue());
                }
                return size;
            }
            final int lastIndex = size - 1;
            final int sampleIntervals = MAX_VERIFY_SAMPLE_COUNT - 1;
            for (int i = 0; i < MAX_VERIFY_SAMPLE_COUNT; i++) {
                final int sampleIndex = (int) (((long) i * lastIndex + (sampleIntervals / 2)) / sampleIntervals);
                final Map.Entry<Integer, Double> entry = entries.get(sampleIndex);
                verifyKeyframeValue(sites, sequence, entry.getKey(), entry.getValue());
            }
            return size;
        }
        final Object rawPoints = sites.mutableSequencePoints().invoke(sequence);
        if (!(rawPoints instanceof Object[] points) || points.length == 0) {
            throw new IllegalStateException(
                    "LipSync fitted bake readback failed: sequence points are unavailable or empty for range ["
                            + plan.startFrame()
                            + ", "
                            + plan.endFrame()
                            + "].");
        }
        int inRangePointCount = 0;
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            final int frame = requireInt(sites.bezierPointPos().invoke(point), "baked keyframe frame");
            final double value = requireDouble(sites.bezierPointValue().invoke(point), "baked keyframe value");
            if (!Double.isFinite(value)) {
                throw new IllegalStateException(
                        "LipSync fitted bake readback failed: non-finite keyframe value at frame " + frame + ".");
            }
            if (frame >= plan.startFrame() && frame <= plan.endFrame() && persistedFrames.contains(frame)) {
                inRangePointCount++;
            }
        }
        if (inRangePointCount == 0) {
            throw new IllegalStateException("LipSync fitted bake readback failed: no persisted keyframes found in ["
                    + plan.startFrame()
                    + ", "
                    + plan.endFrame()
                    + "].");
        }
        return inRangePointCount;
    }

    private static Set<Integer> toFrameSet(final Object rawFrames) {
        if (!(rawFrames instanceof int[] frames) || frames.length == 0) {
            return Set.of();
        }
        final Set<Integer> result = new LinkedHashSet<>(frames.length);
        for (final int frame : frames) {
            result.add(frame);
        }
        return result;
    }

    private static int requireInt(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException("Expected integer for " + label + ", got: " + raw);
        }
        return number.intValue();
    }

    private static float requireFloat(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException("Expected float for " + label + ", got: " + raw);
        }
        return number.floatValue();
    }

    private static double requireDouble(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException("Expected double for " + label + ", got: " + raw);
        }
        return number.doubleValue();
    }

    private static boolean requireBoolean(final Object raw, final String label) {
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalStateException("Expected boolean for " + label + ", got: " + raw);
        }
        return flag;
    }

    private static double clamp01(final double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    private record SplicedBezierPoint(int frame, Object sourcePoint) {}

    /**
     * Pre-sampled LipSync audio bake plan with out-of-range keyframe preservation metadata.
     *
     * @param soundLevelAttr native {@code ATTR_SOUND_LEVEL} attribute ({@code CMvAttrF})
     * @param sequence native {@code CMutableSequence}
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param bakedKeyframes target sampled keyframes to write or fit
     * @param fitCurve whether native Cubism Bezier curve fitting is enabled
     * @param hasOutOfRangeBefore whether keyframes exist strictly before {@code startFrame}
     * @param hasOutOfRangeAfter whether keyframes exist strictly after {@code endFrame}
     * @param preservedOutOfRangeFrames existing keyframe frames outside {@code [startFrame, endFrame]}
     */
    public record LipSyncBakePlan(
            Object soundLevelAttr,
            Object sequence,
            int startFrame,
            int endFrame,
            Map<Integer, Double> bakedKeyframes,
            boolean fitCurve,
            boolean hasOutOfRangeBefore,
            boolean hasOutOfRangeAfter,
            Set<Integer> preservedOutOfRangeFrames) {}
}
