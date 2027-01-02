package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationIncomingSegment;
import dev.turboism.sdk.cubism.model.AnimationPasteKeyEntry;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ProjectedScene#retimeSelection(AnimationSelectionRetimeRequest)} and
 * {@link ProjectedScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)} atomic single-Undo
 * execution, fail-fast preflight before opening {@code ACEditMode}, auto-creation/activation of
 * parameter attributes, and {@code mutableSequenceForceUpdate} notifications.
 */
class EditorTimelineRetimeAndPasteTest {

    @Test
    void retimeSelectionCommitsKeyframesBezierHandlesMarkersAndUserDataInSingleUndoTransaction() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr1 = host.createAttr("attr-1", host.track1, true, true, true, -30.0, 30.0);
        attr1.setValueAuto(0, 0.0);
        attr1.setValueAuto(10, 10.0);
        attr1.setValueAuto(20, 20.0);
        attr1.sequence.setCurveType(10, FakeCurveType.BEZIER);
        attr1.sequence.point(10).next.setPos(13.0f);
        attr1.sequence.point(10).next.setValue(12.0);
        attr1.sequence.point(20).prev.setPos(17.0f);
        attr1.sequence.point(20).prev.setValue(18.0);

        final FakeAttr attr2 = host.createAttr("attr-2", host.track2, true, true, true, 0.0, 1.0);
        attr2.setValueAuto(10, 0.25);
        attr2.setValueAuto(20, 0.75);

        host.sceneSource.markers.put(10, "start");
        host.sceneSource.markers.put(20, "peak");
        host.track1.userData.put(10, "ev_a");
        host.track1.userData.put(20, "ev_b");

