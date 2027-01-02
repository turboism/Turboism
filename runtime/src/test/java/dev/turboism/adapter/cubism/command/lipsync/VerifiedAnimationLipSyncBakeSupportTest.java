package dev.turboism.adapter.cubism.command.lipsync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;

class VerifiedAnimationLipSyncBakeSupportTest {

    private static final double MINUS_6_DB = -6.020599913279624;

    @Test
    void applyBakedCurveOnEmptyTrackPerformsZeroDeletesAndBoundedVerify() {
        final VerifiedAnimationLipSyncBakeSupport support = createSupport();
        final FakeAttr soundLevelAttr = new FakeAttr();
        final FakeAudioTrack audioTrack = new FakeAudioTrack(0, 10_800, t -> 0.5);
        final FakeMovieInfo movieInfo = new FakeMovieInfo(60.0);
        final EditorLipSyncRequest request = bakeRequest(0, 10_800, 3);

        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan plan = support.prepareLipSyncBakePlan(
                movieInfo, audioTrack, soundLevelAttr, AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT, request);
        assertNotNull(plan);
        assertEquals(3_601, plan.bakedKeyframes().size());

        soundLevelAttr.valueData.resetCounters();
        support.applyBakedCurve(plan);
        assertEquals(0, soundLevelAttr.valueData.removedFrames.size(), "empty track should issue zero deletes");
        assertEquals(3_601, soundLevelAttr.valueData.setCallCount);
        assertEquals(1, soundLevelAttr.valueData.forceUpdateCount);

        support.verifyBakedCurve(plan);
        assertEquals(8, soundLevelAttr.valueData.getCallCount, "bounded verify should read back at most 8 frames");
    }

    @Test
    void applyBakedCurveWithSparseExistingKeyframesDeletesOnlyStaleFramesInRange() {
        final VerifiedAnimationLipSyncBakeSupport support = createSupport();
        final FakeAttr soundLevelAttr = new FakeAttr();
        soundLevelAttr.valueData.keyframes.put(-5, 0.11);
        soundLevelAttr.valueData.keyframes.put(1, 0.22);
        soundLevelAttr.valueData.keyframes.put(3, 0.33);
        soundLevelAttr.valueData.keyframes.put(7, 0.44);
        soundLevelAttr.valueData.keyframes.put(12, 0.55);
        soundLevelAttr.valueData.keyframes.put(50, 0.66);

        final Map<Integer, Double> target = new LinkedHashMap<>();
        for (int frame = 0; frame <= 18; frame += 3) {
            target.put(frame, 0.8);
        }

        soundLevelAttr.valueData.resetCounters();
        support.applyBakedCurve(rawPlan(soundLevelAttr, 0, 20, target, Set.of(-5, 50)));

        assertEquals(List.of(1, 7), soundLevelAttr.valueData.removedFrames);
        assertEquals(target.size(), soundLevelAttr.valueData.setCallCount);
        assertEquals(1, soundLevelAttr.valueData.forceUpdateCount);
        assertEquals(0.11, soundLevelAttr.valueData.keyframes.get(-5), 1e-9);
        assertEquals(0.66, soundLevelAttr.valueData.keyframes.get(50), 1e-9);
        assertFalse(soundLevelAttr.valueData.keyframes.containsKey(1));
        assertFalse(soundLevelAttr.valueData.keyframes.containsKey(7));
        for (int frame = 0; frame <= 18; frame += 3) {
            assertEquals(0.8, soundLevelAttr.valueData.keyframes.get(frame), 1e-9);
        }
    }

