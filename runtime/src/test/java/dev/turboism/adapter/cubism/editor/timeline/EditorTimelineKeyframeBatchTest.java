package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationIntervalCapabilities;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTemplateRow;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ProjectedScene#applyKeyframeBatch(List)} atomic multi-track
 * execution, single-Undo grouping, fail-fast preflight validation, rollback on postcondition mismatch,
 * and {@link ProjectedAttribute#intervalCapabilities()}.
 */
class EditorTimelineKeyframeBatchTest {

    @Test
    void applyKeyframeBatchCommitsAcrossMultipleTracksInSingleUndoTransaction() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr1 = host.createAttr("attr-f1", host.track1, true, true);
        final FakeAttr floatAttr2 = host.createAttr("attr-f2", host.track2, true, true);
        final FakeAttr pointAttr = host.createAttr("attr-pt", host.track2, true, false);
        // Pre-seed frame 50 on attr-f1 to verify removal in the same batch
        floatAttr1.setValueAuto(50, 9.0);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(
                        stubTrack(
                                "track-1",
                                List.of(projectedAttr(
                                        core,
                                        host,
                                        floatAttr1,
                                        host.track1,
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true))),
                        stubTrack(
                                "track-2",
                                List.of(
                                        projectedAttr(
                                                core,
                                                host,
                                                floatAttr2,
                                                host.track2,
                                                AnimationAttributeKind.FLOAT,
                                                true,
                                                true),
                                        projectedAttr(
                                                core,
                                                host,
                                                pointAttr,
                                                host.track2,
                                                AnimationAttributeKind.POINT,
                                                true,
                                                true)))));

        final List<AnimationKeyframeBatchOperation> ops = List.of(
                new AnimationKeyframeBatchOperation.SetScalar(
                        "attr-f1", 0, 0.0, Optional.of(AnimationCurveType.LINEAR)),
                new AnimationKeyframeBatchOperation.SetScalar(
                        "attr-f1", 30, 1.0, Optional.of(AnimationCurveType.LINEAR)),
                new AnimationKeyframeBatchOperation.ApplyEasingPreset(
                        "attr-f1", 0, 30, AnimationEasingPreset.CUBIC_IN_OUT),
                new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-f1", 50),
                new AnimationKeyframeBatchOperation.SetScalar(
                        "attr-f2", 0, 0.0, Optional.of(AnimationCurveType.LINEAR)),
                new AnimationKeyframeBatchOperation.SetScalar(
                        "attr-f2", 9, 9.0, Optional.of(AnimationCurveType.LINEAR)),
                new AnimationKeyframeBatchOperation.ApplyFrameStep("attr-f2", 0, 9, 3),
                new AnimationKeyframeBatchOperation.SetPoint("attr-pt", 12, 1.5f, -2.5f));

        final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(ops);
        assertEquals(8, result.appliedOperations());
        assertEquals(3, result.affectedAttributes());
        assertEquals(10, result.materializedKeyframes()); // 7 single ops + 3 step samples (0, 3, 6)

        // Single ACEditMode begin/end(false) and 3 deduplicated SimpleUndo snapshots (1 per attribute)
        assertEquals(1, host.events.stream().filter(e -> e.startsWith("begin:")).count());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());
        assertEquals(
                3, host.events.stream().filter(e -> e.startsWith("simpleUndo:")).count());
        assertFalse(host.events.contains("groupUndo.undo"));

        // Verify attr-f1: frame 50 removed, 0..30 has CUBIC_IN_OUT BEZIER handles
        assertFalse(floatAttr1.scalarValues.containsKey(50));
        assertEquals(FakeCurveType.BEZIER, floatAttr1.sequence.curveTypes.get(0));
        assertEquals(0.65f * 30.0f, floatAttr1.sequence.points.get(0).next.pos, 1e-4f);
        assertEquals(0.35f * 30.0f, floatAttr1.sequence.points.get(30).prev.pos, 1e-4f);

        // Verify attr-f2: frames 0, 3, 6 materialized as STEP
        assertEquals(FakeCurveType.STEP, floatAttr2.sequence.curveTypes.get(0));
        assertEquals(FakeCurveType.STEP, floatAttr2.sequence.curveTypes.get(3));
        assertEquals(FakeCurveType.STEP, floatAttr2.sequence.curveTypes.get(6));
        assertEquals(3.0, floatAttr2.scalarValues.get(3), 1e-6);
        assertEquals(6.0, floatAttr2.scalarValues.get(6), 1e-6);

        // Verify attr-pt: point value written
        assertEquals(1.5f, pointAttr.pointValues.get(12).x);
        assertEquals(-2.5f, pointAttr.pointValues.get(12).y);
    }

    @Test
    void applyKeyframeBatchFailsFastBeforeEditModeOnReadOnlyOrInvalidRequest() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr readOnlyAttr = host.createAttr("attr-ro", host.track1, false, true);
        final FakeAttr floatAttr = host.createAttr("attr-ok", host.track1, true, true);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(stubTrack(
                        "track-1",
                        List.of(
                                projectedAttr(
                                        core,
                                        host,
                                        readOnlyAttr,
                                        host.track1,
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        false),
                                projectedAttr(
                                        core,
                                        host,
                                        floatAttr,
                                        host.track1,
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true)))));

        // Read-only attribute fails before opening ACEditMode
        assertThrows(
                IllegalStateException.class,
                () -> scene.applyKeyframeBatch(List.of(
                        new AnimationKeyframeBatchOperation.SetScalar("attr-ok", 0, 1.0, Optional.empty()),
                        new AnimationKeyframeBatchOperation.SetScalar("attr-ro", 0, 1.0, Optional.empty()))));
        assertTrue(host.events.isEmpty(), "ACEditMode must not begin on read-only attribute: " + host.events);
        assertTrue(floatAttr.scalarValues.isEmpty(), "No partial writes may occur");

        // Missing attribute fails with NoSuchElementException before ACEditMode
        assertThrows(
                NoSuchElementException.class,
                () -> scene.applyKeyframeBatch(List.of(
                        new AnimationKeyframeBatchOperation.SetScalar("missing-attr", 0, 1.0, Optional.empty()))));
        assertTrue(host.events.isEmpty());

        // Missing endpoint frame for easing preset fails before ACEditMode
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.applyKeyframeBatch(List.of(new AnimationKeyframeBatchOperation.ApplyEasingPreset(
                        "attr-ok", 0, 10, AnimationEasingPreset.EASE))));
        assertTrue(host.events.isEmpty());
    }

    @Test
    void applyKeyframeBatchRollsBackViaGroupUndoWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr = host.createAttr("attr-drop", host.track1, true, true);
        attr.dropWrites = true;

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(stubTrack(
                        "track-1",
                        List.of(projectedAttr(
                                core, host, attr, host.track1, AnimationAttributeKind.FLOAT, true, true)))));

        assertThrows(
                IllegalStateException.class,
                () -> scene.applyKeyframeBatch(
                        List.of(new AnimationKeyframeBatchOperation.SetScalar("attr-drop", 5, 1.0, Optional.empty()))));

        final int groupUndoIdx = host.events.indexOf("groupUndo.undo");
        final int endAbortIdx = host.events.indexOf("end:true");
        assertTrue(
                groupUndoIdx >= 0 && endAbortIdx > groupUndoIdx,
                "Expected groupUndo.undo before end:true, got: " + host.events);
        assertFalse(host.events.contains("updateProject"));
    }

    @Test
    void projectedAttributeIntervalCapabilitiesInspectsMutableSequenceAndKinds() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr mutableFloat = host.createAttr("f-mut", host.track1, true, true);
        final FakeAttr immutableFloat = host.createAttr("f-immut", host.track1, true, false);
        final FakeAttr intAttr = host.createAttr("i-1", host.track1, true, false);
        final FakeAttr lockedFloat = host.createAttr("f-lock", host.track1, false, true);

        final AnimationIntervalCapabilities cMut = projectedAttr(
                        core, host, mutableFloat, host.track1, AnimationAttributeKind.FLOAT, true, true)
                .intervalCapabilities();
        assertTrue(cMut.supportsInterpolation());
        assertTrue(cMut.supportsEasingPreset());
        assertTrue(cMut.supportsFrameStep());
        assertTrue(cMut.supportsHandleTools());
        assertTrue(cMut.readOnlyReason().isEmpty());

        final AnimationIntervalCapabilities cImmut = projectedAttr(
                        core, host, immutableFloat, host.track1, AnimationAttributeKind.FLOAT, true, true)
                .intervalCapabilities();
        assertFalse(cImmut.supportsInterpolation());
        assertTrue(cImmut.readOnlyReason().isPresent());

        final AnimationIntervalCapabilities cInt = projectedAttr(
                        core, host, intAttr, host.track1, AnimationAttributeKind.INTEGER, true, true)
                .intervalCapabilities();
        assertFalse(cInt.supportsEasingPreset());
        assertTrue(cInt.readOnlyReason().isPresent());

        final AnimationIntervalCapabilities cLocked = projectedAttr(
                        core, host, lockedFloat, host.track1, AnimationAttributeKind.FLOAT, true, false)
                .intervalCapabilities();
        assertFalse(cLocked.supportsHandleTools());
        assertTrue(cLocked.readOnlyReason().isPresent());
    }

    @Test
    void applyKeyframeBatchSupportsSetForceFixSmoothHandleWithPreflightValidation() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr = host.createAttr("attr-f", host.track1, true, true);
        final FakeAttr intAttr = host.createAttr("attr-i", host.track1, true, false);
        intAttr.scalarValues.put(0, 1.0);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(stubTrack(
                        "track-1",
                        List.of(
                                projectedAttr(
                                        core, host, floatAttr, host.track1, AnimationAttributeKind.FLOAT, true, true),
                                projectedAttr(
                                        core,
                                        host,
                                        intAttr,
                                        host.track1,
                                        AnimationAttributeKind.INTEGER,
                                        true,
                                        true)))));

        // Missing frame fails preflight before ACEditMode begins
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.applyKeyframeBatch(
                        List.of(new AnimationKeyframeBatchOperation.SetForceFixSmoothHandle("attr-f", 12, true))));
        assertTrue(host.events.isEmpty());

        // Non-FLOAT attribute fails preflight before ACEditMode begins
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.applyKeyframeBatch(
                        List.of(new AnimationKeyframeBatchOperation.SetForceFixSmoothHandle("attr-i", 0, true))));
        assertTrue(host.events.isEmpty());

        // Creating a scalar keyframe then locking its smooth handle in the same batch succeeds in 1 Undo group
        final var result = scene.applyKeyframeBatch(List.of(
                new AnimationKeyframeBatchOperation.SetScalar(
                        "attr-f", 12, 0.5, Optional.of(AnimationCurveType.SMOOTH)),
                new AnimationKeyframeBatchOperation.SetForceFixSmoothHandle("attr-f", 12, true)));
        assertEquals(2, result.appliedOperations());
        assertTrue(floatAttr.sequence.point(12).forceFixSmoothHandle());
        assertTrue(floatAttr.sequence.forceUpdateCalls > 0);
    }

    @Test
    void setPointAndSetPointCornerAndCloseLoopPreserveCornersAtomically() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr pointAttr = host.createAttr("attr-pt", host.track1, true, false);
        pointAttr.setPointAuto(0, 1.0f, 2.0f);
        pointAttr.pointSequence.points.get(0).setCorner(true);
        pointAttr.setPointAuto(60, 10.0f, 20.0f);
        pointAttr.pointSequence.points.get(60).setCorner(false);

        final FakeAttr floatAttr = host.createAttr("attr-f", host.track1, true, true);
        floatAttr.setValueAuto(0, 0.0);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(stubTrack(
                        "track-1",
                        List.of(
                                projectedAttr(
                                        core, host, pointAttr, host.track1, AnimationAttributeKind.POINT, true, true),
                                projectedAttr(
                                        core,
                                        host,
                                        floatAttr,
                                        host.track1,
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true)))));

        // Missing frame fails preflight before ACEditMode begins
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.applyKeyframeBatch(
                        List.of(new AnimationKeyframeBatchOperation.SetPointCorner("attr-pt", 25, true))));
        assertTrue(host.events.isEmpty());

        // Non-POINT attribute fails preflight before ACEditMode begins
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.applyKeyframeBatch(
                        List.of(new AnimationKeyframeBatchOperation.SetPointCorner("attr-f", 0, true))));
        assertTrue(host.events.isEmpty());

        // Batch: SetPoint with corner=true, SetPoint without corner (preserves existing), SetPointCorner, and CloseLoop
        final var result = scene.applyKeyframeBatch(List.of(
                new AnimationKeyframeBatchOperation.SetPoint("attr-pt", 20, 5.0f, 6.0f, Optional.of(true)),
                new AnimationKeyframeBatchOperation.SetPoint("attr-pt", 20, 7.0f, 8.0f),
                new AnimationKeyframeBatchOperation.SetPoint("attr-pt", 30, 9.0f, 10.0f),
                new AnimationKeyframeBatchOperation.SetPointCorner("attr-pt", 30, true),
                new AnimationKeyframeBatchOperation.CloseLoop(
                        "attr-pt",
                        0,
                        60,
                        dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.MATCH_START,
                        false)));
        assertEquals(5, result.appliedOperations());
        assertTrue(pointAttr.pointSequence.points.get(20).isCorner());
        assertEquals(7.0f, pointAttr.pointValues.get(20).x());
        assertTrue(pointAttr.pointSequence.points.get(30).isCorner());
        // CloseLoop KEEP_START writes endFrame=60 matching startFrame=0 coords while preserving endFrame's corner=false
        assertEquals(1.0f, pointAttr.pointValues.get(60).x());
        assertEquals(2.0f, pointAttr.pointValues.get(60).y());
        assertFalse(pointAttr.pointSequence.points.get(60).isCorner());
        assertTrue(pointAttr.pointSequence.dirtyCount > 0);
    }

    @Test
    void closeLoopAtomicallyClosesFloatBezierAndPointInSingleUndoAndFailsFastOnOther() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr = host.createAttr("attr-loop-f", host.track1, true, true);
        floatAttr.setValueAuto(0, 0.0);
        floatAttr.setValueAuto(30, 12.0);
        floatAttr.setValueAuto(60, 4.0);
        floatAttr.sequence.setCurveType(0, FakeCurveType.BEZIER);
        floatAttr.sequence.setCurveType(30, FakeCurveType.BEZIER);
        floatAttr.sequence.point(0).next().setPos(10.0f);
        floatAttr.sequence.point(0).next().setValue(10.0);
        floatAttr.sequence.point(60).prev().setPos(50.0f);
        floatAttr.sequence.point(60).prev().setValue(-2.0);

        final FakeAttr pointAttr = host.createAttr("attr-loop-p", host.track1, true, false);
        pointAttr.setPointAuto(0, 2.0f, -4.0f);
        pointAttr.setPointAuto(60, 8.0f, 6.0f);

        final FakeAttr otherAttr = host.createAttr("attr-loop-other", host.track1, true, false);
        otherAttr.setValueAuto(0, 1.0);

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(stubTrack(
                        "track-1",
                        List.of(
                                projectedAttr(
                                        core, host, floatAttr, host.track1, AnimationAttributeKind.FLOAT, true, true),
                                projectedAttr(
                                        core, host, pointAttr, host.track1, AnimationAttributeKind.POINT, true, true),
                                projectedAttr(
                                        core,
                                        host,
                                        otherAttr,
                                        host.track1,
                                        AnimationAttributeKind.OTHER,
                                        true,
                                        true)))));

        // Fail-fast on OTHER attribute before opening Undo transaction
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.applyKeyframeBatch(List.of(new AnimationKeyframeBatchOperation.CloseLoop(
                        "attr-loop-other",
                        0,
                        60,
                        dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.AVERAGE,
                        true))));
        assertFalse(host.events.stream().anyMatch(e -> e.startsWith("begin:")));

        // Execute atomic CloseLoop on FLOAT + POINT in one Undo transaction
        final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(List.of(
                new AnimationKeyframeBatchOperation.CloseLoop(
                        "attr-loop-f",
                        0,
                        60,
                        dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.AVERAGE,
                        true),
                new AnimationKeyframeBatchOperation.CloseLoop(
                        "attr-loop-p",
                        0,
                        60,
                        dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.AVERAGE,
                        false)));

        assertEquals(2, result.appliedOperations());
        assertEquals(2, result.affectedAttributes());
        assertEquals(
                1L, host.events.stream().filter(e -> e.startsWith("begin:")).count());
        assertEquals(1L, host.events.stream().filter("end:false"::equals).count());
        assertEquals(2.0, floatAttr.scalarValues.get(0), 1e-4);
        assertEquals(2.0, floatAttr.scalarValues.get(60), 1e-4);
        assertEquals(5.0f, pointAttr.pointValues.get(0).x(), 1e-4f);
        assertEquals(1.0f, pointAttr.pointValues.get(0).y(), 1e-4f);
        assertEquals(5.0f, pointAttr.pointValues.get(60).x(), 1e-4f);
        assertEquals(1.0f, pointAttr.pointValues.get(60).y(), 1e-4f);
    }

    @Test
    void verifyBatchExpectationsCallsKeyframeFramesOncePerAttributeAndReusesMutableSequences() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr = host.createAttr("attr-f-batch", host.track1, true, true);
        final FakeAttr pointAttr = host.createAttr("attr-p-batch", host.track2, true, false);
        // Pre-seed frames to remove and frames whose curve types will be updated
        for (int i = 0; i < 40; i++) {
            floatAttr.setValueAuto(1000 + i, i * 0.5);
            pointAttr.setPointAuto(1000 + i, i * 1.0f, -i * 1.0f);
        }

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(
                        stubTrack(
                                "track-1",
                                List.of(projectedAttr(
                                        core, host, floatAttr, host.track1, AnimationAttributeKind.FLOAT, true, true))),
                        stubTrack(
                                "track-2",
                                List.of(projectedAttr(
                                        core,
                                        host,
                                        pointAttr,
                                        host.track2,
                                        AnimationAttributeKind.POINT,
                                        true,
                                        true)))));

        final List<AnimationKeyframeBatchOperation> ops = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            ops.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-f-batch", 1000 + i));
            ops.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-p-batch", 1000 + i));
        }
        for (int i = 0; i < 100; i++) {
            ops.add(new AnimationKeyframeBatchOperation.SetScalar("attr-f-batch", i, i * 0.25, Optional.empty()));
            ops.add(new AnimationKeyframeBatchOperation.SetCurveType(
                    "attr-f-batch", i, i % 2 == 0 ? AnimationCurveType.BEZIER : AnimationCurveType.STEP));
            ops.add(new AnimationKeyframeBatchOperation.SetPoint("attr-p-batch", i, i * 0.5f, i * -0.5f));
        }

        final int[] floatKeyFramesBeforeVerify = new int[1];
        final int[] floatValueDataBeforeVerify = new int[1];
        final int[] pointKeyFramesBeforeVerify = new int[1];
        floatAttr.sequence.onForceUpdate = () -> {
            floatKeyFramesBeforeVerify[0] = floatAttr.keyFramesCalls;
            floatValueDataBeforeVerify[0] = floatAttr.valueDataCalls;
            pointKeyFramesBeforeVerify[0] = pointAttr.keyFramesCalls;
        };

        final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(ops);
        assertEquals(ops.size(), result.appliedOperations());
        assertEquals(2, result.affectedAttributes());

        // verifyBatchExpectations runs right after forceUpdate and must call keyframeFrames exactly once per attribute
        // and reuse mutableSequences without re-calling mutableSequence/valueData.
        assertEquals(
                1,
                floatAttr.keyFramesCalls - floatKeyFramesBeforeVerify[0],
                "verifyBatchExpectations must call core.keyframeFrames once for float attribute");
        assertEquals(
                0,
                floatAttr.valueDataCalls - floatValueDataBeforeVerify[0],
                "verifyBatchExpectations must reuse cached mutableSequences instead of calling core.mutableSequence");
        assertEquals(
                1,
                pointAttr.keyFramesCalls - pointKeyFramesBeforeVerify[0],
                "verifyBatchExpectations must call core.keyframeFrames once for point attribute");
    }

    @Test
    void matchesKeyFramesPreservesExactAndNonExactSemanticsAndScalesLinearly() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);
        final FakeAttr floatAttr = host.createAttr("attr-kf", host.track1, true, true);
        final ProjectedAttribute pa =
                projectedAttr(core, host, floatAttr, host.track1, AnimationAttributeKind.FLOAT, true, true);
        final ProjectedAttributeKeyframeSupport support = ProjectedAttributeKeyframeSupport.of(pa);

        final int frameCount = 2_000;
        final List<TimelineProjectionValues.KeyData> expectedKeys = new ArrayList<>(frameCount);
        for (int i = 0; i < frameCount; i++) {
            floatAttr.setValueAuto(i * 2, i * 0.1);
            expectedKeys.add(new TimelineProjectionValues.KeyData(
                    i * 2, i * 0.1, 0f, 0f, AnimationCurveType.LINEAR, null, null, null, null));
        }

        final int callsBeforeExact = floatAttr.keyFramesCalls;
        assertTrue(support.matchesKeyFrames(expectedKeys, true));
        assertEquals(1, floatAttr.keyFramesCalls - callsBeforeExact);

        final int callsBeforeNonExact = floatAttr.keyFramesCalls;
        assertTrue(support.matchesKeyFrames(expectedKeys, false));
        assertEquals(1, floatAttr.keyFramesCalls - callsBeforeNonExact);

        // Superset in actual frames: exactReplace=true must fail, exactReplace=false must pass
        floatAttr.setValueAuto(999_999, 1.0);
        assertFalse(support.matchesKeyFrames(expectedKeys, true));
        assertTrue(support.matchesKeyFrames(expectedKeys, false));

        // Missing expected frame: both exactReplace=true and exactReplace=false must fail
        floatAttr.removeValueAuto(0);
        assertFalse(support.matchesKeyFrames(expectedKeys, true));
        assertFalse(support.matchesKeyFrames(expectedKeys, false));
    }

    @Test
    void batchPointCornersAndRemovalsUseSingleTransactionIndexAcrossMidBatchMutationsAndLargeTracks() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr pointAttr = host.createAttr("attr-pt-idx", host.track1, true, false);
        final FakeAttr emptyPointAttr = host.createAttr("attr-pt-empty", host.track2, true, false);
        // Seed existing frames including one that will be deleted and recreated without a corner
        pointAttr.setPointAuto(10, 1.0f, 1.0f);
        pointAttr.pointSequence.points.get(10).setCorner(true);
        for (int i = 0; i < 1_000; i++) {
            pointAttr.setPointAuto(10_000 + i, i * 1.0f, -i * 1.0f);
        }

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(
                        stubTrack(
                                "track-1",
                                List.of(projectedAttr(
                                        core, host, pointAttr, host.track1, AnimationAttributeKind.POINT, true, true))),
                        stubTrack(
                                "track-2",
                                List.of(projectedAttr(
                                        core,
                                        host,
                                        emptyPointAttr,
                                        host.track2,
                                        AnimationAttributeKind.POINT,
                                        true,
                                        true)))));

        final List<AnimationKeyframeBatchOperation> ops = new ArrayList<>();
        // 1) Delete existing frame 10 (which had corner=true), delete again (no-op), then recreate without corner
        ops.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-pt-idx", 10));
        ops.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-pt-idx", 10));
        ops.add(new AnimationKeyframeBatchOperation.SetPoint("attr-pt-idx", 10, 9.0f, 8.0f));
        // 2) Add new frame 20 with corner=true, then flip to corner=false via SetPointCorner
        ops.add(new AnimationKeyframeBatchOperation.SetPoint("attr-pt-idx", 20, 2.0f, 3.0f, Optional.of(true)));
        ops.add(new AnimationKeyframeBatchOperation.SetPointCorner("attr-pt-idx", 20, false));
        // 3) Empty track: remove non-existent frame, then add frame with corner=true
        ops.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-pt-empty", 99));
        ops.add(new AnimationKeyframeBatchOperation.SetPoint("attr-pt-empty", 5, 4.0f, 5.0f, Optional.of(true)));
        // 4) Large batch: remove 1000 existing frames and write 1000 new point frames with corners
        for (int i = 0; i < 1_000; i++) {
            ops.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-pt-idx", 10_000 + i));
        }
        for (int i = 0; i < 1_000; i++) {
            ops.add(new AnimationKeyframeBatchOperation.SetPoint(
                    "attr-pt-idx", 1_000 + i, i * 0.5f, -i * 0.5f, Optional.of(i % 2 == 0)));
        }

        final int keyFramesBefore = pointAttr.keyFramesCalls;
        final int pointsBefore = pointAttr.pointSequence.pointsCalls;
        final int emptyRemovesBefore = emptyPointAttr.removeValueCalls;

        final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(ops);
        assertEquals(ops.size(), result.appliedOperations());
        assertEquals(2, result.affectedAttributes());

        // Frame 10 recreated without corner must NOT retain its previous corner=true
        assertEquals(9.0f, pointAttr.pointValues.get(10).x());
        assertFalse(pointAttr.pointSequence.points.get(10).isCorner());
        // Frame 20 corner flipped from true to false mid-batch
        assertFalse(pointAttr.pointSequence.points.get(20).isCorner());
        // Empty track never invoked removeValueAuto for absent frame 99 and wrote frame 5 with corner=true
        assertEquals(0, emptyPointAttr.removeValueCalls - emptyRemovesBefore);
        assertTrue(emptyPointAttr.pointSequence.points.get(5).isCorner());
        // All 1000 removed frames are gone and all 1000 new frames have exact corners
        assertFalse(pointAttr.pointValues.containsKey(10_000));
        assertFalse(pointAttr.pointValues.containsKey(10_999));
        for (int i = 0; i < 1_000; i++) {
            assertEquals(
                    i % 2 == 0, pointAttr.pointSequence.points.get(1_000 + i).isCorner());
        }

        // Single-transaction index guarantees O(1) scans:
        // keyFrames(): 1 in preflight + 1 in verification = 2 (instead of 1002+)
        assertEquals(2, pointAttr.keyFramesCalls - keyFramesBefore);
        // points(): 1 during pending corner flush + 1 during verification = 2 (instead of 2000+)
        assertEquals(2, pointAttr.pointSequence.pointsCalls - pointsBefore);
    }

    @Test
    void restorePointCornersAndMatchesKeyFramesScaleWithSinglePointSequenceScan() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);
        final FakeAttr pointAttr = host.createAttr("attr-pt-restore", host.track1, true, false);
        final ProjectedAttribute pa =
                projectedAttr(core, host, pointAttr, host.track1, AnimationAttributeKind.POINT, true, true);
        final ProjectedAttributeKeyframeSupport support = ProjectedAttributeKeyframeSupport.of(pa);

        final int frameCount = 2_000;
        final List<TimelineProjectionValues.KeyData> keys = new ArrayList<>(frameCount);
        for (int i = 0; i < frameCount; i++) {
            pointAttr.setPointAuto(i, i * 1.0f, -i * 1.0f);
            keys.add(new TimelineProjectionValues.KeyData(
                    i, Double.NaN, i * 1.0f, -i * 1.0f, null, null, null, null, i % 3 == 0));
        }

        final int pointsBeforeRestore = pointAttr.pointSequence.pointsCalls;
        support.restorePointCorners(keys);
        assertEquals(
                1,
                pointAttr.pointSequence.pointsCalls - pointsBeforeRestore,
                "restorePointCorners must scan xyTnsSequencePoints once");

        final int pointsBeforeVerify = pointAttr.pointSequence.pointsCalls;
        assertTrue(support.matchesKeyFrames(keys, true));
        assertEquals(
                1,
                pointAttr.pointSequence.pointsCalls - pointsBeforeVerify,
                "matchesKeyFrames must scan xyTnsSequencePoints once");

        for (int i = 0; i < frameCount; i++) {
            assertEquals(i % 3 == 0, pointAttr.pointSequence.points.get(i).isCorner());
        }
    }

    @Test
    void applyTemplateUsesSingleScanPerAttributeDuringVerification() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr = host.createAttr("attr-tpl-f", host.track1, true, true);
        final FakeAttr pointAttr = host.createAttr("attr-tpl-pt", host.track1, true, false);
        // Existing frame inside replacement range that should be removed
        floatAttr.setValueAuto(15, 99.0);
        pointAttr.setPointAuto(15, 99.0f, 99.0f);

        final ProjectedAttribute projectedFloat =
                projectedAttr(core, host, floatAttr, host.track1, AnimationAttributeKind.FLOAT, true, true);
        final ProjectedAttribute projectedPoint =
                projectedAttr(core, host, pointAttr, host.track1, AnimationAttributeKind.POINT, true, true);
        final ProjectedTrack track = new ProjectedTrack(
                core,
                null,
                host.track1,
                host.sceneSource,
                host.fileContent,
                "track-1",
                "track-1",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                5_000,
                List.of(),
                true,
                true,
                false,
                false,
                false,
                List.of(),
                List.of(projectedFloat, projectedPoint),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
        final ProjectedScene scene = scene(core, host, List.of(track));

        final int keyCount = 500;
        final List<AnimationKeyframe> floatKeys = new ArrayList<>(keyCount);
        final List<AnimationKeyframe> pointKeys = new ArrayList<>(keyCount);
        for (int i = 0; i < keyCount; i++) {
            final int relFrame = i * 2;
            floatKeys.add(AnimationKeyframe.scalar(
                    relFrame,
                    i * 0.5,
                    i % 2 == 0 ? AnimationCurveType.LINEAR : AnimationCurveType.STEP,
                    Optional.empty(),
                    Optional.empty()));
            pointKeys.add(AnimationKeyframe.point(relFrame, i * 1.0f, -i * 1.0f, Optional.of(i % 2 == 0)));
        }
        final AnimationTemplate template = new AnimationTemplate(
                0,
                keyCount * 2,
                List.of(
                        new AnimationTemplateRow(
                                "attr-tpl-f",
                                floatKeys,
                                OptionalDouble.empty(),
                                OptionalDouble.empty(),
                                OptionalInt.empty()),
                        new AnimationTemplateRow(
                                "attr-tpl-pt",
                                pointKeys,
                                OptionalDouble.empty(),
                                OptionalDouble.empty(),
                                OptionalInt.empty())));

        final int[] floatKeyFramesBeforeVerify = new int[1];
        final int[] pointKeyFramesBeforeVerify = new int[1];
        final int[] pointPointsBeforeVerify = new int[1];
        floatAttr.sequence.onForceUpdate = () -> {
            floatKeyFramesBeforeVerify[0] = floatAttr.keyFramesCalls;
            pointKeyFramesBeforeVerify[0] = pointAttr.keyFramesCalls;
            pointPointsBeforeVerify[0] = pointAttr.pointSequence.pointsCalls;
        };

        final AnimationTemplateApplyResult result = scene.applyTemplate(template, "track-1", 10, true);
        assertEquals(2, result.matchedAttributes());
        assertEquals(keyCount * 2, result.writtenKeyframes());
        assertFalse(floatAttr.scalarValues.containsKey(15));
        assertFalse(pointAttr.pointValues.containsKey(15));
        assertTrue(pointAttr.pointSequence.points.get(10).isCorner());
        assertFalse(pointAttr.pointSequence.points.get(12).isCorner());

        // Verification runs after write phase and must call keyFrames() once per attribute and points() once:
        // floatAttr: verify (1) = 1 call after float forceUpdate
        assertEquals(1, floatAttr.keyFramesCalls - floatKeyFramesBeforeVerify[0]);
        // pointAttr: replaceExisting (1) + verify (1) = 2 calls after float forceUpdate (vs 502 before indexing)
        assertEquals(2, pointAttr.keyFramesCalls - pointKeyFramesBeforeVerify[0]);
        // pointAttr points(): restorePointCorners (1) + verify (1) = 2 calls after float forceUpdate
        assertEquals(2, pointAttr.pointSequence.pointsCalls - pointPointsBeforeVerify[0]);
    }

    private static ProjectedScene scene(
            final EditorTimelineAccessCore core, final FakeHost host, final List<AnimationTrack> tracks) {
        return new ProjectedScene(
                core,
                null,
                host.sceneSource,
                host.fileContent,
                "Scene1",
                "scene-1",
                Optional.empty(),
                Map.of(),
                0,
                120,
                30.0,
                1920,
                1080,
                false,
                0,
                120,
                tracks);
    }

    private static ProjectedAttribute projectedAttr(
            final EditorTimelineAccessCore core,
            final FakeHost host,
            final FakeAttr nativeAttr,
            final Object trackSource,
            final AnimationAttributeKind kind,
            final boolean active,
            final boolean editable) {
        return new ProjectedAttribute(
                core,
                nativeAttr,
                trackSource,
                host.sceneSource,
                host.fileContent,
                nativeAttr.guid,
                nativeAttr.guid,
                nativeAttr.guid,
                "effect-1",
                Optional.empty(),
                Optional.empty(),
                kind,
                active,
                editable,
                List.of(),
                false);
    }

    private static AnimationTrack stubTrack(final String guid, final List<AnimationAttribute> attrs) {
        return new AnimationTrack() {
            @Override
            public String guid() {
                return guid;
            }

            @Override
            public String name() {
                return guid;
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.LIVE2D_MODEL;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 120;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return List.of();
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return attrs;
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }
        };
    }

    private static EditorTimelineAccessCore core(final FakeHost host) {
        FakeHost.current = host;
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-document.class", EditorTestFixtures.internal(FakeSceneDocument.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.file-content.scene-document",
                FakeFileContent.class,
                "sceneDocument",
                "(" + EditorTestFixtures.type(FakeSceneSource.class) + ")"
                        + EditorTestFixtures.type(FakeSceneDocument.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.animation-file-content.class",
                EditorTestFixtures.internal(FakeFileContent.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.animation-file-content.scene-docs",
                FakeFileContent.class,
                "sceneDocs",
                "()Ljava/util/List;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.scene-source",
                FakeSceneDocument.class,
                "sceneSource",
                "()" + EditorTestFixtures.type(FakeSceneSource.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.current-edit-mode",
                FakeSceneDocument.class,
                "editMode",
                "()" + EditorTestFixtures.type(FakeEditMode.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.complete-pack",
                FakeSceneDocument.class,
                "completePack",
                "()" + EditorTestFixtures.type(FakeCompletePack.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.update-modified",
                FakeSceneDocument.class,
                "updateModified",
                "()V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.edit-mode-base.begin",
                FakeEditMode.class,
                "begin",
                "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeGroupUndo.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)Z"));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.simple-undo.create",
                EditorTestFixtures.internal(FakeSimpleUndo.class),
                "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.undo.add",
                FakeGroupUndo.class,
                "add",
                "(" + EditorTestFixtures.type(FakeUndo.class) + "Z)Z"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.undo.add-listener",
                FakeUndo.class,
                "addListener",
                "(" + EditorTestFixtures.type(FakeUndoListener.class) + ")Z"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.complete-pack.update-project", FakeCompletePack.class, "updateProject", "()V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaint", "(Z)V"));

        // Attribute & sequence selectors
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.attr.class", EditorTestFixtures.internal(FakeAttr.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr.track", FakeAttr.class, "track", "()Ljava/lang/Object;"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr.editable", FakeAttr.class, "editable", "()Z"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr.key-frames", FakeAttr.class, "keyFrames", "()[I"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr.value-at", FakeAttr.class, "valueAt", "(I)Ljava/lang/Object;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr.value", FakeAttr.class, "valueAt", "(I)Ljava/lang/Object;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr.set-value-auto", FakeAttr.class, "setValueAuto", "(ID)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr-i.set-value-auto", FakeAttr.class, "setValueAuto", "(ID)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr-pt.set-value-auto", FakeAttr.class, "setPointAuto", "(IFF)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr-pt.value-data",
                FakeAttr.class,
                "pointValueData",
                "()" + EditorTestFixtures.type(FakeXyTnsSequence.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.xy-tns-sequence.class", EditorTestFixtures.internal(FakeXyTnsSequence.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.xy-tns-sequence.points", FakeXyTnsSequence.class, "points", "()Ljava/util/List;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.xy-tns-sequence.set-dirty", FakeXyTnsSequence.class, "setDirty", "()V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.pt-tns.class", EditorTestFixtures.internal(FakePtTns.class)));
        selectors.add(EditorTestFixtures.method("cubism.editor-model.pt-tns.pos", FakePtTns.class, "frame", "()I"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.pt-tns.corner", FakePtTns.class, "isCorner", "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.pt-tns.set-corner", FakePtTns.class, "setCorner", "(Z)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr.remove-value-auto", FakeAttr.class, "removeValueAuto", "(I)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr-f.value-data", FakeAttr.class, "valueData", "()Ljava/lang/Object;"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr-f.read-only", FakeAttr.class, "readOnly", "()Z"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.mutable-sequence.class", EditorTestFixtures.internal(FakeMutableSequence.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.mutable-sequence.set-curve-type",
                FakeMutableSequence.class,
                "setCurveType",
                "(I" + EditorTestFixtures.type(FakeCurveType.class) + ")V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.mutable-sequence.curve-type",
                FakeMutableSequence.class,
                "curveType",
                "(I)" + EditorTestFixtures.type(FakeCurveType.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.mutable-sequence.point",
                FakeMutableSequence.class,
                "point",
                "(I)" + EditorTestFixtures.type(FakeBezierPoint.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.mutable-sequence.force-update", FakeMutableSequence.class, "forceUpdate", "()V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.bezier-point.class", EditorTestFixtures.internal(FakeBezierPoint.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-point.prev",
                FakeBezierPoint.class,
                "prev",
                "()" + EditorTestFixtures.type(FakeCtrlPoint.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-point.next",
                FakeBezierPoint.class,
                "next",
                "()" + EditorTestFixtures.type(FakeCtrlPoint.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-point.force-fix-smooth-handle",
                FakeBezierPoint.class,
                "forceFixSmoothHandle",
                "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-point.set-force-fix-smooth-handle",
                FakeBezierPoint.class,
                "setForceFixSmoothHandle",
                "(Z)V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.bezier-ctrl-point.class", EditorTestFixtures.internal(FakeCtrlPoint.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-ctrl-point.pos", FakeCtrlPoint.class, "pos", "()F"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-ctrl-point.value", FakeCtrlPoint.class, "value", "()D"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-ctrl-point.corner", FakeCtrlPoint.class, "corner", "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-ctrl-point.set-pos", FakeCtrlPoint.class, "setPos", "(F)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-ctrl-point.set-value", FakeCtrlPoint.class, "setValue", "(D)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.bezier-ctrl-point.set-corner", FakeCtrlPoint.class, "setCorner", "(Z)V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.curve-type.class", EditorTestFixtures.internal(FakeCurveType.class)));
        final String curveTypeOwner = EditorTestFixtures.internal(FakeCurveType.class);
        final String curveTypeDesc = EditorTestFixtures.type(FakeCurveType.class);
        final int enumFieldFlags = StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC;
        selectors.add(StaticSelector.field(
                "cubism.editor-model.curve-type.linear", curveTypeOwner, "LINEAR", curveTypeDesc, enumFieldFlags));
        selectors.add(StaticSelector.field(
                "cubism.editor-model.curve-type.bezier", curveTypeOwner, "BEZIER", curveTypeDesc, enumFieldFlags));
        selectors.add(StaticSelector.field(
                "cubism.editor-model.curve-type.smooth", curveTypeOwner, "SMOOTH", curveTypeDesc, enumFieldFlags));
        selectors.add(StaticSelector.field(
                "cubism.editor-model.curve-type.step", curveTypeOwner, "STEP", curveTypeDesc, enumFieldFlags));
        selectors.add(StaticSelector.field(
                "cubism.editor-model.curve-type.inverse-step",
                curveTypeOwner,
                "INVERSE_STEP",
                curveTypeDesc,
                enumFieldFlags));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.vector2.class", EditorTestFixtures.internal(FakeVector2.class)));
        selectors.add(EditorTestFixtures.method("cubism.editor-model.vector2.x", FakeVector2.class, "x", "()F"));
        selectors.add(EditorTestFixtures.method("cubism.editor-model.vector2.y", FakeVector2.class, "y", "()F"));

        for (final String alias : EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES) {
            if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                selectors.add(StaticSelector.classSelector(alias, EditorTestFixtures.internal(Object.class)));
            }
        }

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID),
                selectors,
                EditorTimelineKeyframeBatchTest.class.getClassLoader());
        return new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", new Object(), null);
    }

    public enum FakeCurveType {
        LINEAR,
        BEZIER,
        SMOOTH,
        STEP,
        INVERSE_STEP
    }

    public static final class FakeVector2 {
        final float x;
        final float y;

        public FakeVector2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }
    }

    public static final class FakeCtrlPoint {
        float pos;
        double value;
        boolean corner;

        public float pos() {
            return pos;
        }

        public double value() {
            return value;
        }

        public boolean corner() {
            return corner;
        }

        public void setPos(final float pos) {
            this.pos = pos;
        }

        public void setValue(final double value) {
            this.value = value;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }
    }

    public static final class FakeBezierPoint {
        final FakeCtrlPoint prev = new FakeCtrlPoint();
        final FakeCtrlPoint next = new FakeCtrlPoint();
        boolean forceFixSmoothHandle;

        public FakeCtrlPoint prev() {
            return prev;
        }

        public FakeCtrlPoint next() {
            return next;
        }

        public boolean forceFixSmoothHandle() {
            return forceFixSmoothHandle;
        }

        public void setForceFixSmoothHandle(final boolean value) {
            this.forceFixSmoothHandle = value;
        }
    }

    public static final class FakeMutableSequence {
        final Map<Integer, FakeCurveType> curveTypes = new TreeMap<>();
        final Map<Integer, FakeBezierPoint> points = new TreeMap<>();
        int forceUpdateCalls = 0;
        Runnable onForceUpdate;

        public void setCurveType(final int frame, final FakeCurveType type) {
            curveTypes.put(frame, type);
        }

        public FakeCurveType curveType(final int frame) {
            return curveTypes.getOrDefault(frame, FakeCurveType.LINEAR);
        }

        public FakeBezierPoint point(final int frame) {
            return points.get(frame);
        }

        public void forceUpdate() {
            forceUpdateCalls++;
            if (onForceUpdate != null) {
                onForceUpdate.run();
            }
        }
    }

    public static final class FakeAttr {
        final String guid;
        final Object track;
        final boolean editable;
        final FakeMutableSequence sequence;
        final FakeXyTnsSequence pointSequence = new FakeXyTnsSequence();
        final Map<Integer, Double> scalarValues = new TreeMap<>();
        final Map<Integer, FakeVector2> pointValues = new TreeMap<>();
        boolean dropWrites;
        int keyFramesCalls;
        int valueDataCalls;
        int removeValueCalls;

        FakeAttr(final String guid, final Object track, final boolean editable, final boolean mutableSequence) {
            this.guid = guid;
            this.track = track;
            this.editable = editable;
            this.sequence = mutableSequence ? new FakeMutableSequence() : null;
        }

        public Object track() {
            return track;
        }

        public boolean editable() {
            return editable;
        }

        public boolean readOnly() {
            return !editable;
        }

        public Object valueData() {
            valueDataCalls++;
            return sequence;
        }

        public FakeXyTnsSequence pointValueData() {
            return pointSequence;
        }

        public int[] keyFrames() {
            keyFramesCalls++;
            final Set<Integer> all = new java.util.TreeSet<>();
            all.addAll(scalarValues.keySet());
            all.addAll(pointValues.keySet());
            return all.stream().mapToInt(Integer::intValue).toArray();
        }

        public Object valueAt(final int frame) {
            if (pointValues.containsKey(frame)) {
                return pointValues.get(frame);
            }
            return scalarValues.get(frame);
        }

        public void setValueAuto(final int frame, final double value) {
            if (dropWrites) {
                return;
            }
            scalarValues.put(frame, value);
            if (sequence != null) {
                sequence.points.computeIfAbsent(frame, ignored -> new FakeBezierPoint());
                sequence.curveTypes.putIfAbsent(frame, FakeCurveType.LINEAR);
            }
        }

        public void setPointAuto(final int frame, final float x, final float y) {
            if (dropWrites) {
                return;
            }
            pointValues.put(frame, new FakeVector2(x, y));
            pointSequence.points.computeIfAbsent(frame, key -> new FakePtTns(key, false));
        }

        public void removeValueAuto(final int frame) {
            removeValueCalls++;
            if (dropWrites) {
                return;
            }
            scalarValues.remove(frame);
            pointValues.remove(frame);
            pointSequence.points.remove(frame);
            if (sequence != null) {
                sequence.points.remove(frame);
                sequence.curveTypes.remove(frame);
            }
        }
    }

    public static final class FakeXyTnsSequence {
        final Map<Integer, FakePtTns> points = new TreeMap<>();
        int dirtyCount;
        int pointsCalls;

        public List<FakePtTns> points() {
            pointsCalls++;
            return new ArrayList<>(points.values());
        }

        public void setDirty() {
            dirtyCount++;
        }
    }

    public static final class FakePtTns {
        final int frame;
        boolean corner;

        FakePtTns(final int frame, final boolean corner) {
            this.frame = frame;
            this.corner = corner;
        }

        public int frame() {
            return frame;
        }

        public boolean isCorner() {
            return corner;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }
    }

    static final class FakeHost {
        static FakeHost current;
        final List<String> events = new ArrayList<>();
        final FakeSceneSource sceneSource = new FakeSceneSource();
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(events, sceneSource);
        final FakeFileContent fileContent = new FakeFileContent(sceneDoc);
        final Object track1 = new Object();
        final Object track2 = new Object();

        FakeAttr createAttr(
                final String guid, final Object track, final boolean editable, final boolean mutableSequence) {
            return new FakeAttr(guid, track, editable, mutableSequence);
        }
    }

    public static final class FakeFileContent {
        private final FakeSceneDocument doc;

        FakeFileContent(final FakeSceneDocument doc) {
            this.doc = doc;
        }

        public FakeSceneDocument sceneDocument(final FakeSceneSource src) {
            return doc;
        }

        public List<FakeSceneDocument> sceneDocs() {
            return List.of(doc);
        }
    }

    public static final class FakeSceneSource {}

    public interface FakeUndoListener {
        void onUndo();
    }

    public static class FakeUndo {
        public boolean addListener(final FakeUndoListener listener) {
            FakeHost.current.events.add("undo.addListener");
            return true;
        }

        public void undo() {}
    }

    public static final class FakeSimpleUndo extends FakeUndo {
        public FakeSimpleUndo(final String label, final Object target, final Object copier) {
            FakeHost.current.events.add("simpleUndo:" + label);
        }
    }

    public static final class FakeGroupUndo extends FakeUndo {
        private final List<String> events;

        FakeGroupUndo(final List<String> events) {
            this.events = events;
        }

        public boolean add(final FakeUndo entry, final boolean flag) {
            events.add("undo.add");
            return true;
        }

        @Override
        public void undo() {
            events.add("groupUndo.undo");
        }
    }

    public static final class FakeEditMode {
        private final List<String> events;

        FakeEditMode(final List<String> events) {
            this.events = events;
        }

        public FakeGroupUndo begin(final String label) {
            events.add("begin:" + label);
            return new FakeGroupUndo(events);
        }

        public boolean end(final boolean abort, final Object ignored) {
            events.add("end:" + abort);
            return true;
        }
    }

    public static final class FakeCompletePack {
        private final List<String> events;

        FakeCompletePack(final List<String> events) {
            this.events = events;
        }

        public void updateProject() {
            events.add("updateProject");
        }

        public void repaint(final boolean force) {
            events.add("repaint:" + force);
        }
    }

    public static final class FakeSceneDocument {
        private final List<String> events;
        private final FakeSceneSource sceneSource;
        private final FakeEditMode editMode;
        private final FakeCompletePack completePack;

        FakeSceneDocument(final List<String> events, final FakeSceneSource sceneSource) {
            this.events = events;
            this.sceneSource = sceneSource;
            this.editMode = new FakeEditMode(events);
            this.completePack = new FakeCompletePack(events);
        }

        public FakeSceneSource sceneSource() {
            return sceneSource;
        }

        public FakeEditMode editMode() {
            return editMode;
        }

        public FakeCompletePack completePack() {
            return completePack;
        }

        public void updateModified() {
            events.add("updateModified");
        }
    }
}
