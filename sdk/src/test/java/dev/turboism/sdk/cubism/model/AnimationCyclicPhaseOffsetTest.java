package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlanRequest;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class AnimationCyclicPhaseOffsetTest {

    private static final double SAMPLE_TOLERANCE = 1e-4;

    @Test
    void cyclicPhaseOffsetPreservesExactSampledCurveForBezierSmoothLinearStepAndInverseStep() {
        final int loopStart = 0;
        final int loopEnd = 30;
        final int period = loopEnd - loopStart;

        // Free Bezier closed loop [0, 30] with C1 cross-seam tangents
        final List<AnimationKeyframe> bezierKeys = List.of(
                AnimationKeyframe.scalar(
                        0,
                        0.0,
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        Optional.of(new AnimationBezierHandle(4.0f, 0.4, false))),
                AnimationKeyframe.scalar(
                        12,
                        1.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new AnimationBezierHandle(8.0f, 1.0, false)),
                        Optional.of(new AnimationBezierHandle(17.0f, 1.0, false))),
                AnimationKeyframe.scalar(
                        30,
                        0.0,
                        AnimationCurveType.LINEAR,
                        Optional.of(new AnimationBezierHandle(26.0f, -0.4, false)),
                        Optional.empty()));

        // Test positive, negative, and multi-period offsets
        for (final int offset : new int[] {5, -7, 35, -67, 30, -30, 0}) {
            final AnimationCyclicPhaseOffsetPlan plan =
                    AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                            0,
                            60,
                            loopStart,
                            loopEnd,
                            offset,
                            0,
                            AnimationLoopUnclosedPolicy.FAIL,
                            AnimationCurveTools.LoopAnchor.MATCH_START,
                            List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, bezierKeys))));

            assertTrue(plan.isValid(), "Expected valid plan for offset=" + offset + ", issues=" + plan.issues());
            assertEquals(1, plan.attributePlans().size());
            final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap =
                    plan.attributePlans().get(0);
            assertTrue(ap.afterContinuity().isPresent());
            assertTrue(ap.afterContinuity().get().valueContinuous());
            assertTrue(ap.afterContinuity().get().tangentContinuous());

            // Verify dense sampling matches exact periodic shift of original curve
            for (int step = 0; step <= 120; step++) {
                final double f = loopStart + (period * step) / 120.0;
                final double shifted = AnimationCurveTools.evaluateScalarTrack(ap.resultingKeyframes(), f);
                double origF = f - offset;
                origF = loopStart + ((((origF - loopStart) % period) + period) % period);
                final double expected = AnimationCurveTools.evaluateScalarTrack(bezierKeys, origF);
                assertEquals(expected, shifted, SAMPLE_TOLERANCE, "Mismatch at f=" + f + ", offset=" + offset);
            }
        }

        // SMOOTH curve type
        final List<AnimationKeyframe> smoothKeys = List.of(
                AnimationKeyframe.scalar(0, 0.2, AnimationCurveType.SMOOTH, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(15, 0.9, AnimationCurveType.SMOOTH, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 0.2, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        assertDenseEquivalence(smoothKeys, 0, 30, 4, true);
        assertDenseEquivalence(smoothKeys, 0, 30, -9, true);

        // LINEAR curve type
        final List<AnimationKeyframe> linearKeys = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(10, 1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        assertDenseEquivalence(linearKeys, 0, 30, 6, false);
        assertDenseEquivalence(linearKeys, 0, 30, -4, false);

        // STEP curve type
        final List<AnimationKeyframe> stepKeys = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(10, 1.0, AnimationCurveType.STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(20, 0.5, AnimationCurveType.STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        final AnimationCyclicPhaseOffsetPlan stepPlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        60,
                        0,
                        30,
                        5,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "step", AnimationAttributeKind.FLOAT, true, true, stepKeys))));
        assertTrue(stepPlan.isValid(), "STEP plan should be valid: " + stepPlan.issues());
        final List<AnimationKeyframe> stepResult =
                stepPlan.attributePlans().get(0).resultingKeyframes();
        assertTrue(
                stepPlan.attributePlans().get(0).afterContinuity().orElseThrow().valueContinuous());
        // Sample interior of each step segment
        assertEquals(0.5, AnimationCurveTools.evaluateScalarTrack(stepResult, 2.5), SAMPLE_TOLERANCE);
        assertEquals(0.0, AnimationCurveTools.evaluateScalarTrack(stepResult, 7.5), SAMPLE_TOLERANCE);
        assertEquals(1.0, AnimationCurveTools.evaluateScalarTrack(stepResult, 17.5), SAMPLE_TOLERANCE);
        assertEquals(0.5, AnimationCurveTools.evaluateScalarTrack(stepResult, 27.5), SAMPLE_TOLERANCE);

        // INVERSE_STEP curve type
        final List<AnimationKeyframe> invStepKeys = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.INVERSE_STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(10, 1.0, AnimationCurveType.INVERSE_STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(20, 0.5, AnimationCurveType.INVERSE_STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        final AnimationCyclicPhaseOffsetPlan invStepPlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        60,
                        0,
                        30,
                        5,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "inv", AnimationAttributeKind.FLOAT, true, true, invStepKeys))));
        assertTrue(invStepPlan.isValid(), "INVERSE_STEP plan should be valid: " + invStepPlan.issues());
        assertTrue(invStepPlan
                .attributePlans()
                .get(0)
                .afterContinuity()
                .orElseThrow()
                .valueContinuous());
    }

    @Test
    void multiAttributeCascadeAppliesIncrementalOffsetsAndPreservesKeysOutsideLoop() {
        final List<AnimationKeyframe> trackWithOuterKeys = List.of(
                AnimationKeyframe.scalar(-5, -1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(10, 1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(20, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(35, 2.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));

        final AnimationCyclicPhaseOffsetPlan plan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        -10,
                        60,
                        0,
                        20,
                        2,
                        2,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(
                                target(
                                        "t1",
                                        "ParamHairFront",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true,
                                        trackWithOuterKeys),
                                target(
                                        "t1",
                                        "ParamHairSide",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true,
                                        trackWithOuterKeys),
                                target(
                                        "t1",
                                        "ParamSkirt",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true,
                                        trackWithOuterKeys))));

        assertTrue(plan.isValid(), "Cascade plan should be valid: " + plan.issues());
        assertEquals(3, plan.attributePlans().size());
        assertEquals(2, plan.attributePlans().get(0).appliedOffsetFrames());
        assertEquals(4, plan.attributePlans().get(1).appliedOffsetFrames());
        assertEquals(6, plan.attributePlans().get(2).appliedOffsetFrames());

        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap : plan.attributePlans()) {
            // Outer keys at -5 and 35 remain untouched
            assertEquals(-5, ap.resultingKeyframes().get(0).frame());
            assertEquals(-1.0, ap.resultingKeyframes().get(0).value().orElseThrow(), 1e-6);
            assertEquals(
                    35,
                    ap.resultingKeyframes()
                            .get(ap.resultingKeyframes().size() - 1)
                            .frame());
            assertEquals(
                    2.0,
                    ap.resultingKeyframes()
                            .get(ap.resultingKeyframes().size() - 1)
                            .value()
                            .orElseThrow(),
                    1e-6);
            // Peak at original frame 10 moves to 10 + appliedOffset
            final int expectedPeakFrame = 10 + ap.appliedOffsetFrames();
            assertEquals(
                    1.0,
                    AnimationCurveTools.evaluateScalarTrack(ap.resultingKeyframes(), expectedPeakFrame),
                    SAMPLE_TOLERANCE);
        }
    }

    @Test
    void preflightRejectsUnclosedLockedInvalidRangeEmptyAndNonMonotonicHandles() {
        final List<AnimationKeyframe> unclosed = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(20, 1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));

        // Default FAIL policy rejects unclosed loop
        final AnimationCyclicPhaseOffsetPlan failPlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        40,
                        0,
                        20,
                        4,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, unclosed))));
        assertFalse(failPlan.isValid());
        assertTrue(failPlan.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.LOOP_NOT_CLOSED));

        // AUTO_CLOSE closes seam and succeeds
        final AnimationCyclicPhaseOffsetPlan autoClosePlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        40,
                        0,
                        20,
                        4,
                        0,
                        AnimationLoopUnclosedPolicy.AUTO_CLOSE,
                        AnimationCurveTools.LoopAnchor.AVERAGE,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, unclosed))));
        assertTrue(autoClosePlan.isValid(), "AUTO_CLOSE should succeed: " + autoClosePlan.issues());
        assertTrue(autoClosePlan
                .attributePlans()
                .get(0)
                .afterContinuity()
                .orElseThrow()
                .valueContinuous());

        // Locked track & locked attribute
        final AnimationCyclicPhaseOffsetPlan lockedPlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        40,
                        0,
                        20,
                        4,
                        0,
                        AnimationLoopUnclosedPolicy.AUTO_CLOSE,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, false, false, unclosed))));
        assertFalse(lockedPlan.isValid());
        assertTrue(lockedPlan.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.TRACK_LOCKED));
        assertTrue(lockedPlan.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_LOCKED));

        // Invalid loop range
        final AnimationCyclicPhaseOffsetPlan invalidRange =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        40,
                        20,
                        20,
                        4,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of()));
        assertFalse(invalidRange.isValid());
        assertTrue(invalidRange.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.INVALID_LOOP_RANGE));

        // Empty loop range
        final List<AnimationKeyframe> outsideOnly = List.of(
                AnimationKeyframe.scalar(30, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        final AnimationCyclicPhaseOffsetPlan emptyRange =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        40,
                        0,
                        20,
                        4,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, outsideOnly))));
        assertFalse(emptyRange.isValid());
        assertTrue(emptyRange.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.EMPTY_LOOP_RANGE));

        // Non-monotonic Bezier handle
        final List<AnimationKeyframe> badHandle = List.of(
                AnimationKeyframe.scalar(
                        0,
                        0.0,
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        Optional.of(new AnimationBezierHandle(25.0f, 0.5, false))),
                AnimationKeyframe.scalar(20, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        final AnimationCyclicPhaseOffsetPlan nonMono =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        40,
                        0,
                        20,
                        4,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, badHandle))));
        assertFalse(nonMono.isValid());
        assertTrue(nonMono.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.NON_MONOTONIC_BEZIER_HANDLE));
    }

    @Test
    void cyclicPhaseOffsetPreservesForceFixSmoothHandleOnOriginalKeysAndLeavesSyntheticBoundariesEmpty() {
        // Closed loop [0, 30] with outer keys at -5 and 40, plus interior key at 10 (no handles, locked)
        // and key at 20 (explicitly unlocked).
        final List<AnimationKeyframe> keys = List.of(
                AnimationKeyframe.scalar(
                        -5, -1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true)),
                AnimationKeyframe.scalar(
                        0,
                        0.0,
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        Optional.of(new AnimationBezierHandle(3.0f, 0.3, false)),
                        Optional.of(true)),
                AnimationKeyframe.scalar(
                        10, 1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true)),
                AnimationKeyframe.scalar(
                        20, 0.5, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(false)),
                AnimationKeyframe.scalar(
                        30, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true)),
                AnimationKeyframe.scalar(
                        40, 2.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(false)));

        // Offset +5 splits at frame 25 (between 20 and 30, not an existing key)
        final AnimationCyclicPhaseOffsetPlan splitPlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        -10,
                        60,
                        0,
                        30,
                        5,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, keys))));
        assertTrue(splitPlan.isValid(), "Expected valid split plan: " + splitPlan.issues());
        final List<AnimationKeyframe> splitResult =
                splitPlan.attributePlans().get(0).resultingKeyframes();

        // Outer keys keep their original flags
        assertEquals(Optional.of(true), keyAt(splitResult, -5).forceFixSmoothHandle());
        assertEquals(Optional.of(false), keyAt(splitResult, 40).forceFixSmoothHandle());
        // Newly split boundaries at 0 and 30 must remain empty (not falsely locked)
        assertEquals(Optional.empty(), keyAt(splitResult, 0).forceFixSmoothHandle());
        assertEquals(Optional.empty(), keyAt(splitResult, 30).forceFixSmoothHandle());
        // Original interior keys shifted by +5: 0->5 (true), 10->15 (true, no handles), 20->25 (false)
        assertEquals(Optional.of(true), keyAt(splitResult, 5).forceFixSmoothHandle());
        assertEquals(Optional.of(true), keyAt(splitResult, 15).forceFixSmoothHandle());
        assertEquals(Optional.of(false), keyAt(splitResult, 25).forceFixSmoothHandle());

        // Offset +10 splits directly on existing key at frame 20 (forceFixSmoothHandle=false)
        final AnimationCyclicPhaseOffsetPlan exactSplitPlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        -10,
                        60,
                        0,
                        30,
                        10,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, keys))));
        assertTrue(exactSplitPlan.isValid(), "Expected valid exact-split plan: " + exactSplitPlan.issues());
        final List<AnimationKeyframe> exactResult =
                exactSplitPlan.attributePlans().get(0).resultingKeyframes();
        assertEquals(Optional.of(false), keyAt(exactResult, 0).forceFixSmoothHandle());
        assertEquals(Optional.of(true), keyAt(exactResult, 10).forceFixSmoothHandle());
        assertEquals(Optional.of(true), keyAt(exactResult, 20).forceFixSmoothHandle());
        assertEquals(Optional.of(false), keyAt(exactResult, 30).forceFixSmoothHandle());

        // AUTO_CLOSE synthesizes closed seam endpoints -> seam points keep Optional.empty(), interior keeps true
        final List<AnimationKeyframe> unclosed = List.of(
                AnimationKeyframe.scalar(
                        0, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true)),
                AnimationKeyframe.scalar(
                        15, 1.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true)),
                AnimationKeyframe.scalar(
                        30, 0.5, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true)));
        final AnimationCyclicPhaseOffsetPlan autoClosePlan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        0,
                        60,
                        0,
                        30,
                        5,
                        0,
                        AnimationLoopUnclosedPolicy.AUTO_CLOSE,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, unclosed))));
        assertTrue(autoClosePlan.isValid(), "Expected valid auto-close plan: " + autoClosePlan.issues());
        final List<AnimationKeyframe> autoCloseResult =
                autoClosePlan.attributePlans().get(0).resultingKeyframes();
        assertEquals(Optional.empty(), keyAt(autoCloseResult, 0).forceFixSmoothHandle());
        assertEquals(Optional.empty(), keyAt(autoCloseResult, 5).forceFixSmoothHandle());
        assertEquals(Optional.of(true), keyAt(autoCloseResult, 20).forceFixSmoothHandle());
        assertEquals(Optional.empty(), keyAt(autoCloseResult, 30).forceFixSmoothHandle());
    }

    private static AnimationKeyframe keyAt(final List<AnimationKeyframe> keys, final int frame) {
        return keys.stream()
                .filter(k -> k.frame() == frame)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing keyframe at frame " + frame));
    }

    private static void assertDenseEquivalence(
            final List<AnimationKeyframe> original,
            final int loopStart,
            final int loopEnd,
            final int offset,
            final boolean expectTangentContinuity) {
        final int period = loopEnd - loopStart;
        final AnimationCyclicPhaseOffsetPlan plan =
                AnimationCurveTools.planCyclicPhaseOffset(new AnimationCyclicPhaseOffsetPlanRequest(
                        loopStart,
                        period * 2,
                        loopStart,
                        loopEnd,
                        offset,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START,
                        List.of(target("t1", "a1", AnimationAttributeKind.FLOAT, true, true, original))));
        assertTrue(plan.isValid(), "Plan should be valid: " + plan.issues());
        final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap =
                plan.attributePlans().get(0);
        assertTrue(ap.afterContinuity().orElseThrow().valueContinuous());
        if (expectTangentContinuity) {
            assertTrue(ap.afterContinuity().orElseThrow().tangentContinuous());
        }
        for (int step = 0; step <= 100; step++) {
            final double f = loopStart + (period * step) / 100.0;
            final double shifted = AnimationCurveTools.evaluateScalarTrack(ap.resultingKeyframes(), f);
            double origF = f - offset;
            origF = loopStart + ((((origF - loopStart) % period) + period) % period);
            final double expected = AnimationCurveTools.evaluateScalarTrack(original, origF);
            assertEquals(expected, shifted, SAMPLE_TOLERANCE, "Mismatch at f=" + f);
        }
    }

    private static AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute target(
            final String trackGuid,
            final String attrGuid,
            final AnimationAttributeKind kind,
            final boolean trackEditable,
            final boolean attrEditable,
            final List<AnimationKeyframe> keys) {
        return new AnimationCyclicPhaseOffsetPlanRequest.PhaseOffsetTargetAttribute(
                trackGuid, -10, 80, trackEditable, attrGuid, kind, attrEditable, keys);
    }
}
