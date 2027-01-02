package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

/** Pure deterministic planner tests for selection retime and Bezier-segment offset paste. */
class AnimationSelectionRetimeAndPasteTest {

    @Test
    void planSelectionRetimeScalesKeyframesMarkersAndUserDataAroundEarliestAndLatest() {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(
                10,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(13.0f, 0.25, false)));
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(
                20,
                1.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(17.0f, 0.75, false)),
                Optional.empty());
        final AnimationKeyframe k2 =
                AnimationKeyframe.scalar(50, 0.5, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty());

        final AnimationSelectionRetimePlanRequest.AttributeInput attrInput =
                new AnimationSelectionRetimePlanRequest.AttributeInput(
                        "attr-1", AnimationAttributeKind.FLOAT, true, List.of(k0, k1, k2), List.of(10, 20), Map.of());
        final AnimationSelectionRetimePlanRequest.TrackInput trackInput =
                new AnimationSelectionRetimePlanRequest.TrackInput(
                        "track-1", 0, 100, true, List.of(attrInput), Map.of(15, "footstep", 60, "end"), List.of(15));

        final AnimationSelectionRetimePlan earliestPlan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        false,
                        Map.of(12, "beat1", 80, "outro"),
                        List.of(12),
                        List.of(trackInput),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0));
        assertTrue(earliestPlan.isValid(), () -> "Unexpected issues: " + earliestPlan.issues());
        assertEquals(10, earliestPlan.anchorFrame());
        assertEquals(1, earliestPlan.attributePlans().size());
        final AnimationSelectionRetimePlan.AttributePlan ap =
                earliestPlan.attributePlans().get(0);
        // k0 stays at 10, k1 moves 10 + (20-10)*2 = 30, unselected k2 stays at 50
        assertEquals(
                List.of(10, 30, 50),
                ap.resultingKeyframes().stream().map(AnimationKeyframe::frame).toList());
        // Free Bezier outHandle scales from 13 -> 10 + (13-10)*2 = 16
        assertEquals(
                16.0f, ap.resultingKeyframes().get(0).outHandle().orElseThrow().frame(), 1e-4f);
        // Free Bezier inHandle scales from 17 -> 10 + (17-10)*2 = 24
        assertEquals(
                24.0f, ap.resultingKeyframes().get(1).inHandle().orElseThrow().frame(), 1e-4f);
        // Marker 12 -> 10 + (12-10)*2 = 14
        assertEquals(1, earliestPlan.markerMoves().size());
        assertEquals(14, earliestPlan.markerMoves().get(0).targetFrame());
        // User data 15 -> 10 + (15-10)*2 = 20
        assertEquals(1, earliestPlan.userDataEventMoves().size());
        assertEquals(20, earliestPlan.userDataEventMoves().get(0).targetFrame());

        // LATEST anchor: max selected frame across keys/markers/events is 20
        final AnimationSelectionRetimePlan latestPlan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        false,
                        Map.of(12, "beat1"),
                        List.of(12),
                        List.of(trackInput),
                        AnimationRetimeAnchor.LATEST,
                        0.5));
        assertTrue(latestPlan.isValid(), () -> "Unexpected issues: " + latestPlan.issues());
        assertEquals(20, latestPlan.anchorFrame());
        // k0: 20 + (10-20)*0.5 = 15, k1 stays at 20, k2 stays at 50
        assertEquals(
                List.of(15, 20, 50),
                latestPlan.attributePlans().get(0).resultingKeyframes().stream()
                        .map(AnimationKeyframe::frame)
                        .toList());
        // Marker 12 -> 20 + (12-20)*0.5 = 16
        assertEquals(16, latestPlan.markerMoves().get(0).targetFrame());
    }

    @Test
    void planSelectionRetimeRecomputesEasingPresetAndRestrictedThirds() {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(
                0,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(2.0f, 0.1, false)));
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(
                10,
                1.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(8.0f, 0.9, false)),
                Optional.empty());

        // Preset recomputation
        final AnimationSelectionRetimePlan presetPlan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        false,
                        Map.of(),
                        List.of(),
                        List.of(new AnimationSelectionRetimePlanRequest.TrackInput(
                                "track-1",
                                0,
                                100,
                                true,
                                List.of(new AnimationSelectionRetimePlanRequest.AttributeInput(
                                        "attr-1",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        List.of(k0, k1),
                                        List.of(0, 10),
                                        Map.of(0, AnimationEasingPreset.CUBIC_IN_OUT))),
                                Map.of(),
                                List.of())),
                        AnimationRetimeAnchor.EARLIEST,
                        3.0));
        assertTrue(presetPlan.isValid());
        final List<AnimationKeyframe> presetKeys =
                presetPlan.attributePlans().get(0).resultingKeyframes();
        assertEquals(30, presetKeys.get(1).frame());
        final AnimationBezierHandlePair expectedPair = AnimationEasingPreset.CUBIC_IN_OUT.mapHandles(0, 0.0, 30, 1.0);
        assertEquals(
                expectedPair.outHandle().frame(),
                presetKeys.get(0).outHandle().orElseThrow().frame(),
                1e-4f);
        assertEquals(
                expectedPair.inHandle().frame(),
                presetKeys.get(1).inHandle().orElseThrow().frame(),
                1e-4f);

        // Restricted thirds mode (bezierRestricted = true)
        final AnimationSelectionRetimePlan restrictedPlan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        true,
                        Map.of(),
                        List.of(),
                        List.of(new AnimationSelectionRetimePlanRequest.TrackInput(
                                "track-1",
                                0,
                                100,
                                true,
                                List.of(new AnimationSelectionRetimePlanRequest.AttributeInput(
                                        "attr-1",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        List.of(k0, k1),
                                        List.of(0, 10),
                                        Map.of())),
                                Map.of(),
                                List.of())),
                        AnimationRetimeAnchor.EARLIEST,
                        3.0));
        assertTrue(restrictedPlan.isValid());
        final List<AnimationKeyframe> restrictedKeys =
                restrictedPlan.attributePlans().get(0).resultingKeyframes();
        assertEquals(10.0f, restrictedKeys.get(0).outHandle().orElseThrow().frame(), 1e-3f);
        assertEquals(20.0f, restrictedKeys.get(1).inHandle().orElseThrow().frame(), 1e-3f);
    }

    @Test
    void planSelectionRetimeRejectsCollisionsBoundsAndLocksWithoutSilentCollapse() {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(0, 0.0);
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(1, 0.5);
        final AnimationKeyframe k2 = AnimationKeyframe.scalar(10, 1.0);

        // 1. Two selected keys collapsing to same frame (0 and 1 scaled by 0.2 -> both round to 0)
        final AnimationSelectionRetimePlan collapsePlan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        false,
                        Map.of(),
                        List.of(),
                        List.of(new AnimationSelectionRetimePlanRequest.TrackInput(
                                "track-1",
                                0,
                                100,
                                true,
                                List.of(new AnimationSelectionRetimePlanRequest.AttributeInput(
                                        "attr-1",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        List.of(k0, k1, k2),
                                        List.of(0, 1),
                                        Map.of())),
                                Map.of(),
                                List.of())),
                        AnimationRetimeAnchor.EARLIEST,
                        0.2));
        assertFalse(collapsePlan.isValid());
        assertTrue(collapsePlan.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION));

        // 2. Selected key colliding with unselected key at frame 10 (5 scaled by 2.0 -> 10)
        final AnimationKeyframe kMid = AnimationKeyframe.scalar(5, 0.5);
        final AnimationSelectionRetimePlan unselectedCollision =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        false,
                        Map.of(),
                        List.of(),
                        List.of(new AnimationSelectionRetimePlanRequest.TrackInput(
                                "track-1",
                                0,
                                100,
                                true,
                                List.of(new AnimationSelectionRetimePlanRequest.AttributeInput(
                                        "attr-1",
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        List.of(k0, kMid, k2),
                                        List.of(0, 5),
                                        Map.of())),
                                Map.of(),
                                List.of())),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0));
        assertFalse(unselectedCollision.isValid());
        assertTrue(unselectedCollision.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION));

        // 3. Locked marker + out-of-bounds target frame
        final AnimationSelectionRetimePlan lockedAndOob =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        20,
                        true,
                        false,
                        Map.of(5, "m1"),
                        List.of(5),
                        List.of(new AnimationSelectionRetimePlanRequest.TrackInput(
                                "track-1",
                                0,
                                20,
                                false,
                                List.of(new AnimationSelectionRetimePlanRequest.AttributeInput(
                                        "attr-1",
                                        AnimationAttributeKind.FLOAT,
                                        false,
                                        List.of(k0, k2),
                                        List.of(0, 10),
                                        Map.of())),
                                Map.of(),
                                List.of())),
                        AnimationRetimeAnchor.EARLIEST,
                        3.0));
        assertFalse(lockedAndOob.isValid());
        assertTrue(lockedAndOob.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.MARKER_LOCKED));
        assertTrue(lockedAndOob.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.TRACK_LOCKED));
        assertTrue(lockedAndOob.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_LOCKED));
        assertTrue(lockedAndOob.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS));
    }

    @Test
    void planBezierKeyPasteTranslatesHandlesRecomputesPresetsAndEnforcesRangesAndPolicies() {
        final AnimationKeyframe existing0 = AnimationKeyframe.scalar(0, 0.0);
        final AnimationBezierKeyPastePlanRequest.TargetAttribute existingTarget =
                new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                        "track-1",
                        Optional.of("attr-1"),
                        Optional.of(new ParameterId("ParamAngleX")),
                        AnimationAttributeKind.FLOAT,
                        0,
                        100,
                        true,
                        true,
                        true,
                        true,
                        true,
                        OptionalDouble.of(-30.0),
                        OptionalDouble.of(30.0),
                        List.of(existing0));

        final AnimationBezierKeyPastePlanRequest.TargetAttribute missingDefinedTarget =
                new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                        "track-1",
                        Optional.empty(),
                        Optional.of(new ParameterId("ParamAngleY")),
                        AnimationAttributeKind.FLOAT,
                        0,
                        100,
                        true,
                        true,
                        false,
                        false,
                        true,
                        OptionalDouble.of(-30.0),
                        OptionalDouble.of(30.0),
                        List.of());

        final AnimationBezierKeyPastePlanRequest.TargetAttribute undefinedTarget =
                new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                        "track-1",
                        Optional.empty(),
                        Optional.of(new ParameterId("ParamDoesNotExist")),
                        AnimationAttributeKind.FLOAT,
                        0,
                        100,
                        true,
                        true,
                        false,
                        false,
                        false,
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        List.of());

        final AnimationPasteKeyEntry e1 = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-1"),
                Optional.empty(),
                5,
                OptionalDouble.of(10.0),
                Optional.empty(),
                Optional.of(AnimationIncomingSegment.preset(AnimationEasingPreset.QUAD_IN_OUT)),
                Optional.of(AnimationCurveType.BEZIER),
                Optional.empty(),
                Optional.empty());
        final AnimationPasteKeyEntry e2 = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-1"),
                Optional.empty(),
                15,
                OptionalDouble.of(20.0),
                Optional.empty(),
                Optional.of(AnimationIncomingSegment.freeBezier(
                        new AnimationBezierHandle(8.0f, 12.0, false), new AnimationBezierHandle(12.0f, 18.0, false))),
                Optional.of(AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.empty());
        final AnimationPasteKeyEntry eCreate = new AnimationPasteKeyEntry(
                "track-1",
                Optional.empty(),
                Optional.of(new ParameterId("ParamAngleY")),
                5,
                OptionalDouble.of(5.0),
                Optional.empty(),
                Optional.empty(),
                Optional.of(AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.empty());
        final AnimationPasteKeyEntry eUndefined = new AnimationPasteKeyEntry(
                "track-1",
                Optional.empty(),
                Optional.of(new ParameterId("ParamDoesNotExist")),
                5,
                OptionalDouble.of(1.0),
                Optional.empty(),
                Optional.empty(),
                Optional.of(AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.empty());

        // With SKIP_UNDEFINED_PARAMETER: creates ParamAngleY, skips ParamDoesNotExist, translates handles by +10
        final AnimationBezierKeyPastePlan skipPlan =
                AnimationCurveTools.planBezierKeyPaste(new AnimationBezierKeyPastePlanRequest(
                        0,
                        100,
                        false,
                        10,
                        false,
                        AnimationPasteMissingParameterPolicy.SKIP_UNDEFINED_PARAMETER,
                        List.of(existingTarget, missingDefinedTarget, undefinedTarget),
                        List.of(e1, e2, eCreate, eUndefined)));
        assertTrue(skipPlan.isValid(), () -> "Unexpected issues: " + skipPlan.issues());
        assertEquals(2, skipPlan.attributePlans().size());
        assertEquals(1, skipPlan.createdAttributes());
        assertEquals(1, skipPlan.unmatchedParameters().size());
        assertEquals(
                "ParamDoesNotExist",
                skipPlan.unmatchedParameters().get(0).parameterId().value());

        final AnimationBezierKeyPastePlan.AttributePastePlan attr1Plan =
                skipPlan.attributePlans().get(0);
        // e1 at 15, e2 at 25; free handles translated by +10 -> 18.0 and 22.0
        assertEquals(15, attr1Plan.keyframesToWrite().get(0).frame());
        assertEquals(25, attr1Plan.keyframesToWrite().get(1).frame());
        assertEquals(
                18.0f,
                attr1Plan.keyframesToWrite().get(0).outHandle().orElseThrow().frame(),
                1e-4f);
        assertEquals(
                22.0f,
                attr1Plan.keyframesToWrite().get(1).inHandle().orElseThrow().frame(),
                1e-4f);
        // Adjacent update on existing frame 0 from QUAD_IN_OUT preset into frame 15
        assertEquals(1, attr1Plan.adjacentHandleUpdates().size());
        assertEquals(0, attr1Plan.adjacentHandleUpdates().get(0).frame());

        // Out-of-range scalar value (> 30.0) rejected
        final AnimationPasteKeyEntry eOutOfRange = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-1"),
                Optional.empty(),
                5,
                OptionalDouble.of(99.0),
                Optional.empty(),
                Optional.empty(),
                Optional.of(AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.empty());
        final AnimationBezierKeyPastePlan rangePlan =
                AnimationCurveTools.planBezierKeyPaste(new AnimationBezierKeyPastePlanRequest(
                        0,
                        100,
                        false,
                        10,
                        false,
                        AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE,
                        List.of(existingTarget),
                        List.of(eOutOfRange)));
        assertFalse(rangePlan.isValid());
        assertTrue(rangePlan.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.VALUE_OUT_OF_RANGE));
    }

    @Test
    void planSelectionRetimePreservesPointCornerAndForceFixSmoothHandleIncludingNoHandleKeys() {
        final AnimationKeyframe p0 = AnimationKeyframe.point(10, 1.0f, 2.0f, true);
        final AnimationKeyframe p1 = AnimationKeyframe.point(20, 3.0f, 4.0f, false);
        final AnimationKeyframe p2 = AnimationKeyframe.point(40, 5.0f, 6.0f);

        final AnimationKeyframe f0 = AnimationKeyframe.scalar(
                10, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty(), Optional.of(true));
        final AnimationKeyframe f1 = AnimationKeyframe.scalar(
                20,
                1.0,
                AnimationCurveType.BEZIER,
                Optional.of(new AnimationBezierHandle(17.0f, 0.8, false)),
                Optional.empty(),
                Optional.of(false));

        final AnimationSelectionRetimePlan plan =
                AnimationCurveTools.planSelectionRetime(new AnimationSelectionRetimePlanRequest(
                        0,
                        100,
                        false,
                        false,
                        Map.of(),
                        List.of(),
                        List.of(new AnimationSelectionRetimePlanRequest.TrackInput(
                                "track-1",
                                0,
                                100,
                                true,
                                List.of(
                                        new AnimationSelectionRetimePlanRequest.AttributeInput(
                                                "attr-pt",
                                                AnimationAttributeKind.POINT,
                                                true,
                                                List.of(p0, p1, p2),
                                                List.of(10, 20),
                                                Map.of()),
                                        new AnimationSelectionRetimePlanRequest.AttributeInput(
                                                "attr-f",
                                                AnimationAttributeKind.FLOAT,
                                                true,
                                                List.of(f0, f1),
                                                List.of(10, 20),
                                                Map.of())),
                                Map.of(),
                                List.of())),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0));

        assertTrue(plan.isValid(), () -> "Unexpected issues: " + plan.issues());
        final List<AnimationKeyframe> ptKeys = plan.attributePlans().get(0).resultingKeyframes();
        assertEquals(
                List.of(10, 30, 40),
                ptKeys.stream().map(AnimationKeyframe::frame).toList());
        assertEquals(Optional.of(true), ptKeys.get(0).pointCorner());
        assertEquals(Optional.of(false), ptKeys.get(1).pointCorner());
        assertEquals(Optional.empty(), ptKeys.get(2).pointCorner());

        final List<AnimationKeyframe> floatKeys = plan.attributePlans().get(1).resultingKeyframes();
        assertEquals(
                List.of(10, 30),
                floatKeys.stream().map(AnimationKeyframe::frame).toList());
        assertEquals(Optional.of(true), floatKeys.get(0).forceFixSmoothHandle());
        assertTrue(floatKeys.get(0).inHandle().isEmpty());
        assertTrue(floatKeys.get(0).outHandle().isEmpty());
        assertEquals(Optional.of(false), floatKeys.get(1).forceFixSmoothHandle());
    }

    @Test
    void planBezierKeyPastePreservesPointCornerForceFixSmoothHandleAnd10ArgCompat() {
        final AnimationBezierKeyPastePlanRequest.TargetAttribute pointTarget =
                new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                        "track-1",
                        Optional.of("attr-pt"),
                        Optional.empty(),
                        AnimationAttributeKind.POINT,
                        0,
                        100,
                        true,
                        true,
                        true,
                        true,
                        false,
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        List.of(AnimationKeyframe.point(0, 0.0f, 0.0f, false)));
        final AnimationBezierKeyPastePlanRequest.TargetAttribute floatTarget =
                new AnimationBezierKeyPastePlanRequest.TargetAttribute(
                        "track-1",
                        Optional.of("attr-f"),
                        Optional.empty(),
                        AnimationAttributeKind.FLOAT,
                        0,
                        100,
                        true,
                        true,
                        true,
                        true,
                        true,
                        OptionalDouble.of(-30.0),
                        OptionalDouble.of(30.0),
                        List.of());

        final AnimationPasteKeyEntry ptSharp = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-pt"),
                Optional.empty(),
                5,
                OptionalDouble.empty(),
                Optional.of(new Point2(12.5f, -4.0f)),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(true));
        // Backward-compatible 10-argument constructor defaults pointCorner to Optional.empty()
        final AnimationPasteKeyEntry ptCompat = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-pt"),
                Optional.empty(),
                15,
                OptionalDouble.empty(),
                Optional.of(new Point2(20.0f, 8.0f)),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
        assertEquals(Optional.empty(), ptCompat.pointCorner());

        final AnimationPasteKeyEntry floatNoHandleLocked = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-f"),
                Optional.empty(),
                5,
                OptionalDouble.of(4.0),
                Optional.empty(),
                Optional.empty(),
                Optional.of(AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.of(true));

        final AnimationBezierKeyPastePlan plan =
                AnimationCurveTools.planBezierKeyPaste(new AnimationBezierKeyPastePlanRequest(
                        0,
                        100,
                        false,
                        10,
                        false,
                        AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE,
                        List.of(pointTarget, floatTarget),
                        List.of(ptSharp, ptCompat, floatNoHandleLocked)));
        assertTrue(plan.isValid(), () -> "Unexpected issues: " + plan.issues());
        assertEquals(2, plan.attributePlans().size());

        final List<AnimationKeyframe> pastedPoints =
                plan.attributePlans().get(0).keyframesToWrite();
        assertEquals(2, pastedPoints.size());
        assertEquals(15, pastedPoints.get(0).frame());
        assertEquals(Optional.of(true), pastedPoints.get(0).pointCorner());
        assertEquals(25, pastedPoints.get(1).frame());
        assertEquals(Optional.empty(), pastedPoints.get(1).pointCorner());

        final List<AnimationKeyframe> pastedFloats =
                plan.attributePlans().get(1).keyframesToWrite();
        assertEquals(1, pastedFloats.size());
        assertEquals(15, pastedFloats.get(0).frame());
        assertEquals(Optional.of(true), pastedFloats.get(0).forceFixSmoothHandle());
        assertTrue(pastedFloats.get(0).inHandle().isEmpty());
        assertTrue(pastedFloats.get(0).outHandle().isEmpty());
    }
}
