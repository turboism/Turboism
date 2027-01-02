package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.FakeAttr;
import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.FakeCurveType;
import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.FakeHost;
import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.core;
import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.projectedAttr;
import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.projectedTrack;
import static dev.turboism.adapter.cubism.editor.timeline.EditorTimelineRetimeAndPasteTest.scene;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ProjectedScene#planCyclicPhaseOffset(AnimationCyclicPhaseOffsetRequest)} and
 * {@link ProjectedScene#applyCyclicPhaseOffset(AnimationCyclicPhaseOffsetRequest)} atomic
 * single-Undo execution, multi-attribute cascade offsets, Bezier handle preservation,
 * {@code mutableSequenceForceUpdate} notifications, and fail-fast preflight rejection.
 */
class EditorTimelineLoopPhaseOffsetTest {

    @Test
    void applyCyclicPhaseOffsetCommitsMultiAttributeCascadeInSingleUndoTransaction() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr hairFront = host.createAttr("attr-hair-front", host.track1, true, true, true, -30.0, 30.0);
        populateSmoothLoop(hairFront);
        hairFront.setValueAuto(90, 7.5); // outside loop [0, 60] — must remain untouched

        final FakeAttr hairSide = host.createAttr("attr-hair-side", host.track1, true, true, true, -30.0, 30.0);
        populateSmoothLoop(hairSide);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(projectedTrack(
                        core,
                        host,
                        host.track1,
                        "track-1",
                        List.of(
                                projectedAttr(
                                        core,
                                        host,
                                        hairFront,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamHairFront")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true),
                                projectedAttr(
                                        core,
                                        host,
                                        hairSide,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamHairSide")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true)))));

        final List<AnimationKeyframe> originalFrontKeys = readFakeKeyframes(hairFront);

        final AnimationCyclicPhaseOffsetRequest request = new AnimationCyclicPhaseOffsetRequest(
                0,
                60,
                List.of("attr-hair-front", "attr-hair-side"),
                10,
                5,
                AnimationLoopUnclosedPolicy.FAIL,
                AnimationCurveTools.LoopAnchor.MATCH_START);

        final AnimationCyclicPhaseOffsetPlan plan = scene.planCyclicPhaseOffset(request);
        assertTrue(plan.isValid(), "Expected valid phase offset plan, issues=" + plan.issues());
        assertEquals(2, plan.attributePlans().size());
        assertEquals(10, plan.attributePlans().get(0).appliedOffsetFrames());
        assertEquals(15, plan.attributePlans().get(1).appliedOffsetFrames());
        assertTrue(host.events.isEmpty(), "Planning must not open ACEditMode");

        final AnimationCyclicPhaseOffsetResult result = scene.applyCyclicPhaseOffset(request);
        assertEquals(0, result.loopStartFrame());
        assertEquals(60, result.loopEndFrame());
        assertEquals(10, result.basePhaseOffsetFrames());
        assertEquals(5, result.cascadeStepFrames());
        assertEquals(2, result.affectedAttributes());
        assertTrue(result.movedKeyframes() > 0);
        assertEquals(2, result.attributeSummaries().size());
        assertTrue(result.attributeSummaries()
                .get(0)
                .afterContinuity()
                .orElseThrow()
                .valueContinuous());
        assertTrue(result.attributeSummaries()
                .get(0)
                .afterContinuity()
                .orElseThrow()
                .tangentContinuous());
        assertTrue(result.attributeSummaries()
                .get(1)
                .afterContinuity()
                .orElseThrow()
                .valueContinuous());
        assertTrue(result.attributeSummaries()
                .get(1)
                .afterContinuity()
                .orElseThrow()
                .tangentContinuous());

        // Single ACEditMode begin/end(false)
        assertEquals(1, host.events.stream().filter(e -> e.startsWith("begin:")).count());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());
        assertFalse(host.events.contains("groupUndo.undo"));
        assertTrue(hairFront.sequence.forceUpdateCalls >= 1);
        assertTrue(hairSide.sequence.forceUpdateCalls >= 1);

        // Outer keyframe at frame 90 preserved verbatim
        assertEquals(7.5, hairFront.scalarValues.get(90));
        // Loop boundaries closed at 0 and 60
        assertTrue(hairFront.scalarValues.containsKey(0));
        assertTrue(hairFront.scalarValues.containsKey(60));
        assertEquals(hairFront.scalarValues.get(0), hairFront.scalarValues.get(60), 1e-4);

        // Verify curve evaluation after native write matches shifted original curve
        final List<AnimationKeyframe> updatedFrontKeys = readFakeKeyframes(hairFront);
        for (int frame = 0; frame <= 60; frame += 5) {
            final int srcFrame = Math.floorMod(frame - 10, 60);
            final double expected = AnimationCurveTools.evaluateScalarTrack(originalFrontKeys, srcFrame);
            final double actual = AnimationCurveTools.evaluateScalarTrack(updatedFrontKeys, frame);
            assertEquals(expected, actual, 1e-2, "Mismatch at frame " + frame);
        }
    }

    @Test
    void applyCyclicPhaseOffsetFailsFastBeforeEditModeOnUnclosedOrReadOnlyAttribute() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr unclosed = host.createAttr("attr-unclosed", host.track1, true, true, true, -30.0, 30.0);
        unclosed.setValueAuto(0, 0.0);
        unclosed.setValueAuto(30, 10.0);
        unclosed.setValueAuto(60, 5.0); // unclosed: 0.0 != 5.0

        final FakeAttr locked = host.createAttr("attr-locked", host.track1, true, false, true, -30.0, 30.0);
        populateSmoothLoop(locked);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(projectedTrack(
                        core,
                        host,
                        host.track1,
                        "track-1",
                        List.of(
                                projectedAttr(
                                        core,
                                        host,
                                        unclosed,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamHairFront")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true),
                                projectedAttr(
                                        core,
                                        host,
                                        locked,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamHairSide")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        false)))));

        final AnimationCyclicPhaseOffsetRequest request = new AnimationCyclicPhaseOffsetRequest(
                0,
                60,
                List.of("attr-unclosed", "attr-locked"),
                12,
                0,
                AnimationLoopUnclosedPolicy.FAIL,
                AnimationCurveTools.LoopAnchor.MATCH_START);

        final AnimationTimelineEditException ex =
                assertThrows(AnimationTimelineEditException.class, () -> scene.applyCyclicPhaseOffset(request));
        assertTrue(ex.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.LOOP_NOT_CLOSED));
        assertTrue(ex.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.ATTRIBUTE_LOCKED));
        assertTrue(host.events.isEmpty(), "ACEditMode must not begin on preflight failure: " + host.events);
        assertEquals(Set.of(0, 30, 60), unclosed.scalarValues.keySet());
    }

    @Test
    void applyCyclicPhaseOffsetAutoClosePolicyClosesLoopAndCommits() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr unclosed = host.createAttr("attr-unclosed", host.track1, true, true, true, -30.0, 30.0);
        unclosed.setValueAuto(0, 2.0);
        unclosed.setValueAuto(30, 12.0);
        unclosed.setValueAuto(60, 8.0);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(projectedTrack(
                        core,
                        host,
                        host.track1,
                        "track-1",
                        List.of(projectedAttr(
                                core,
                                host,
                                unclosed,
                                host.track1,
                                Optional.of(new ParameterId("ParamHairFront")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final AnimationCyclicPhaseOffsetRequest request = new AnimationCyclicPhaseOffsetRequest(
                0,
                60,
                List.of("attr-unclosed"),
                15,
                0,
                AnimationLoopUnclosedPolicy.AUTO_CLOSE,
                AnimationCurveTools.LoopAnchor.MATCH_START);

        final AnimationCyclicPhaseOffsetResult result = scene.applyCyclicPhaseOffset(request);
        assertEquals(1, result.affectedAttributes());
        assertEquals(1, host.events.stream().filter(e -> e.startsWith("begin:")).count());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());
        assertTrue(result.attributeSummaries()
                .get(0)
                .afterContinuity()
                .orElseThrow()
                .valueContinuous());
        assertEquals(unclosed.scalarValues.get(0), unclosed.scalarValues.get(60), 1e-4);
    }

    @Test
    void applyCyclicPhaseOffsetPreservesForceFixSmoothHandleOnOuterAndInteriorKeysWithoutLockingSplitBoundaries() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr = host.createAttr("attr-loop-lock", host.track1, true, true, true, -30.0, 30.0);
        attr.setValueAuto(0, 0.0);
        attr.setValueAuto(20, 10.0);
        attr.setValueAuto(60, 0.0);
        attr.setValueAuto(90, 5.0);
        attr.sequence.point(0).setForceFixSmoothHandle(true);
        attr.sequence.point(20).setForceFixSmoothHandle(true);
        attr.sequence.point(60).setForceFixSmoothHandle(false);
        attr.sequence.point(90).setForceFixSmoothHandle(true);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(projectedTrack(
                        core,
                        host,
                        host.track1,
                        "track-1",
                        List.of(projectedAttr(
                                core,
                                host,
                                attr,
                                host.track1,
                                Optional.of(new ParameterId("ParamHairFront")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final AnimationCyclicPhaseOffsetResult result =
                scene.applyCyclicPhaseOffset(new AnimationCyclicPhaseOffsetRequest(
                        0,
                        60,
                        List.of("attr-loop-lock"),
                        10,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START));
        assertEquals(1, result.affectedAttributes());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());

        // Shifted original keys (0 -> 10, 20 -> 30) and outer key (90) preserve forceFixSmoothHandle=true
        assertTrue(attr.sequence.point(10).forceFixSmoothHandle());
        assertTrue(attr.sequence.point(30).forceFixSmoothHandle());
        assertTrue(attr.sequence.point(90).forceFixSmoothHandle());
        // Newly split boundary keyframes at 0 and 60 are not falsely locked
        assertFalse(attr.sequence.point(0).forceFixSmoothHandle());
        assertFalse(attr.sequence.point(60).forceFixSmoothHandle());
    }

    @Test
    void applyCyclicPhaseOffsetRollsBackWhenForceFixSmoothHandleVerificationFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr = host.createAttr("attr-loop-lock-fail", host.track1, true, true, true, -30.0, 30.0);
        attr.setValueAuto(0, 0.0);
        attr.setValueAuto(20, 10.0);
        attr.setValueAuto(60, 0.0);
        attr.sequence.point(20).setForceFixSmoothHandle(true);
        attr.sequence.ignoreForceFixSmoothHandleWrites = true;

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(projectedTrack(
                        core,
                        host,
                        host.track1,
                        "track-1",
                        List.of(projectedAttr(
                                core,
                                host,
                                attr,
                                host.track1,
                                Optional.of(new ParameterId("ParamHairFront")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> scene.applyCyclicPhaseOffset(new AnimationCyclicPhaseOffsetRequest(
                        0,
                        60,
                        List.of("attr-loop-lock-fail"),
                        10,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START)));
        assertTrue(ex.getMessage().contains("postcondition failed"));
        assertTrue(host.events.contains("end:true"));
        assertFalse(host.events.contains("end:false"));
    }

    private static void populateSmoothLoop(final FakeAttr attr) {
        attr.setValueAuto(0, 0.0);
        attr.setValueAuto(30, 20.0);
        attr.setValueAuto(60, 0.0);
        attr.sequence.setCurveType(0, FakeCurveType.BEZIER);
        attr.sequence.setCurveType(30, FakeCurveType.BEZIER);
        attr.sequence.setCurveType(60, FakeCurveType.LINEAR);

        // Symmetric C1 loop: zero slope at 0, 30, 60
        attr.sequence.point(0).next.setPos(10.0f);
        attr.sequence.point(0).next.setValue(0.0);
        attr.sequence.point(30).prev.setPos(20.0f);
        attr.sequence.point(30).prev.setValue(20.0);
        attr.sequence.point(30).next.setPos(40.0f);
        attr.sequence.point(30).next.setValue(20.0);
        attr.sequence.point(60).prev.setPos(50.0f);
        attr.sequence.point(60).prev.setValue(0.0);
    }

    private static List<AnimationKeyframe> readFakeKeyframes(final FakeAttr attr) {
        final List<AnimationKeyframe> keys = new java.util.ArrayList<>();
        for (final var entry : attr.scalarValues.entrySet()) {
            final int frame = entry.getKey();
            final double val = entry.getValue();
            final dev.turboism.sdk.cubism.model.AnimationCurveType ct =
                    dev.turboism.sdk.cubism.model.AnimationCurveType.valueOf(
                            attr.sequence.curveType(frame).name());
            final var pt = attr.sequence.point(frame);
            final Optional<dev.turboism.sdk.cubism.model.AnimationBezierHandle> inH = pt != null && pt.prev.pos != 0.0f
                    ? Optional.of(new dev.turboism.sdk.cubism.model.AnimationBezierHandle(
                            pt.prev.pos, pt.prev.value, pt.prev.corner))
                    : Optional.empty();
            final Optional<dev.turboism.sdk.cubism.model.AnimationBezierHandle> outH = pt != null && pt.next.pos != 0.0f
                    ? Optional.of(new dev.turboism.sdk.cubism.model.AnimationBezierHandle(
                            pt.next.pos, pt.next.value, pt.next.corner))
                    : Optional.empty();
            keys.add(AnimationKeyframe.scalar(frame, val, ct, inH, outH));
        }
        return keys;
    }
}