    @Test
    void applyBakedCurveUndoAndRedoAreSymmetricWithMinimalDeletes() {
        final VerifiedAnimationLipSyncBakeSupport support = createSupport();
        final FakeAttr soundLevelAttr = new FakeAttr();
        soundLevelAttr.valueData.keyframes.put(2, 0.25);
        soundLevelAttr.valueData.keyframes.put(10, 0.75);
        soundLevelAttr.valueData.keyframes.put(40, 0.90);
        final Map<Integer, Double> preBakeKeyframes = Map.of(2, 0.25, 10, 0.75);

        final FakeAudioTrack audioTrack = new FakeAudioTrack(0, 30, t -> 0.6);
        final FakeMovieInfo movieInfo = new FakeMovieInfo(30.0);
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan plan = support.prepareLipSyncBakePlan(
                movieInfo,
                audioTrack,
                soundLevelAttr,
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                bakeRequest(0, 30, 5));
        assertNotNull(plan);
        assertEquals(Set.of(40), plan.preservedOutOfRangeFrames());

        // Initial apply: only frame 2 is stale (frame 10 is overwritten directly).
        soundLevelAttr.valueData.resetCounters();
        support.applyBakedCurve(plan);
        assertEquals(List.of(2), soundLevelAttr.valueData.removedFrames);
        support.verifyBakedCurve(plan);

        // Restore prior keyframes: only newly baked frames not in preBakeKeyframes are removed (6 frames, not 31).
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan restorePlan =
                rawPlan(soundLevelAttr, plan.startFrame(), plan.endFrame(), preBakeKeyframes, Set.of(40));
        soundLevelAttr.valueData.resetCounters();
        support.applyBakedCurve(restorePlan);
        assertEquals(List.of(0, 5, 15, 20, 25, 30), soundLevelAttr.valueData.removedFrames);
        assertEquals(Map.of(2, 0.25, 10, 0.75, 40, 0.90), soundLevelAttr.valueData.keyframes);

        // Re-apply: only frame 2 is removed again; exact baked curve + untouched frame 40 restored.
        soundLevelAttr.valueData.resetCounters();
        support.applyBakedCurve(plan);
        assertEquals(List.of(2), soundLevelAttr.valueData.removedFrames);
        assertEquals(0.90, soundLevelAttr.valueData.keyframes.get(40), 1e-9);
        for (int frame = 0; frame <= 30; frame += 5) {
            assertEquals(0.6, soundLevelAttr.valueData.keyframes.get(frame), 1e-6);
        }
    }