        final ProjectedScene scene = scene(
                core,
                host,
                List.of(
                        projectedTrack(
                                core,
                                host,
                                host.track1,
                                "track-1",
                                List.of(projectedAttr(
                                        core,
                                        host,
                                        attr1,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamAngleX")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true))),
                        projectedTrack(
                                core,
                                host,
                                host.track2,
                                "track-2",
                                List.of(projectedAttr(
                                        core,
                                        host,
                                        attr2,
                                        host.track2,
                                        Optional.of(new ParameterId("ParamEyeLOpen")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true)))));

        final AnimationSelectionRetimeRequest request = new AnimationSelectionRetimeRequest(
                Map.of("attr-1", List.of(10, 20), "attr-2", List.of(10, 20)),
                List.of(10, 20),
                Map.of("track-1", List.of(10, 20)),
                AnimationRetimeAnchor.EARLIEST,
                2.0,
                Map.of());

        final AnimationSelectionRetimePlan plan = scene.planSelectionRetime(request);
        assertTrue(plan.isValid(), "Expected valid retime plan, issues=" + plan.issues());
        assertEquals(10, plan.anchorFrame());
        assertTrue(host.events.isEmpty(), "Planning must not open ACEditMode");

        final AnimationSelectionRetimeResult result = scene.retimeSelection(request);
        assertEquals(10, result.anchorFrame());
        assertEquals(2.0, result.scaleFactor());
        assertEquals(2, result.affectedAttributes());
        assertEquals(4, result.movedKeyframes());
        assertEquals(2, result.movedMarkers());
        assertEquals(2, result.movedUserDataEvents());

        // Single ACEditMode begin/end(false)
        assertEquals(1, host.events.stream().filter(e -> e.startsWith("begin:")).count());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());
        assertFalse(host.events.contains("groupUndo.undo"));
        assertTrue(attr1.sequence.forceUpdateCalls >= 1);
        assertTrue(attr2.sequence.forceUpdateCalls >= 1);

        // Verify keyframes moved 10->10, 20->30 and frame 0 untouched
        assertEquals(0.0, attr1.scalarValues.get(0));
        assertEquals(10.0, attr1.scalarValues.get(10));
        assertEquals(20.0, attr1.scalarValues.get(30));
        assertFalse(attr1.scalarValues.containsKey(20));

        // Verify Bezier handles scaled around anchor=10 by 2.0: 13 -> 16, 17 -> 24
        assertEquals(FakeCurveType.BEZIER, attr1.sequence.curveType(10));
        assertEquals(16.0f, attr1.sequence.point(10).next.pos, 1e-3f);
        assertEquals(12.0, attr1.sequence.point(10).next.value, 1e-4);
        assertEquals(24.0f, attr1.sequence.point(30).prev.pos, 1e-3f);
        assertEquals(18.0, attr1.sequence.point(30).prev.value, 1e-4);

        // Verify markers & track userData moved
        assertEquals("start", host.sceneSource.markers.get(10));
        assertEquals("peak", host.sceneSource.markers.get(30));
        assertFalse(host.sceneSource.markers.containsKey(20));
        assertEquals("ev_a", host.track1.userData.get(10));
        assertEquals("ev_b", host.track1.userData.get(30));
        assertFalse(host.track1.userData.containsKey(20));
    }

    @Test
    void retimeSelectionFailsFastBeforeEditModeOnCollisionOrLockedMarker() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr1 = host.createAttr("attr-1", host.track1, true, true, true, -30.0, 30.0);
        attr1.setValueAuto(10, 0.0);
        attr1.setValueAuto(20, 5.0);
        attr1.setValueAuto(30, 10.0); // unselected frame that 20 will collide with when scaled by 2.0

        host.sceneSource.lockMarker = true;
        host.sceneSource.markers.put(10, "m1");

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
                                attr1,
                                host.track1,
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final AnimationSelectionRetimeRequest request = new AnimationSelectionRetimeRequest(
                Map.of("attr-1", List.of(10, 20)),
                List.of(10),
                Map.of(),
                AnimationRetimeAnchor.EARLIEST,
                2.0,
                Map.of());

        final AnimationTimelineEditException ex =
                assertThrows(AnimationTimelineEditException.class, () -> scene.retimeSelection(request));
        assertTrue(ex.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION));
        assertTrue(
                ex.issues().stream().anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.MARKER_LOCKED));
        assertTrue(host.events.isEmpty(), "ACEditMode must not begin on preflight failure: " + host.events);
        assertEquals(Set.of(10, 20, 30), attr1.scalarValues.keySet());
    }

    @Test
    void pasteKeysWithCurvesAutoCreatesMissingParameterActivatesInactiveAndAppliesBezierHandlesInSingleUndo() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        // Inactive existing parameter attribute
        final FakeAttr inactiveAttr = host.createAttr("attr-eye", host.track1, false, true, true, 0.0, 1.0);
        // Model defines ParamAngleY (not yet an attribute on track1)
        host.track1.model.paramSet.register("ParamAngleY", -30.0, 30.0);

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
                                inactiveAttr,
                                host.track1,
                                Optional.of(new ParameterId("ParamEyeLOpen")),
                                AnimationAttributeKind.FLOAT,
                                false,
                                true)))));

        final AnimationBezierKeyPasteRequest request = new AnimationBezierKeyPasteRequest(
                List.of(
                        scalarParamEntry("track-1", "ParamEyeLOpen", 0, 0.0, null),
                        scalarParamEntry(
                                "track-1",
                                "ParamEyeLOpen",
                                10,
                                1.0,
                                AnimationIncomingSegment.preset(AnimationEasingPreset.CUBIC_IN_OUT)),
                        scalarParamEntry("track-1", "ParamAngleY", 0, -10.0, null),
                        scalarParamEntry(
                                "track-1",
                                "ParamAngleY",
                                10,
                                15.0,
                                AnimationIncomingSegment.freeBezier(
                                        new AnimationBezierHandle(3.0f, -5.0, false),
                                        new AnimationBezierHandle(7.0f, 10.0, false)))),
                20,
                false,
                AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE);

        final AnimationBezierKeyPastePlan plan = scene.planBezierKeyPaste(request);
        assertTrue(plan.isValid(), "Expected valid paste plan, issues=" + plan.issues());
        assertTrue(host.events.isEmpty(), "Planning must not open ACEditMode");

        final AnimationBezierKeyPasteResult result = scene.pasteKeysWithCurves(request);
        assertEquals(20, result.offsetFrame());
        assertEquals(2, result.affectedAttributes());
        assertEquals(4, result.writtenKeyframes());
        assertEquals(1, result.createdAttributes());
        assertEquals(1, result.activatedAttributes());
        assertTrue(result.unmatchedParameters().isEmpty());

        // Single ACEditMode begin/end(false)
        assertEquals(1, host.events.stream().filter(e -> e.startsWith("begin:")).count());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());
        assertFalse(host.events.contains("groupUndo.undo"));

        // Verify inactive attribute was activated and preset handles written at 20..30
        assertTrue(inactiveAttr.active);
        assertEquals(0.0, inactiveAttr.scalarValues.get(20));
        assertEquals(1.0, inactiveAttr.scalarValues.get(30));
        assertEquals(FakeCurveType.BEZIER, inactiveAttr.sequence.curveType(20));
        assertEquals(26.5f, inactiveAttr.sequence.point(20).next.pos, 1e-3f);
        assertEquals(23.5f, inactiveAttr.sequence.point(30).prev.pos, 1e-3f);
        assertTrue(inactiveAttr.sequence.forceUpdateCalls >= 1);

        // Verify missing parameter attribute was auto-created and translated free Bezier handles written at 20..30
        final FakeAttr createdAttr = host.track1.paramEffect.attrsByParamId.get("ParamAngleY");
        assertNotNull(createdAttr, "ParamAngleY attribute should be auto-created");
        assertTrue(createdAttr.active);
        assertEquals(-10.0, createdAttr.scalarValues.get(20));
        assertEquals(15.0, createdAttr.scalarValues.get(30));
        assertEquals(FakeCurveType.BEZIER, createdAttr.sequence.curveType(20));
        assertEquals(23.0f, createdAttr.sequence.point(20).next.pos, 1e-3f);
        assertEquals(-5.0, createdAttr.sequence.point(20).next.value, 1e-4);
        assertEquals(27.0f, createdAttr.sequence.point(30).prev.pos, 1e-3f);
        assertEquals(10.0, createdAttr.sequence.point(30).prev.value, 1e-4);
        assertTrue(createdAttr.sequence.forceUpdateCalls >= 1);
    }

    @Test
    void pasteKeysWithCurvesFailsFastBeforeEditModeWhenValueOutOfRange() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr = host.createAttr("attr-x", host.track1, true, true, true, -30.0, 30.0);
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
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final AnimationBezierKeyPasteRequest request = new AnimationBezierKeyPasteRequest(
                List.of(scalarAttrEntry("track-1", "attr-x", 0, 99.0, null)),
                10,
                false,
                AnimationPasteMissingParameterPolicy.FAIL_ON_MISSING_ATTRIBUTE);

        final AnimationTimelineEditException ex =
                assertThrows(AnimationTimelineEditException.class, () -> scene.pasteKeysWithCurves(request));
        assertTrue(ex.issues().stream()
                .anyMatch(i -> i.code() == AnimationTimelineEditIssue.EditIssueCode.VALUE_OUT_OF_RANGE));
        assertTrue(host.events.isEmpty(), "ACEditMode must not begin when value exceeds attribute range");
        assertTrue(attr.scalarValues.isEmpty());
    }

    private static AnimationPasteKeyEntry scalarParamEntry(
            final String trackGuid,
            final String paramId,
            final int sourceFrame,
            final double value,
            final AnimationIncomingSegment incoming) {
        return new AnimationPasteKeyEntry(
                trackGuid,
                Optional.empty(),
                Optional.of(new ParameterId(paramId)),
                sourceFrame,
                OptionalDouble.of(value),
                Optional.empty(),
                Optional.ofNullable(incoming),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    @Test
    void pasteKeysWithCurvesVerifiesLargeTrackWithSingleKeyframeFramesScan() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);
        host.track1.duration = 5_000;

        final FakeAttr attr1 = host.createAttr("attr-large", host.track1, true, true, true, -100.0, 100.0);
        for (int i = 0; i < 1_500; i++) {
            attr1.setValueAuto(i * 2, (i % 50) * 0.5);
        }

        final ProjectedScene scene = new ProjectedScene(
                core,
                null,
                host.sceneSource,
                host.fileContent,
                "Scene1",
                "scene-1",
                Optional.empty(),
                Map.of(),
                0,
                5_000,
                30.0,
                1920,
                1080,
                false,
                0,
                5_000,
                List.of(projectedTrack(
                        core,
                        host,
                        host.track1,
                        "track-1",
                        List.of(projectedAttr(
                                core,
                                host,
                                attr1,
                                host.track1,
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final List<AnimationPasteKeyEntry> entries = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            final AnimationIncomingSegment incoming = i == 0
                    ? null
                    : AnimationIncomingSegment.freeBezier(
                            new AnimationBezierHandle(i - 0.7f, (i - 1) * 0.1, false),
                            new AnimationBezierHandle(i - 0.3f, i * 0.1, false));
            entries.add(scalarAttrEntry("track-1", "attr-large", i, i * 0.1, incoming));
        }

        final int keyFramesBefore = attr1.keyFramesCalls;
        final AnimationBezierKeyPasteResult result = scene.pasteKeysWithCurves(new AnimationBezierKeyPasteRequest(
                entries, 3_000, true, AnimationPasteMissingParameterPolicy.FAIL_ON_MISSING_ATTRIBUTE));

        assertEquals(1, result.affectedAttributes());
        assertEquals(500, result.writtenKeyframes());
        assertEquals(0.0, attr1.scalarValues.get(3_000), 1e-4);
        assertEquals(49.9, attr1.scalarValues.get(3_499), 1e-4);
        // 1 call in computePlan(captureKeys) + 1 call in verifyApplied = 2
        assertEquals(2, attr1.keyFramesCalls - keyFramesBefore);
    }

    @Test
    void retimeSelectionVerifiesScalarAndPointKeyframesWithSingleKeyframeFramesScanPerAttribute() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);
        host.track1.duration = 200;

        final FakeAttr scalarAttr = host.createAttr("attr-scalar", host.track1, true, true, true, -100.0, 100.0);
        final FakeAttr pointAttr = host.createAttr("attr-point", host.track1, true, true, false, -100.0, 100.0);
        final List<Integer> selectedFrames = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            final int frame = i * 2;
            selectedFrames.add(frame);
            scalarAttr.setValueAuto(frame, i * 0.5);
            pointAttr.setPointAuto(frame, i * 0.25f, -i * 0.5f);
        }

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
                                        scalarAttr,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamAngleX")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true),
                                projectedAttr(
                                        core,
                                        host,
                                        pointAttr,
                                        host.track1,
                                        Optional.empty(),
                                        AnimationAttributeKind.POINT,
                                        true,
                                        true)))));

        final int scalarCallsBefore = scalarAttr.keyFramesCalls;
        final int pointCallsBefore = pointAttr.keyFramesCalls;
        final AnimationSelectionRetimeResult result = scene.retimeSelection(new AnimationSelectionRetimeRequest(
                Map.of("attr-scalar", selectedFrames, "attr-point", selectedFrames),
                List.of(),
                Map.of(),
                AnimationRetimeAnchor.EARLIEST,
                2.0,
                Map.of()));

        assertEquals(2, result.affectedAttributes());
        assertEquals(60, result.movedKeyframes());
        assertEquals(0.0, scalarAttr.scalarValues.get(0), 1e-4);
        assertEquals(14.5, scalarAttr.scalarValues.get(116), 1e-4);
        assertEquals(7.25f, pointAttr.pointValues.get(116).x, 1e-4f);
        assertEquals(-14.5f, pointAttr.pointValues.get(116).y, 1e-4f);
        // 1 call in computePlan + 1 call in verifyApplied = 2 per attribute (O(K), not O(K^2))
        assertEquals(2, scalarAttr.keyFramesCalls - scalarCallsBefore);
        assertEquals(2, pointAttr.keyFramesCalls - pointCallsBefore);
    }

    @Test
    void retimeSelectionVerificationFailsOnMissingFrameOrValueMismatch() {
        // Case 1: missing expected target frame (same frame count, shifted frame)
        final FakeHost missingHost = new FakeHost();
        final EditorTimelineAccessCore missingCore = core(missingHost);
        final FakeAttr missingAttr =
                missingHost.createAttr("attr-missing", missingHost.track1, true, true, true, -30.0, 30.0);
        missingAttr.setValueAuto(10, 1.0);
        missingAttr.setValueAuto(20, 2.0);
        missingAttr.remapFrameFrom = 30;
        missingAttr.remapFrameTo = 31;

        final ProjectedScene missingScene = scene(
                missingCore,
                missingHost,
                List.of(projectedTrack(
                        missingCore,
                        missingHost,
                        missingHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                missingCore,
                                missingHost,
                                missingAttr,
                                missingHost.track1,
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final IllegalStateException missingEx = assertThrows(
                IllegalStateException.class,
                () -> missingScene.retimeSelection(new AnimationSelectionRetimeRequest(
                        Map.of("attr-missing", List.of(10, 20)),
                        List.of(),
                        Map.of(),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0,
                        Map.of())));
        assertTrue(
                missingEx.getMessage().contains("postcondition failed"),
                () -> "Unexpected message: " + missingEx.getMessage());
        assertTrue(missingHost.events.contains("end:true"));
        assertFalse(missingHost.events.contains("end:false"));

        // Case 2: scalar value mismatch
        final FakeHost scalarHost = new FakeHost();
        final EditorTimelineAccessCore scalarCore = core(scalarHost);
        final FakeAttr scalarAttr =
                scalarHost.createAttr("attr-scalar", scalarHost.track1, true, true, true, -30.0, 30.0);
        scalarAttr.setValueAuto(10, 1.0);
        scalarAttr.setValueAuto(20, 2.0);
        scalarAttr.corruptFrame = 30;
        scalarAttr.corruptDelta = 0.5;

        final ProjectedScene scalarScene = scene(
                scalarCore,
                scalarHost,
                List.of(projectedTrack(
                        scalarCore,
                        scalarHost,
                        scalarHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                scalarCore,
                                scalarHost,
                                scalarAttr,
                                scalarHost.track1,
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final IllegalStateException scalarEx = assertThrows(
                IllegalStateException.class,
                () -> scalarScene.retimeSelection(new AnimationSelectionRetimeRequest(
                        Map.of("attr-scalar", List.of(10, 20)),
                        List.of(),
                        Map.of(),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0,
                        Map.of())));
        assertTrue(scalarEx.getMessage().contains("postcondition failed"));
        assertTrue(scalarHost.events.contains("end:true"));
        assertFalse(scalarHost.events.contains("end:false"));

        // Case 3: point value mismatch
        final FakeHost pointHost = new FakeHost();
        final EditorTimelineAccessCore pointCore = core(pointHost);
        final FakeAttr pointAttr = pointHost.createAttr("attr-point", pointHost.track1, true, true, false, -30.0, 30.0);
        pointAttr.setPointAuto(10, 1.0f, 2.0f);
        pointAttr.setPointAuto(20, 3.0f, 4.0f);
        pointAttr.corruptFrame = 30;
        pointAttr.corruptDelta = 0.5;

        final ProjectedScene pointScene = scene(
                pointCore,
                pointHost,
                List.of(projectedTrack(
                        pointCore,
                        pointHost,
                        pointHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                pointCore,
                                pointHost,
                                pointAttr,
                                pointHost.track1,
                                Optional.empty(),
                                AnimationAttributeKind.POINT,
                                true,
                                true)))));

        final IllegalStateException pointEx = assertThrows(
                IllegalStateException.class,
                () -> pointScene.retimeSelection(new AnimationSelectionRetimeRequest(
                        Map.of("attr-point", List.of(10, 20)),
                        List.of(),
                        Map.of(),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0,
                        Map.of())));
        assertTrue(pointEx.getMessage().contains("postcondition failed"));
        assertTrue(pointHost.events.contains("end:true"));
        assertFalse(pointHost.events.contains("end:false"));
    }

    @Test
    void applyCyclicPhaseOffsetVerifiesWithSingleKeyframeFramesScanAndFailsOnMismatch() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr attr1 = host.createAttr("attr-loop-1", host.track1, true, true, true, -30.0, 30.0);
        final FakeAttr attr2 = host.createAttr("attr-loop-2", host.track1, true, true, true, -30.0, 30.0);
        for (int frame = 0; frame <= 60; frame += 5) {
            final double v = Math.sin(2.0 * Math.PI * frame / 60.0) * 10.0;
            attr1.setValueAuto(frame, v);
            attr2.setValueAuto(frame, v * 0.5);
        }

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
                                        attr1,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamHairFront")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true),
                                projectedAttr(
                                        core,
                                        host,
                                        attr2,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamHairSide")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true)))));

        final int callsBefore1 = attr1.keyFramesCalls;
        final int callsBefore2 = attr2.keyFramesCalls;
        final AnimationCyclicPhaseOffsetResult result =
                scene.applyCyclicPhaseOffset(new AnimationCyclicPhaseOffsetRequest(
                        0,
                        60,
                        List.of("attr-loop-1", "attr-loop-2"),
                        10,
                        5,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START));
        assertEquals(2, result.affectedAttributes());
        // 1 call in computePhaseOffsetPlan + 1 call in verifyPhaseOffsetApplied = 2 per attribute
        assertEquals(2, attr1.keyFramesCalls - callsBefore1);
        assertEquals(2, attr2.keyFramesCalls - callsBefore2);

        // Failure case 1: missing target frame (shifted frame keeping count identical)
        final FakeHost missingHost = new FakeHost();
        final EditorTimelineAccessCore missingCore = core(missingHost);
        final FakeAttr missingAttr =
                missingHost.createAttr("attr-loop-missing", missingHost.track1, true, true, true, -30.0, 30.0);
        missingAttr.setValueAuto(0, 0.0);
        missingAttr.setValueAuto(30, 10.0);
        missingAttr.setValueAuto(60, 0.0);
        missingAttr.remapFrameFrom = 40;
        missingAttr.remapFrameTo = 41;

        final ProjectedScene missingScene = scene(
                missingCore,
                missingHost,
                List.of(projectedTrack(
                        missingCore,
                        missingHost,
                        missingHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                missingCore,
                                missingHost,
                                missingAttr,
                                missingHost.track1,
                                Optional.of(new ParameterId("ParamHairFront")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final IllegalStateException missingEx = assertThrows(
                IllegalStateException.class,
                () -> missingScene.applyCyclicPhaseOffset(new AnimationCyclicPhaseOffsetRequest(
                        0,
                        60,
                        List.of("attr-loop-missing"),
                        10,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START)));
        assertTrue(
                missingEx.getMessage().contains("postcondition failed"),
                () -> "Unexpected message: " + missingEx.getMessage());
        assertTrue(missingHost.events.contains("end:true"));
        assertFalse(missingHost.events.contains("end:false"));

        // Failure case 2: value mismatch
        final FakeHost mismatchHost = new FakeHost();
        final EditorTimelineAccessCore mismatchCore = core(mismatchHost);
        final FakeAttr mismatchAttr =
                mismatchHost.createAttr("attr-loop-mismatch", mismatchHost.track1, true, true, true, -30.0, 30.0);
        mismatchAttr.setValueAuto(0, 0.0);
        mismatchAttr.setValueAuto(30, 10.0);
        mismatchAttr.setValueAuto(60, 0.0);
        mismatchAttr.corruptFrame = 40;
        mismatchAttr.corruptDelta = 0.5;

        final ProjectedScene mismatchScene = scene(
                mismatchCore,
                mismatchHost,
                List.of(projectedTrack(
                        mismatchCore,
                        mismatchHost,
                        mismatchHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                mismatchCore,
                                mismatchHost,
                                mismatchAttr,
                                mismatchHost.track1,
                                Optional.of(new ParameterId("ParamHairFront")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final IllegalStateException mismatchEx = assertThrows(
                IllegalStateException.class,
                () -> mismatchScene.applyCyclicPhaseOffset(new AnimationCyclicPhaseOffsetRequest(
                        0,
                        60,
                        List.of("attr-loop-mismatch"),
                        10,
                        0,
                        AnimationLoopUnclosedPolicy.FAIL,
                        AnimationCurveTools.LoopAnchor.MATCH_START)));
        assertTrue(mismatchEx.getMessage().contains("postcondition failed"));
        assertTrue(mismatchHost.events.contains("end:true"));
        assertFalse(mismatchHost.events.contains("end:false"));
    }

    @Test
    void retimeSelectionPreservesForceFixSmoothHandleWithoutHandlesAndPointCornerWithDirtyRefresh() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr = host.createAttr("attr-f", host.track1, true, true, true, -30.0, 30.0);
        floatAttr.setValueAuto(10, 0.0);
        floatAttr.setValueAuto(20, 10.0);
        floatAttr.sequence.point(10).setForceFixSmoothHandle(true);
        floatAttr.sequence.point(20).setForceFixSmoothHandle(true);

        final FakeAttr pointAttr = host.createPointAttr("attr-pt", host.track1, true, true);
        pointAttr.setPointAuto(10, 1.0f, 2.0f);
        pointAttr.setPointAuto(20, 3.0f, 4.0f);
        pointAttr.pointSequence.pointAt(10).setCorner(true);
        pointAttr.pointSequence.pointAt(20).setCorner(false);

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
                                        floatAttr,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamAngleX")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true),
                                projectedAttr(
                                        core,
                                        host,
                                        pointAttr,
                                        host.track1,
                                        Optional.empty(),
                                        AnimationAttributeKind.POINT,
                                        true,
                                        true)))));

        final AnimationSelectionRetimeResult result = scene.retimeSelection(new AnimationSelectionRetimeRequest(
                Map.of("attr-f", List.of(10, 20), "attr-pt", List.of(10, 20)),
                List.of(),
                Map.of(),
                AnimationRetimeAnchor.EARLIEST,
                2.0,
                Map.of()));
        assertEquals(2, result.affectedAttributes());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());
        assertFalse(host.events.contains("groupUndo.undo"));

        // No-handle FLOAT keyframes preserved forceFixSmoothHandle at 10 and moved frame 30
        assertTrue(floatAttr.sequence.point(10).forceFixSmoothHandle());
        assertTrue(floatAttr.sequence.point(30).forceFixSmoothHandle());
        // POINT keyframes preserved pointCorner at 10 and moved frame 30 and marked sequence dirty
        assertTrue(pointAttr.pointSequence.pointAt(10).corner());
        assertFalse(pointAttr.pointSequence.pointAt(30).corner());
        assertTrue(pointAttr.pointSequence.dirtyCalls >= 1);
    }

    @Test
    void retimeSelectionRollsBackWhenForceFixSmoothHandleOrPointCornerVerificationFails() {
        // 1. forceFixSmoothHandle verification failure rolls back transaction
        final FakeHost floatHost = new FakeHost();
        final EditorTimelineAccessCore floatCore = core(floatHost);
        final FakeAttr floatAttr = floatHost.createAttr("attr-f", floatHost.track1, true, true, true, -30.0, 30.0);
        floatAttr.setValueAuto(10, 0.0);
        floatAttr.setValueAuto(20, 10.0);
        floatAttr.sequence.point(20).setForceFixSmoothHandle(true);
        floatAttr.sequence.ignoreForceFixSmoothHandleWrites = true;

        final ProjectedScene floatScene = scene(
                floatCore,
                floatHost,
                List.of(projectedTrack(
                        floatCore,
                        floatHost,
                        floatHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                floatCore,
                                floatHost,
                                floatAttr,
                                floatHost.track1,
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final IllegalStateException floatEx = assertThrows(
                IllegalStateException.class,
                () -> floatScene.retimeSelection(new AnimationSelectionRetimeRequest(
                        Map.of("attr-f", List.of(10, 20)),
                        List.of(),
                        Map.of(),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0,
                        Map.of())));
        assertTrue(floatEx.getMessage().contains("postcondition failed"));
        assertTrue(floatHost.events.contains("end:true"));
        assertFalse(floatHost.events.contains("end:false"));

        // 2. pointCorner verification failure rolls back transaction
        final FakeHost pointHost = new FakeHost();
        final EditorTimelineAccessCore pointCore = core(pointHost);
        final FakeAttr pointAttr = pointHost.createPointAttr("attr-pt", pointHost.track1, true, true);
        pointAttr.setPointAuto(10, 1.0f, 2.0f);
        pointAttr.setPointAuto(20, 3.0f, 4.0f);
        pointAttr.pointSequence.pointAt(20).setCorner(true);
        pointAttr.pointSequence.ignoreCornerWrites = true;

        final ProjectedScene pointScene = scene(
                pointCore,
                pointHost,
                List.of(projectedTrack(
                        pointCore,
                        pointHost,
                        pointHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                pointCore,
                                pointHost,
                                pointAttr,
                                pointHost.track1,
                                Optional.empty(),
                                AnimationAttributeKind.POINT,
                                true,
                                true)))));

        final IllegalStateException pointEx = assertThrows(
                IllegalStateException.class,
                () -> pointScene.retimeSelection(new AnimationSelectionRetimeRequest(
                        Map.of("attr-pt", List.of(10, 20)),
                        List.of(),
                        Map.of(),
                        AnimationRetimeAnchor.EARLIEST,
                        2.0,
                        Map.of())));
        assertTrue(pointEx.getMessage().contains("postcondition failed"));
        assertTrue(pointHost.events.contains("end:true"));
        assertFalse(pointHost.events.contains("end:false"));
    }

    @Test
    void pasteKeysWithCurvesPreservesForceFixSmoothHandleWithoutHandlesAndPointCornerWithDirtyRefresh() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final FakeAttr floatAttr = host.createAttr("attr-f", host.track1, true, true, true, -30.0, 30.0);
        final FakeAttr pointAttr = host.createPointAttr("attr-pt", host.track1, true, true);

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
                                        floatAttr,
                                        host.track1,
                                        Optional.of(new ParameterId("ParamAngleX")),
                                        AnimationAttributeKind.FLOAT,
                                        true,
                                        true),
                                projectedAttr(
                                        core,
                                        host,
                                        pointAttr,
                                        host.track1,
                                        Optional.empty(),
                                        AnimationAttributeKind.POINT,
                                        true,
                                        true)))));

        final AnimationPasteKeyEntry floatLockedNoHandle = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-f"),
                Optional.empty(),
                5,
                OptionalDouble.of(12.0),
                Optional.empty(),
                Optional.empty(),
                Optional.of(dev.turboism.sdk.cubism.model.AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.of(true));
        final AnimationPasteKeyEntry pointSharp = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-pt"),
                Optional.empty(),
                5,
                OptionalDouble.empty(),
                Optional.of(new Point2(7.0f, -3.0f)),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(true));
        // 10-arg backward-compatible entry
        final AnimationPasteKeyEntry pointCompat = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-pt"),
                Optional.empty(),
                15,
                OptionalDouble.empty(),
                Optional.of(new Point2(9.0f, 4.0f)),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());

        final AnimationBezierKeyPasteResult result = scene.pasteKeysWithCurves(new AnimationBezierKeyPasteRequest(
                List.of(floatLockedNoHandle, pointSharp, pointCompat),
                10,
                false,
                AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE));
        assertEquals(2, result.affectedAttributes());
        assertEquals(3, result.writtenKeyframes());
        assertEquals(1, host.events.stream().filter("end:false"::equals).count());

        assertTrue(floatAttr.sequence.point(15).forceFixSmoothHandle());
        assertTrue(pointAttr.pointSequence.pointAt(15).corner());
        assertFalse(pointAttr.pointSequence.pointAt(25).corner());
        assertTrue(pointAttr.pointSequence.dirtyCalls >= 1);
    }

    @Test
    void pasteKeysWithCurvesRollsBackWhenForceFixSmoothHandleOrPointCornerVerificationFails() {
        // 1. forceFixSmoothHandle verification failure
        final FakeHost floatHost = new FakeHost();
        final EditorTimelineAccessCore floatCore = core(floatHost);
        final FakeAttr floatAttr = floatHost.createAttr("attr-f", floatHost.track1, true, true, true, -30.0, 30.0);
        floatAttr.sequence.ignoreForceFixSmoothHandleWrites = true;

        final ProjectedScene floatScene = scene(
                floatCore,
                floatHost,
                List.of(projectedTrack(
                        floatCore,
                        floatHost,
                        floatHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                floatCore,
                                floatHost,
                                floatAttr,
                                floatHost.track1,
                                Optional.of(new ParameterId("ParamAngleX")),
                                AnimationAttributeKind.FLOAT,
                                true,
                                true)))));

        final AnimationPasteKeyEntry floatLocked = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-f"),
                Optional.empty(),
                5,
                OptionalDouble.of(4.0),
                Optional.empty(),
                Optional.empty(),
                Optional.of(dev.turboism.sdk.cubism.model.AnimationCurveType.LINEAR),
                Optional.empty(),
                Optional.of(true));

        final IllegalStateException floatEx = assertThrows(
                IllegalStateException.class,
                () -> floatScene.pasteKeysWithCurves(new AnimationBezierKeyPasteRequest(
                        List.of(floatLocked),
                        10,
                        false,
                        AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE)));
        assertTrue(floatEx.getMessage().contains("postcondition failed"));
        assertTrue(floatHost.events.contains("end:true"));
        assertFalse(floatHost.events.contains("end:false"));

        // 2. pointCorner verification failure
        final FakeHost pointHost = new FakeHost();
        final EditorTimelineAccessCore pointCore = core(pointHost);
        final FakeAttr pointAttr = pointHost.createPointAttr("attr-pt", pointHost.track1, true, true);
        pointAttr.pointSequence.ignoreCornerWrites = true;

        final ProjectedScene pointScene = scene(
                pointCore,
                pointHost,
                List.of(projectedTrack(
                        pointCore,
                        pointHost,
                        pointHost.track1,
                        "track-1",
                        List.of(projectedAttr(
                                pointCore,
                                pointHost,
                                pointAttr,
                                pointHost.track1,
                                Optional.empty(),
                                AnimationAttributeKind.POINT,
                                true,
                                true)))));

        final AnimationPasteKeyEntry pointSharp = new AnimationPasteKeyEntry(
                "track-1",
                Optional.of("attr-pt"),
                Optional.empty(),
                5,
                OptionalDouble.empty(),
                Optional.of(new Point2(2.0f, 3.0f)),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(true));

        final IllegalStateException pointEx = assertThrows(
                IllegalStateException.class,
                () -> pointScene.pasteKeysWithCurves(new AnimationBezierKeyPasteRequest(
                        List.of(pointSharp), 10, false, AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE)));
        assertTrue(pointEx.getMessage().contains("postcondition failed"));
        assertTrue(pointHost.events.contains("end:true"));
        assertFalse(pointHost.events.contains("end:false"));
    }

    private static AnimationPasteKeyEntry scalarAttrEntry(
            final String trackGuid,
            final String attrGuid,
            final int sourceFrame,
            final double value,
            final AnimationIncomingSegment incoming) {
        return new AnimationPasteKeyEntry(
                trackGuid,
                Optional.of(attrGuid),
                Optional.empty(),
                sourceFrame,
                OptionalDouble.of(value),
                Optional.empty(),
                Optional.ofNullable(incoming),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    static ProjectedScene scene(
            final EditorTimelineAccessCore core, final FakeHost host, final List<AnimationTrack> tracks) {
        return new ProjectedScene(
                core,
                null,
                host.sceneSource,
                host.fileContent,
                "Scene1",
                "scene-1",
                Optional.empty(),
                Map.copyOf(host.sceneSource.markers),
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

    static ProjectedTrack projectedTrack(
            final EditorTimelineAccessCore core,
            final FakeHost host,
            final FakeTrackSource trackSource,
            final String guid,
            final List<AnimationAttribute> attrs) {
        return new ProjectedTrack(
                core,
                null,
                trackSource,
                host.sceneSource,
                host.fileContent,
                guid,
                guid,
                AnimationTrackKind.LIVE2D_MODEL,
                trackSource.start,
                trackSource.duration,
                List.of(),
                true,
                trackSource.editable,
                false,
                false,
                false,
                List.of(),
                attrs,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.copyOf(trackSource.userData));
    }

    static ProjectedAttribute projectedAttr(
            final EditorTimelineAccessCore core,
            final FakeHost host,
            final FakeAttr nativeAttr,
            final FakeTrackSource trackSource,
            final Optional<ParameterId> paramId,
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
                "live2dParam_" + paramId.map(ParameterId::value).orElse(nativeAttr.guid),
                paramId,
                Optional.empty(),
                kind,
                active,
                editable,
                List.of(),
                false);
    }

    static EditorTimelineAccessCore core(final FakeHost host) {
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
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.scene-handler.create",
                EditorTestFixtures.internal(FakeSceneHandler.class),
                "(" + EditorTestFixtures.type(FakeSceneSource.class) + ")V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-handler.basic-undo",
                FakeSceneHandler.class,
                "basicUndo",
                "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeUndo.class)));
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

        // Scene source / movie info / markers
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-source.movie-info",
                FakeSceneSource.class,
                "movieInfo",
                "()" + EditorTestFixtures.type(FakeMovieInfo.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.movie-info.bezier-restricted", FakeMovieInfo.class, "bezierRestricted", "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-source.lock-marker", FakeSceneSource.class, "lockMarker", "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-source.marker", FakeSceneSource.class, "marker", "()Ljava/util/Map;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-source.set-marker",
                FakeSceneSource.class,
                "setMarker",
                "(Ljava/util/Map;)V"));

        // Track / model / effect parameter selectors
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-source.start", FakeTrackSource.class, "start", "()I"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-source.duration", FakeTrackSource.class, "duration", "()I"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-source.editable", FakeTrackSource.class, "editable", "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-source.user-data", FakeTrackSource.class, "userData", "()Ljava/util/Map;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-source.set-user-data",
                FakeTrackSource.class,
                "setUserData",
                "(Ljava/util/Map;)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-model.model",
                FakeTrackSource.class,
                "model",
                "()" + EditorTestFixtures.type(FakeModelSource.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.track-source.effect-manager",
                FakeTrackSource.class,
                "effectManager",
                "()" + EditorTestFixtures.type(FakeEffectManager.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.effect-manager.effects",
                FakeEffectManager.class,
                "effects",
                "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-parameter.class", EditorTestFixtures.internal(FakeEffectParameter.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.effect-parameter.add-attr",
                FakeEffectParameter.class,
                "addAttr",
                "(" + EditorTestFixtures.type(FakeParameterSource.class) + ")V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.effect-parameter.attr-by-param-id",
                FakeEffectParameter.class,
                "getAttrByParamId",
                "(" + EditorTestFixtures.type(FakeParameterSource.class) + ")"
                        + EditorTestFixtures.type(FakeAttr.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.model-source.parameter-source-set",
                FakeModelSource.class,
                "parameterSourceSet",
                "()" + EditorTestFixtures.type(FakeParameterSourceSet.class)));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.parameter-id.create",
                EditorTestFixtures.internal(FakeParameterId.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.parameter-source-set.get-by-id",
                FakeParameterSourceSet.class,
                "getById",
                "(" + EditorTestFixtures.type(FakeParameterId.class) + ")"
                        + EditorTestFixtures.type(FakeParameterSource.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.parameter-source.minimum", FakeParameterSource.class, "minimum", "()F"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.parameter-source.maximum", FakeParameterSource.class, "maximum", "()F"));

        // Attribute & sequence selectors
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.attr.class", EditorTestFixtures.internal(FakeAttr.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr.track", FakeAttr.class, "track", "()Ljava/lang/Object;"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr.editable", FakeAttr.class, "editable", "()Z"));
        selectors.add(EditorTestFixtures.method("cubism.editor-model.attr.active", FakeAttr.class, "active", "()Z"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr.set-active", FakeAttr.class, "setActive", "(Z)V"));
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
                "cubism.editor-model.attr.remove-value-auto", FakeAttr.class, "removeValueAuto", "(I)V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr-f.value-data", FakeAttr.class, "valueData", "()Ljava/lang/Object;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.attr-pt.value-data", FakeAttr.class, "valueData", "()Ljava/lang/Object;"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr-f.read-only", FakeAttr.class, "readOnly", "()Z"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr-f.range-min", FakeAttr.class, "rangeMin", "()D"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.attr-f.range-max", FakeAttr.class, "rangeMax", "()D"));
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
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.xy-tns-sequence.class", EditorTestFixtures.internal(FakeXyTnsSequence.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.xy-tns-sequence.points", FakeXyTnsSequence.class, "points", "()Ljava/util/List;"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.xy-tns-sequence.set-dirty", FakeXyTnsSequence.class, "setDirty", "()V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.pt-tns.class", EditorTestFixtures.internal(FakePtTns.class)));
        selectors.add(EditorTestFixtures.method("cubism.editor-model.pt-tns.pos", FakePtTns.class, "pos", "()I"));
        selectors.add(EditorTestFixtures.method("cubism.editor-model.pt-tns.corner", FakePtTns.class, "corner", "()Z"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.pt-tns.set-corner", FakePtTns.class, "setCorner", "(Z)V"));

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
                EditorTimelineRetimeAndPasteTest.class.getClassLoader());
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
        final FakeMutableSequence owner;

        FakeBezierPoint() {
            this(null);
        }

        FakeBezierPoint(final FakeMutableSequence owner) {
            this.owner = owner;
        }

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
            if (owner != null && owner.ignoreForceFixSmoothHandleWrites) {
                return;
            }
            this.forceFixSmoothHandle = value;
        }
    }

    public static final class FakeMutableSequence {
        final Map<Integer, FakeCurveType> curveTypes = new TreeMap<>();
        final Map<Integer, FakeBezierPoint> points = new TreeMap<>();
        int forceUpdateCalls = 0;
        boolean ignoreForceFixSmoothHandleWrites;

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
        }
    }

    public static final class FakePtTns {
        final int pos;
        final FakeXyTnsSequence owner;
        boolean corner;

        FakePtTns(final int pos, final FakeXyTnsSequence owner) {
            this.pos = pos;
            this.owner = owner;
        }

        public int pos() {
            return pos;
        }

        public boolean corner() {
            return corner;
        }

        public void setCorner(final boolean corner) {
            if (owner != null && owner.ignoreCornerWrites) {
                return;
            }
            this.corner = corner;
        }
    }

    public static final class FakeXyTnsSequence {
        final Map<Integer, FakePtTns> pointsByFrame = new TreeMap<>();
        int dirtyCalls = 0;
        boolean ignoreCornerWrites;

        public List<FakePtTns> points() {
            return new ArrayList<>(pointsByFrame.values());
        }

        public void setDirty() {
            dirtyCalls++;
        }

        FakePtTns pointAt(final int frame) {
            return pointsByFrame.get(frame);
        }
    }

    public static final class FakeAttr {
        final String guid;
        final Object track;
        boolean active;
        final boolean editable;
        final double rangeMin;
        final double rangeMax;
        final FakeMutableSequence sequence;
        final FakeXyTnsSequence pointSequence;
        final Map<Integer, Double> scalarValues = new TreeMap<>();
        final Map<Integer, FakeVector2> pointValues = new TreeMap<>();
        int keyFramesCalls;
        Integer remapFrameFrom;
        Integer remapFrameTo;
        Integer corruptFrame;
        double corruptDelta;

        FakeAttr(
                final String guid,
                final Object track,
                final boolean active,
                final boolean editable,
                final boolean mutableSequence,
                final double rangeMin,
                final double rangeMax) {
            this(guid, track, active, editable, mutableSequence, false, rangeMin, rangeMax);
        }

        FakeAttr(
                final String guid,
                final Object track,
                final boolean active,
                final boolean editable,
                final boolean mutableSequence,
                final boolean hasPointSequence,
                final double rangeMin,
                final double rangeMax) {
            this.guid = guid;
            this.track = track;
            this.active = active;
            this.editable = editable;
            this.rangeMin = rangeMin;
            this.rangeMax = rangeMax;
            this.sequence = mutableSequence ? new FakeMutableSequence() : null;
            this.pointSequence = hasPointSequence ? new FakeXyTnsSequence() : null;
        }

        public Object track() {
            return track;
        }

        public boolean editable() {
            return editable;
        }

        public boolean active() {
            return active;
        }

        public void setActive(final boolean active) {
            this.active = active;
        }

        public boolean readOnly() {
            return !editable;
        }

        public double rangeMin() {
            return rangeMin;
        }

        public double rangeMax() {
            return rangeMax;
        }

        public Object valueData() {
            return pointSequence != null ? pointSequence : sequence;
        }

        public int[] keyFrames() {
            keyFramesCalls++;
            final Set<Integer> all = new TreeSet<>();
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
            final int targetFrame = remapFrameFrom != null && remapFrameFrom == frame ? remapFrameTo : frame;
            final double targetValue = corruptFrame != null && corruptFrame == frame ? value + corruptDelta : value;
            scalarValues.put(targetFrame, targetValue);
            if (sequence != null) {
                sequence.points.computeIfAbsent(frame, ignored -> new FakeBezierPoint(sequence));
                sequence.curveTypes.putIfAbsent(frame, FakeCurveType.LINEAR);
            }
        }

        public void setPointAuto(final int frame, final float x, final float y) {
            final int targetFrame = remapFrameFrom != null && remapFrameFrom == frame ? remapFrameTo : frame;
            final float targetX = corruptFrame != null && corruptFrame == frame ? (float) (x + corruptDelta) : x;
            pointValues.put(targetFrame, new FakeVector2(targetX, y));
            if (pointSequence != null) {
                pointSequence.pointsByFrame.computeIfAbsent(targetFrame, f -> new FakePtTns(f, pointSequence));
            }
        }

        public void removeValueAuto(final int frame) {
            scalarValues.remove(frame);
            pointValues.remove(frame);
            if (sequence != null) {
                sequence.points.remove(frame);
                sequence.curveTypes.remove(frame);
            }
            if (pointSequence != null) {
                pointSequence.pointsByFrame.remove(frame);
            }
        }
    }

    public static final class FakeParameterId {
        final String id;

        public FakeParameterId(final String id) {
            this.id = id;
        }
    }

    public static final class FakeParameterSource {
        final String id;
        final float min;
        final float max;

        FakeParameterSource(final String id, final float min, final float max) {
            this.id = id;
            this.min = min;
            this.max = max;
        }

        public float minimum() {
            return min;
        }

        public float maximum() {
            return max;
        }
    }

    public static final class FakeParameterSourceSet {
        final Map<String, FakeParameterSource> byId = new LinkedHashMap<>();

        void register(final String id, final double min, final double max) {
            byId.put(id, new FakeParameterSource(id, (float) min, (float) max));
        }

        public FakeParameterSource getById(final FakeParameterId id) {
            return byId.get(id.id);
        }
    }

    public static final class FakeModelSource {
        final FakeParameterSourceSet paramSet = new FakeParameterSourceSet();

        public FakeParameterSourceSet parameterSourceSet() {
            return paramSet;
        }
    }

    public static final class FakeEffectParameter {
        final FakeTrackSource track;
        final Map<String, FakeAttr> attrsByParamId = new LinkedHashMap<>();

        FakeEffectParameter(final FakeTrackSource track) {
            this.track = track;
        }

        public void addAttr(final FakeParameterSource param) {
            attrsByParamId.computeIfAbsent(
                    param.id, k -> new FakeAttr("created-" + param.id, track, false, true, true, param.min, param.max));
        }

        public FakeAttr getAttrByParamId(final FakeParameterSource param) {
            return attrsByParamId.get(param.id);
        }
    }

    public static final class FakeEffectManager {
        final List<Object> effects;

        FakeEffectManager(final List<Object> effects) {
            this.effects = effects;
        }

        public List<Object> effects() {
            return effects;
        }
    }

    public static final class FakeTrackSource {
        int start = 0;
        int duration = 120;
        boolean editable = true;
        final Map<Integer, String> userData = new HashMap<>();
        final FakeModelSource model = new FakeModelSource();
        final FakeEffectParameter paramEffect = new FakeEffectParameter(this);
        final FakeEffectManager effectManager = new FakeEffectManager(List.of(paramEffect));

        public int start() {
            return start;
        }

        public int duration() {
            return duration;
        }

        public boolean editable() {
            return editable;
        }

        public Map<Integer, String> userData() {
            return userData;
        }

        public void setUserData(final Map<Integer, String> updated) {
            userData.clear();
            userData.putAll(updated);
        }

        public FakeModelSource model() {
            return model;
        }

        public FakeEffectManager effectManager() {
            return effectManager;
        }
    }

    public static final class FakeMovieInfo {
        boolean bezierRestricted;

        public boolean bezierRestricted() {
            return bezierRestricted;
        }
    }

    public static final class FakeSceneSource {
        final FakeMovieInfo movieInfo = new FakeMovieInfo();
        boolean lockMarker;
        final Map<Integer, String> markers = new HashMap<>();

        public FakeMovieInfo movieInfo() {
            return movieInfo;
        }

        public boolean lockMarker() {
            return lockMarker;
        }

        public Map<Integer, String> marker() {
            return markers;
        }

        public void setMarker(final Map<Integer, String> updated) {
            markers.clear();
            markers.putAll(updated);
        }
    }

    public static final class FakeSceneHandler {
        public FakeSceneHandler(final FakeSceneSource sceneSource) {}

        public FakeUndo basicUndo(final String label) {
            FakeHost.current.events.add("sceneBasicUndo:" + label);
            return new FakeUndo();
        }
    }

    static final class FakeHost {
        static FakeHost current;
        final List<String> events = new ArrayList<>();
        final FakeSceneSource sceneSource = new FakeSceneSource();
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(events, sceneSource);
        final FakeFileContent fileContent = new FakeFileContent(sceneDoc);
        final FakeTrackSource track1 = new FakeTrackSource();
        final FakeTrackSource track2 = new FakeTrackSource();

        FakeAttr createAttr(
                final String guid,
                final FakeTrackSource track,
                final boolean active,
                final boolean editable,
                final boolean mutableSequence,
                final double rangeMin,
                final double rangeMax) {
            return new FakeAttr(guid, track, active, editable, mutableSequence, rangeMin, rangeMax);
        }

        FakeAttr createPointAttr(
                final String guid, final FakeTrackSource track, final boolean active, final boolean editable) {
            return new FakeAttr(guid, track, active, editable, false, true, -1000.0, 1000.0);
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