    @Test
    void nullAttrFGetKeyFramesFallsBackSafelyInApplyAndVerify() {
        final VerifiedAnimationLipSyncBakeSupport support = createSupport();
        final FakeAttr soundLevelAttr = new FakeAttr();
        soundLevelAttr.returnNullKeyFrames = true;
        soundLevelAttr.valueData.keyframes.put(2, 0.5);
        soundLevelAttr.valueData.keyframes.put(5, 0.9);

        final Map<Integer, Double> target = new LinkedHashMap<>();
        target.put(0, 0.1);
        target.put(5, 0.2);
        target.put(10, 0.3);
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan plan =
                rawPlan(soundLevelAttr, 0, 10, target, Set.of());

        soundLevelAttr.valueData.resetCounters();
        support.applyBakedCurve(plan);

        // Full range [0, 10] minus {0, 5, 10} = 8 frames removed.
        assertEquals(List.of(1, 2, 3, 4, 6, 7, 8, 9), soundLevelAttr.valueData.removedFrames);
        assertEquals(target, soundLevelAttr.valueData.keyframes);

        // Verify skips count check when getKeyFrames() returns null, but still checks all 3 values.
        soundLevelAttr.valueData.resetCounters();
        support.verifyBakedCurve(plan);
        assertEquals(3, soundLevelAttr.valueData.getCallCount);

        // Deviating value is still detected during fallback verification.
        soundLevelAttr.valueData.keyframes.put(5, 0.25);
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(plan));
    }

    @Test
    void verifyBakedCurveDetectsCountMismatchAndBoundedSampleDeviations() {
        final VerifiedAnimationLipSyncBakeSupport support = createSupport();
        final FakeAttr soundLevelAttr = new FakeAttr();

        // Empty expected keyframes: succeeds when range is empty, fails if stale keyframe exists.
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan emptyPlan =
                rawPlan(soundLevelAttr, 0, 10, Map.of(), Set.of());
        support.verifyBakedCurve(emptyPlan);
        assertEquals(0, soundLevelAttr.valueData.getCallCount);
        soundLevelAttr.valueData.keyframes.put(4, 0.5);
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(emptyPlan));
        soundLevelAttr.valueData.keyframes.clear();

        // Small curve (<= 8 frames): verifies every frame and detects interior mismatch.
        final Map<Integer, Double> small = new LinkedHashMap<>();
        for (int i = 0; i < 6; i++) {
            small.put(i * 2, 0.1 * i);
            soundLevelAttr.valueData.keyframes.put(i * 2, 0.1 * i);
        }
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan smallPlan =
                rawPlan(soundLevelAttr, 0, 10, small, Set.of());
        soundLevelAttr.valueData.resetCounters();
        support.verifyBakedCurve(smallPlan);
        assertEquals(6, soundLevelAttr.valueData.getCallCount);

        soundLevelAttr.valueData.keyframes.put(6, 0.99);
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(smallPlan));
        soundLevelAttr.valueData.keyframes.clear();

        // Large curve (100 frames): verifies count + exactly 8 samples (first, last, 6 interior).
        final Map<Integer, Double> large = new LinkedHashMap<>();
        for (int i = 0; i < 100; i++) {
            large.put(i, 0.5);
            soundLevelAttr.valueData.keyframes.put(i, 0.5);
        }
        // Extra out-of-range keyframe does not affect in-range count.
        soundLevelAttr.valueData.keyframes.put(200, 0.9);

        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan largePlan =
                rawPlan(soundLevelAttr, 0, 99, large, Set.of(200));
        soundLevelAttr.valueData.resetCounters();
        support.verifyBakedCurve(largePlan);
        assertEquals(8, soundLevelAttr.valueData.getCallCount);
        assertEquals(0, soundLevelAttr.valueData.readFrames.get(0));
        assertEquals(99, soundLevelAttr.valueData.readFrames.get(7));

        // Detect extra in-range keyframe (count mismatch).
        soundLevelAttr.valueData.keyframes.put(100, 0.5);
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan largeExpandedRangePlan =
                rawPlan(soundLevelAttr, 0, 100, large, Set.of(200));
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(largeExpandedRangePlan));
        soundLevelAttr.valueData.keyframes.remove(100);

        // Detect first-frame deviation.
        soundLevelAttr.valueData.keyframes.put(0, 0.51);
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(largePlan));
        soundLevelAttr.valueData.keyframes.put(0, 0.5);

        // Detect last-frame deviation.
        soundLevelAttr.valueData.keyframes.put(99, 0.49);
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(largePlan));
        soundLevelAttr.valueData.keyframes.put(99, 0.5);

        // Detect sampled interior-frame deviation.
        final int sampledInteriorFrame = soundLevelAttr.valueData.readFrames.get(3);
        assertTrue(sampledInteriorFrame > 0 && sampledInteriorFrame < 99);
        soundLevelAttr.valueData.keyframes.put(sampledInteriorFrame, 0.75);
        assertThrows(IllegalStateException.class, () -> support.verifyBakedCurve(largePlan));
    }

    @Test
    void prepareLipSyncBakePlanUsesConstantVolumeFastPathAndPreservesAnimatedVolumeTracks() {
        final VerifiedAnimationLipSyncBakeSupport support = createSupport();
        final FakeMovieInfo movieInfo = new FakeMovieInfo(30.0);

        // 1) Constant volume (0 keyframes on volumeAttr): attrGetValue called once before the loop.
        final FakeAttr soundLevelAttr1 = new FakeAttr();
        final FakeAudioTrack constantTrack = new FakeAudioTrack(0, 60, t -> 0.8);
        constantTrack.soundEffect.attrVolume.defaultValue = MINUS_6_DB;
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan constantPlan = support.prepareLipSyncBakePlan(
                movieInfo,
                constantTrack,
                soundLevelAttr1,
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                bakeRequest(0, 60, 3));
        assertNotNull(constantPlan);
        assertEquals(21, constantPlan.bakedKeyframes().size());
        assertEquals(1, constantTrack.soundEffect.attrVolume.getValueCallCount);
        for (double level : constantPlan.bakedKeyframes().values()) {
            assertEquals(0.4, level, 1e-4);
        }

        // 2) Single-keyframe volume track: still constant, attrGetValue called once.
        final FakeAttr soundLevelAttr2 = new FakeAttr();
        final FakeAudioTrack singleKeyTrack = new FakeAudioTrack(0, 60, t -> 0.8);
        singleKeyTrack.soundEffect.attrVolume.defaultValue = MINUS_6_DB;
        singleKeyTrack.soundEffect.attrVolume.valueData.keyframes.put(0, MINUS_6_DB);
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan singleKeyPlan = support.prepareLipSyncBakePlan(
                movieInfo,
                singleKeyTrack,
                soundLevelAttr2,
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                bakeRequest(0, 60, 3));
        assertNotNull(singleKeyPlan);
        assertEquals(1, singleKeyTrack.soundEffect.attrVolume.getValueCallCount);
        for (double level : singleKeyPlan.bakedKeyframes().values()) {
            assertEquals(0.4, level, 1e-4);
        }

        // 3) Animated volume track (2+ keyframes): attrGetValue queried per frame.
        final FakeAttr soundLevelAttr3 = new FakeAttr();
        final FakeAudioTrack animatedTrack = new FakeAudioTrack(0, 60, t -> 0.8);
        animatedTrack.soundEffect.attrVolume.valueData.keyframes.put(0, 0.0);
        animatedTrack.soundEffect.attrVolume.valueData.keyframes.put(30, MINUS_6_DB);
        animatedTrack.soundEffect.attrVolume.valueData.keyframes.put(60, -60.0);
        animatedTrack.soundEffect.attrVolume.frameValues.put(0, 0.0);
        animatedTrack.soundEffect.attrVolume.frameValues.put(30, MINUS_6_DB);
        animatedTrack.soundEffect.attrVolume.frameValues.put(60, -60.0);
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan animatedPlan = support.prepareLipSyncBakePlan(
                movieInfo,
                animatedTrack,
                soundLevelAttr3,
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                bakeRequest(0, 60, 3));
        assertNotNull(animatedPlan);
        assertEquals(21, animatedTrack.soundEffect.attrVolume.getValueCallCount);
        assertEquals(0.8, animatedPlan.bakedKeyframes().get(0), 1e-5);
        assertEquals(0.4, animatedPlan.bakedKeyframes().get(30), 1e-4);
        assertEquals(0.0, animatedPlan.bakedKeyframes().get(60), 1e-6);

        // 4) Null getKeyFrames() on volumeAttr: conservatively falls back to per-frame attrGetValue.
        final FakeAttr soundLevelAttr4 = new FakeAttr();
        final FakeAudioTrack nullKeysTrack = new FakeAudioTrack(0, 60, t -> 0.8);
        nullKeysTrack.soundEffect.attrVolume.returnNullKeyFrames = true;
        nullKeysTrack.soundEffect.attrVolume.defaultValue = MINUS_6_DB;
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan nullKeysPlan = support.prepareLipSyncBakePlan(
                movieInfo,
                nullKeysTrack,
                soundLevelAttr4,
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                bakeRequest(0, 60, 3));
        assertNotNull(nullKeysPlan);
        assertEquals(21, nullKeysTrack.soundEffect.attrVolume.getValueCallCount);

        // 5) Muted track and SOUND_SOURCE never query volumeAttr.
        final FakeAudioTrack mutedTrack = new FakeAudioTrack(0, 30, t -> 0.8);
        mutedTrack.muted = true;
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan mutedPlan = support.prepareLipSyncBakePlan(
                movieInfo,
                mutedTrack,
                new FakeAttr(),
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                bakeRequest(0, 30, 5));
        assertNotNull(mutedPlan);
        assertEquals(0, mutedTrack.soundEffect.attrVolume.getValueCallCount);
        for (double level : mutedPlan.bakedKeyframes().values()) {
            assertEquals(0.0, level, 1e-9);
        }

        final FakeAudioTrack sourceTrack = new FakeAudioTrack(0, 30, t -> 0.8);
        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan sourcePlan = support.prepareLipSyncBakePlan(
                movieInfo,
                sourceTrack,
                new FakeAttr(),
                AnimationLipSyncEffect.VolumeType.SOUND_SOURCE,
                bakeRequest(0, 30, 5));
        assertNotNull(sourcePlan);
        assertEquals(0, sourceTrack.soundEffect.attrVolume.getValueCallCount);
        for (double level : sourcePlan.bakedKeyframes().values()) {
            assertEquals(0.8, level, 1e-6);
        }
    }

    private static VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan rawPlan(
            final FakeAttr soundLevelAttr,
            final int startFrame,
            final int endFrame,
            final Map<Integer, Double> keyframes,
            final Set<Integer> preservedOutOfRangeFrames) {
        boolean hasBefore = false;
        boolean hasAfter = false;
        for (int frame : preservedOutOfRangeFrames) {
            if (frame < startFrame) {
                hasBefore = true;
            } else if (frame > endFrame) {
                hasAfter = true;
            }
        }
        return new VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan(
                soundLevelAttr,
                soundLevelAttr.valueData,
                startFrame,
                endFrame,
                keyframes,
                false,
                hasBefore,
                hasAfter,
                preservedOutOfRangeFrames);
    }

    private static EditorLipSyncRequest bakeRequest(final int startFrame, final int endFrame, final int step) {
        return new EditorLipSyncRequest(
                "HeroModel",
                false,
                false,
                List.of(),
                Optional.of("voice.wav"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                0,
                true,
                OptionalInt.of(startFrame),
                OptionalInt.of(endFrame),
                step,
                Optional.of(AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT),
                false);
    }

    private static VerifiedAnimationLipSyncBakeSupport createSupport() {
        final String attrC = FakeAttr.class.getName().replace('.', '/');
        final String seqC = FakeMutableSequence.class.getName().replace('.', '/');
        final String miC = FakeMovieInfo.class.getName().replace('.', '/');
        final String mslC = FakeMovieSoundLevel.class.getName().replace('.', '/');
        final String progC = FakeProgress.class.getName().replace('.', '/');
        final String sndEffC = FakeSoundEffect.class.getName().replace('.', '/');
        final String trkC = FakeAudioTrack.class.getName().replace('.', '/');
        final int pub = Opcodes.ACC_PUBLIC;

        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector(VerifiedAnimationLipSyncAliases.ANIMATION_JAVA_SOUND_TRACK_CLASS, trkC),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_JAVA_SOUND_TRACK_GET_SOUND_LEVEL,
                        trkC,
                        "getSoundLevel",
                        "(L" + progC + ";)L" + mslC + ";",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_SOUND_TRACK_GET_START_FRAME,
                        trkC,
                        "getSoundStartFrame",
                        "()I",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_START, trkC, "getStart", "()I", pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_END, trkC, "getEnd", "()I", pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_MUTE, trkC, "isMuted", "()Z", pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_SOUND_EFFECT,
                        trkC,
                        "getSoundEffect",
                        "()L" + sndEffC + ";",
                        pub),
                StaticSelector.field(
                        VerifiedAnimationLipSyncAliases.ANIMATION_SOUND_EFFECT_ATTR_VOLUME,
                        sndEffC,
                        "attrVolume",
                        "L" + attrC + ";",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_MOVIE_INFO_GET_FPS, miC, "getFps", "()D", pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_MOVIE_SOUND_LEVEL_GET_LEVEL01,
                        mslC,
                        "getLevel01",
                        "(D)F",
                        pub),
                StaticSelector.classSelector(VerifiedAnimationLipSyncAliases.ANIMATION_PROGRESS_CLASS, progC),
                StaticSelector.method(
                        "cubism.editor-command.animation.attr.get-value",
                        attrC,
                        "getValue",
                        "(I)Ljava/lang/Object;",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_ATTR_F_GET_VALUE_DATA,
                        attrC,
                        "getValueData",
                        "()L" + seqC + ";",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_ATTR_F_GET_KEY_FRAMES,
                        attrC,
                        "getKeyFrames",
                        "()[I",
                        pub),
                StaticSelector.classSelector(VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_CLASS, seqC),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO,
                        seqC,
                        "removeDoubleValueAuto",
                        "(I)Z",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO,
                        seqC,
                        "setDoubleValueAuto",
                        "(ID)V",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_GET_DOUBLE_VALUE,
                        seqC,
                        "getDoubleValue",
                        "(I)D",
                        pub),
                StaticSelector.method(
                        VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_FORCE_UPDATE,
                        seqC,
                        "forceUpdate",
                        "()V",
                        pub));

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorCommandAnimationVerificationManifest.ADAPTER_SLICE_ID,
                Set.of(EditorCommandAnimationVerificationManifest.CAPABILITY_ID),
                selectors,
                VerifiedAnimationLipSyncBakeSupportTest.class.getClassLoader());
        final GeneratedLipSyncCommandCallSites callSites = GeneratedLipSyncCommandCallSites.bind(resolver);
        return new VerifiedAnimationLipSyncBakeSupport(() -> callSites);
    }

    public interface FakeProgress {
        boolean isCanceled();
    }

    public static final class FakeMovieInfo {
        private final double fps;

        FakeMovieInfo(final double fps) {
            this.fps = fps;
        }

        public double getFps() {
            return fps;
        }
    }

    public static final class FakeMovieSoundLevel {
        private final DoubleUnaryOperator sampler;

        FakeMovieSoundLevel(final DoubleUnaryOperator sampler) {
            this.sampler = sampler;
        }

        public float getLevel01(final double timeSec) {
            return (float) sampler.applyAsDouble(timeSec);
        }
    }

    public static final class FakeSoundEffect {
        public final FakeAttr attrVolume = new FakeAttr();
    }

    public static final class FakeAudioTrack {
        final int startFrame;
        final int endFrame;
        int soundStartFrame;
        boolean muted;
        final FakeSoundEffect soundEffect = new FakeSoundEffect();
        final FakeMovieSoundLevel soundLevel;

        FakeAudioTrack(final int startFrame, final int endFrame, final DoubleUnaryOperator sampler) {
            this.startFrame = startFrame;
            this.endFrame = endFrame;
            this.soundLevel = new FakeMovieSoundLevel(sampler);
        }

        public int getStart() {
            return startFrame;
        }

        public int getEnd() {
            return endFrame;
        }

        public int getSoundStartFrame() {
            return soundStartFrame;
        }

        public boolean isMuted() {
            return muted;
        }

        public FakeSoundEffect getSoundEffect() {
            return soundEffect;
        }

        public FakeMovieSoundLevel getSoundLevel(final FakeProgress progress) {
            return soundLevel;
        }
    }

    public static final class FakeMutableSequence {
        final TreeMap<Integer, Double> keyframes = new TreeMap<>();
        final List<Integer> removedFrames = new ArrayList<>();
        final List<Integer> readFrames = new ArrayList<>();
        int setCallCount;
        int getCallCount;
        int forceUpdateCount;

        void resetCounters() {
            removedFrames.clear();
            readFrames.clear();
            setCallCount = 0;
            getCallCount = 0;
            forceUpdateCount = 0;
        }

        public boolean removeDoubleValueAuto(final int frame) {
            removedFrames.add(frame);
            return keyframes.remove(frame) != null;
        }

        public void setDoubleValueAuto(final int frame, final double value) {
            setCallCount++;
            keyframes.put(frame, value);
        }

        public double getDoubleValue(final int frame) {
            getCallCount++;
            readFrames.add(frame);
            return keyframes.getOrDefault(frame, 0.0);
        }

        public void forceUpdate() {
            forceUpdateCount++;
        }
    }

    public static final class FakeAttr {
        final FakeMutableSequence valueData = new FakeMutableSequence();
        final TreeMap<Integer, Object> frameValues = new TreeMap<>();
        Object defaultValue = 0.0;
        boolean returnNullKeyFrames;
        int getValueCallCount;

        public FakeMutableSequence getValueData() {
            return valueData;
        }

        public int[] getKeyFrames() {
            if (returnNullKeyFrames) {
                return null;
            }
            return valueData.keyframes.keySet().stream()
                    .mapToInt(Integer::intValue)
                    .toArray();
        }

        public Object getValue(final int frame) {
            getValueCallCount++;
            return frameValues.getOrDefault(frame, defaultValue);
        }
    }
}
