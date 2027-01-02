package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerGroupBlendSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * End-to-end simulation tests for scene- and track-scoped Parameter Controller entry points,
 * multi-scene / multi-model / {@code .moc3} track isolation, {@code CMvEffect_ParamCtrlGroups}
 * projection across Cubism 5.1 / 5.2 / 5.3 profiles, and backward compatibility of
 * {@code CubismModel.parameterControllers()}.
 */
final class EditorSceneTrackParameterControllerProjectionTest {

    private enum VersionProfile {
        CUBISM_5_1("5.1.03", false, false),
        CUBISM_5_2("5.2.03", true, false),
        CUBISM_5_3("5.3.05", true, true);

        final String version;
        final boolean hasParamCtrl;
        final boolean hasGroupBlend;

        VersionProfile(final String version, final boolean hasParamCtrl, final boolean hasGroupBlend) {
            this.version = version;
            this.hasParamCtrl = hasParamCtrl;
            this.hasGroupBlend = hasGroupBlend;
        }
    }

    @Test
    void multiSceneMultiModelAndMoc3TrackIsolationWorksWithoutCrossTalk() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final EditorAnimationTimelineAccess access = host.timelineAccess();

        final AnimationScene sceneA = access.scene(host.sceneA, host.fileContent);
        final AnimationScene sceneB = access.scene(host.sceneB, host.fileContent);

        // 1. sceneA.parameterControllerTracks() returns 2 LIVE2D_MODEL tracks + 1 MOC3 track (excludes IMAGE track)
        final List<AnimationTrack> pcTracksA = sceneA.parameterControllerTracks();
        assertEquals(3, pcTracksA.size());
        assertEquals(
                List.of("track-model-1", "track-model-2", "track-moc3-1"),
                pcTracksA.stream().map(AnimationTrack::guid).toList());
        assertEquals(AnimationTrackKind.LIVE2D_MODEL, pcTracksA.get(0).kind());
        assertEquals(AnimationTrackKind.LIVE2D_MODEL, pcTracksA.get(1).kind());
        assertEquals(AnimationTrackKind.MOC3, pcTracksA.get(2).kind());

        // Non-supporting IMAGE track degrades to Optional.empty()
        final AnimationTrack imageTrack = sceneA.tracks().stream()
                .filter(t -> "track-image-1".equals(t.guid()))
                .findFirst()
                .orElseThrow();
        assertEquals(AnimationTrackKind.IMAGE, imageTrack.kind());
        assertTrue(imageTrack.parameterControllers().isEmpty());
        assertTrue(imageTrack.paramCtrlGroupsEffect().isEmpty());

        // 2. Track-scoped reads are isolated per track (LIVE2D_MODEL #1, LIVE2D_MODEL #2, MOC3, and sceneB)
        final ParameterControllers pcModel1 =
                pcTracksA.get(0).parameterControllers().orElseThrow();
        final ParameterControllers pcModel2 =
                pcTracksA.get(1).parameterControllers().orElseThrow();
        final ParameterControllers pcMoc3 =
                pcTracksA.get(2).parameterControllers().orElseThrow();
        final ParameterControllers pcSceneB =
                sceneB.parameterControllerTracks().get(0).parameterControllers().orElseThrow();

        assertEquals(
                List.of("ctrl-m1"),
                pcModel1.controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("ctrl-m2"),
                pcModel2.controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("ctrl-moc3"),
                pcMoc3.controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("ctrl-b1"),
                pcSceneB.controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());

        // 3. Mutating track-model-2 and track-moc3-1 does not affect track-model-1 or sceneB
        pcModel2.upsertController(new ParameterControllers.ControllerSpec(
                null,
                "M2Extra",
                ParameterControllerKind.SINGLE_POINT,
                true,
                List.of(new ParameterId("ParamAngleX")),
                null));
        pcMoc3.upsertController(new ParameterControllers.ControllerSpec(
                null,
                "Moc3Extra",
                ParameterControllerKind.SINGLE_POINT,
                true,
                List.of(new ParameterId("ParamAngleY")),
                null));

        assertEquals(
                List.of("ctrl-m1"),
                pcModel1.controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("HeadAimM2", "M2Extra"),
                pcModel2.controllers().stream()
                        .map(ParameterControllerMarker::name)
                        .toList());
        assertEquals(
                List.of("Moc3Ctrl", "Moc3Extra"),
                pcMoc3.controllers().stream()
                        .map(ParameterControllerMarker::name)
                        .toList());
        assertEquals(
                List.of("ctrl-b1"),
                pcSceneB.controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());

        // 4. Scene-level calculation order and previewBake operate independently on sceneA vs sceneB
        final List<ParameterControllers.CalculationOrderEntry> orderA = sceneA.parameterControllerCalculationOrder();
        assertEquals(
                List.of("ctrl-m1", "ctrl-m2", "ctrl-moc3"),
                orderA.stream()
                        .map(ParameterControllers.CalculationOrderEntry::headControllerGuid)
                        .toList());
        assertEquals(
                List.of("ctrl-b1"),
                sceneB.parameterControllerCalculationOrder().stream()
                        .map(ParameterControllers.CalculationOrderEntry::headControllerGuid)
                        .toList());

        sceneA.setParameterControllerCalculationOrder(List.of(
                new ParameterControllers.CalculationOrderUpdate("ctrl-moc3", true),
                new ParameterControllers.CalculationOrderUpdate("ctrl-m1", false),
                new ParameterControllers.CalculationOrderUpdate("ctrl-m2", true)));
        final List<ParameterControllers.CalculationOrderEntry> updatedOrderA =
                sceneA.parameterControllerCalculationOrder();
        assertEquals(
                List.of("ctrl-moc3", "ctrl-m1", "ctrl-m2"),
                updatedOrderA.stream()
                        .map(ParameterControllers.CalculationOrderEntry::headControllerGuid)
                        .toList());
        assertFalse(updatedOrderA.get(1).enabled());
        // sceneB unaffected
        assertTrue(sceneB.parameterControllerCalculationOrder().get(0).enabled());

        final ParameterControllers.PreviewBakeResult bakeA = sceneA.previewBakeParameterControllers();
        assertTrue(bakeA.succeeded());
        assertEquals(List.of("ctrl-moc3", "ctrl-m2"), bakeA.bakedHeadControllerGuids());
        assertEquals("scene-a", host.lastBakedSceneGuid);

        final ParameterControllers.PreviewBakeResult bakeB = sceneB.previewBakeParameterControllers();
        assertTrue(bakeB.succeeded());
        assertEquals(List.of("ctrl-b1"), bakeB.bakedHeadControllerGuids());
        assertEquals("scene-b", host.lastBakedSceneGuid);

        // 5. Backward compatibility: model-level NativeParameterControllerBridge.listControllers still hits
        //    the first matching .cmo3 track (track-model-1)
        final List<ParameterControllerMarker> legacyModelList =
                NativeParameterControllerBridge.listControllers(host.resolver(), host.modelSource1);
        assertEquals(
                List.of("ctrl-m1"),
                legacyModelList.stream().map(ParameterControllerMarker::guid).toList());
    }

    @Test
    void cubism53ProjectsParamCtrlGroupsEffectWithLiveEditableBlendWeightCurves() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);
        final AnimationTrack modelTrack1 = sceneA.parameterControllerTracks().get(0);

        final AnimationParamCtrlGroupsEffect effect =
                modelTrack1.paramCtrlGroupsEffect().orElseThrow();
        assertTrue(effect.active());
        assertEquals("ParamCtrlGroups", effect.name());
        assertEquals(1, effect.groups().size());

        final AnimationParamCtrlGroupsEffect.Group group = effect.groups().get(0);
        assertEquals("ctrl-m1", group.headControllerGuid());
        assertTrue(group.expanded());
        assertEquals(List.of("ctrl-m1"), group.controllerGuids());

        // Blend-weight curve is projected as live editable AnimationAttribute
        final AnimationAttribute blendAttr = group.blendAttribute().orElseThrow();
        assertEquals("ParamCtrlGroup_Blend_ctrl-m1", blendAttr.id());
        assertEquals(1, blendAttr.keyframes().size());
        assertEquals(0, blendAttr.keyframes().get(0).frame());
        assertEquals(1.0, blendAttr.keyframes().get(0).value().orElseThrow(), 1e-6);

        // Blend-weight curve is NOT duplicated in markerAttributes()
        assertEquals(
                List.of("ParamCtrlMarker_ctrl-m1"),
                effect.markerAttributes().stream().map(AnimationAttribute::id).toList());

        // Standard keyframe write on blendAttr mutates underlying CMvAttrF curve
        blendAttr.setKeyframe(15, 0.42, AnimationCurveType.LINEAR);
        final AnimationAttribute refreshedBlendAttr = host.timelineAccess()
                .scene(host.sceneA, host.fileContent)
                .parameterControllerTracks()
                .get(0)
                .paramCtrlGroupsEffect()
                .orElseThrow()
                .groups()
                .get(0)
                .blendAttribute()
                .orElseThrow();
        final List<AnimationKeyframe> updatedKeys = refreshedBlendAttr.keyframes();
        assertEquals(2, updatedKeys.size());
        assertEquals(15, updatedKeys.get(1).frame());
        assertEquals(0.42, updatedKeys.get(1).value().orElseThrow(), 1e-4);
    }

    @Test
    void cubism52ProjectsParamCtrlGroupsEffectWithoutBlendWeightAttribute() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_2);
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);
        final AnimationTrack modelTrack1 = sceneA.parameterControllerTracks().get(0);

        final AnimationParamCtrlGroupsEffect effect =
                modelTrack1.paramCtrlGroupsEffect().orElseThrow();
        assertTrue(effect.active());
        assertEquals("ParamCtrlGroups", effect.name());
        assertEquals(1, effect.groups().size());
        assertEquals("ctrl-m1", effect.groups().get(0).headControllerGuid());
        assertTrue(
                effect.groups().get(0).blendAttribute().isEmpty(),
                "Cubism 5.2 must degrade Group.blendAttribute() cleanly to Optional.empty()");
        assertEquals(
                List.of("ParamCtrlMarker_ctrl-m1"),
                effect.markerAttributes().stream().map(AnimationAttribute::id).toList());
    }

    @Test
    void cubism51DegradesCleanlyOnReadsAndFailsClosedWith52HintOnWrites() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_1);
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);

        assertEquals(List.of(), sceneA.parameterControllerTracks());
        assertEquals(List.of(), sceneA.parameterControllerCalculationOrder());

        final AnimationTrack modelTrack1 = sceneA.tracks().stream()
                .filter(t -> "track-model-1".equals(t.guid()))
                .findFirst()
                .orElseThrow();
        assertTrue(modelTrack1.parameterControllers().isEmpty());
        assertTrue(modelTrack1.paramCtrlGroupsEffect().isEmpty());

        final UnsupportedOperationException calcOrderEx = assertThrows(
                UnsupportedOperationException.class, () -> sceneA.setParameterControllerCalculationOrder(List.of()));
        assertTrue(
                calcOrderEx.getMessage().contains("5.2.00+"),
                "Expected Cubism 5.2.00+ hint, got: " + calcOrderEx.getMessage());

        final UnsupportedOperationException bakeEx =
                assertThrows(UnsupportedOperationException.class, sceneA::previewBakeParameterControllers);
        assertTrue(
                bakeEx.getMessage().contains("5.2.00+"), "Expected Cubism 5.2.00+ hint, got: " + bakeEx.getMessage());
    }

    @Test
    void allThirteenSceneAndTrackWritesBindTargetSceneDocumentRegardlessOfActiveTab() {
        exerciseAllThirteenWrites(VersionProfile.CUBISM_5_3, true);
        exerciseAllThirteenWrites(VersionProfile.CUBISM_5_3, false);
        exerciseAllThirteenWrites(VersionProfile.CUBISM_5_2, true);
        exerciseAllThirteenWrites(VersionProfile.CUBISM_5_2, false);
    }

    private static void exerciseAllThirteenWrites(final VersionProfile profile, final boolean activeTabIsAnimation) {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(profile);
        final EditorAnimationTimelineAccess access = host.timelineAccess();
        final AnimationScene sceneA = access.scene(host.sceneA, host.fileContent);
        final ParameterControllers trackPc =
                sceneA.parameterControllerTracks().get(0).parameterControllers().orElseThrow();
        host.activeTabIsAnimation = activeTabIsAnimation;
        final FakeModelTrack modelTrack1 = (FakeModelTrack) host.sceneA.rootTrack.children.get(0);
        final FakeSceneDoc docA = host.sceneDocA;
        final FakeSceneDoc docB = host.sceneDocB;

        int expectedBegin = 0;
        int expectedCommit = 0;
        int expectedModified = 0;
        int expectedProjectUpdates = 0;
        int expectedRepaints = 0;
        int expectedNotifications = 0;

        // 1. upsertPoint (create 2 instant-drag points)
        final String pt1 = trackPc.upsertPoint(new ParameterControllers.PointSpec(
                null, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(10f, 20f)));
        assertTrue(pt1 != null && !pt1.isBlank());
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        final String pt2 = trackPc.upsertPoint(new ParameterControllers.PointSpec(
                null, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(30f, 40f)));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;

        // 2. movePoint
        trackPc.movePoint(pt1, new ParameterControllers.PointPosition(null, null, new Point2(15f, 25f)));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 3. upsertController (two single-point controllers bound to pt1 and pt2)
        trackPc.upsertController(new ParameterControllers.ControllerSpec(
                null,
                "SingleA",
                ParameterControllerKind.SINGLE_POINT,
                true,
                List.of(new ParameterId("ParamAngleX")),
                null,
                List.of(pt1),
                List.of()));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;

        trackPc.upsertController(new ParameterControllers.ControllerSpec(
                null,
                "SingleB",
                ParameterControllerKind.SINGLE_POINT,
                true,
                List.of(new ParameterId("ParamAngleY")),
                null,
                List.of(pt2),
                List.of()));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;

        final String singleAGuid = modelTrack1.groupSet.markers.stream()
                .filter(c -> "SingleA".equals(c.name))
                .findFirst()
                .orElseThrow()
                .guid
                .value;
        final String singleBGuid = modelTrack1.groupSet.markers.stream()
                .filter(c -> "SingleB".equals(c.name))
                .findFirst()
                .orElseThrow()
                .guid
                .value;

        // 4. convertToLineController
        final String lineGuid = trackPc.convertToLineController(singleAGuid, singleBGuid);
        assertTrue(lineGuid != null && !lineGuid.isBlank());
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 5. reverseLineControllerDirection
        final String reversedGuid = trackPc.reverseLineControllerDirection(lineGuid);
        assertTrue(reversedGuid != null && !reversedGuid.isBlank());
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 6. splitLineController
        final List<String> splitGuids = trackPc.splitLineController(reversedGuid);
        assertEquals(2, splitGuids.size());
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 7. removeController
        trackPc.removeController(splitGuids.get(0));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 8. removePoint
        final String extraPt = trackPc.upsertPoint(new ParameterControllers.PointSpec(
                null, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(50f, 60f)));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        trackPc.removePoint(extraPt);
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 9. importJson
        trackPc.importJson("{\"imported\":\"ImportedCtrl\"}");
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 10. track.setCalculationOrder
        trackPc.setCalculationOrder(List.of(
                new ParameterControllers.CalculationOrderUpdate("ctrl-m2", true),
                new ParameterControllers.CalculationOrderUpdate("ctrl-m1", true)));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 11. track.previewBake
        final ParameterControllers.PreviewBakeResult trackBake = trackPc.previewBake();
        assertTrue(trackBake.succeeded());
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 12. scene.setParameterControllerCalculationOrder
        sceneA.setParameterControllerCalculationOrder(List.of(
                new ParameterControllers.CalculationOrderUpdate("ctrl-m1", true),
                new ParameterControllers.CalculationOrderUpdate("ctrl-m2", false)));
        expectedBegin++;
        expectedCommit++;
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // 13. scene.previewBakeParameterControllers
        final ParameterControllers.PreviewBakeResult sceneBake = sceneA.previewBakeParameterControllers();
        assertTrue(sceneBake.succeeded());
        expectedModified++;
        expectedProjectUpdates++;
        expectedRepaints++;
        expectedNotifications++;
        assertSceneDocCounts(
                host,
                docA,
                docB,
                expectedBegin,
                expectedCommit,
                expectedModified,
                expectedProjectUpdates,
                expectedRepaints,
                expectedNotifications);

        // Verify Undo/Redo replay listener registered on GroupUndo refreshes completePack
        assertFalse(docA.edit.listeners.isEmpty());
        final Object listener = docA.edit.listeners.get(docA.edit.listeners.size() - 1);
        assertTrue(listener instanceof FakeUndoListener);
        ((FakeUndoListener) listener).onUndo(null);
        assertEquals(expectedProjectUpdates + 1, docA.completePack.updateProjectCount);
        assertEquals(expectedRepaints + 1, docA.completePack.repaintCanvasCount);
        assertEquals(0, host.modelingUndoCount);
        assertEquals(0, host.modelingDirtyCount);
    }

    private static void assertSceneDocCounts(
            final FakeTimelineParamCtrlHost host,
            final FakeSceneDoc docA,
            final FakeSceneDoc docB,
            final int expectedBegin,
            final int expectedCommit,
            final int expectedModified,
            final int expectedProjectUpdates,
            final int expectedRepaints,
            final int expectedNotifications) {
        assertEquals(0, host.modelingUndoCount, "Modeling document undo stack must remain untouched");
        assertEquals(0, host.modelingDirtyCount, "Modeling document dirty flag must remain untouched");
        assertEquals(expectedBegin, docA.beginEditCount);
        assertEquals(expectedCommit, docA.endEditCommitCount);
        assertEquals(0, docA.endEditAbortCount);
        assertEquals(expectedModified, docA.updateModifiedCount);
        assertEquals(expectedProjectUpdates, docA.completePack.updateProjectCount);
        assertEquals(expectedRepaints, docA.completePack.repaintCanvasCount);
        assertEquals(expectedNotifications, host.committedNotifications.size());
        assertEquals(0, docB.beginEditCount);
        assertEquals(0, docB.updateModifiedCount);
        assertEquals(0, docB.completePack.updateProjectCount);
    }

    @Test
    void sceneDocumentAuthoringWriterRollsBackAndAbortsOnFailureOrFailedPostcondition() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final EditorTimelineAccessCore core = host.accessCore(null);
        final SceneDocumentAuthoringWriter writer =
                new SceneDocumentAuthoringWriter(core, host.fileContent, host.sceneA);
        final FakeSceneDoc docA = host.sceneDocA;
        final AtomicBoolean afterCommitRan = new AtomicBoolean(false);

        // Case 1: mutation throws midway
        final RuntimeException mutationFailure = assertThrows(
                RuntimeException.class,
                () -> writer.apply(EditorAuthoringWrite.of("test.fail.mutate", "Turboism: Failing Mutate")
                        .subject("scene-a:test")
                        .admit((edit, label) -> ((FakeEdit) edit).addUndo(new FakeSimpleUndo(label, null, null), true))
                        .mutate(() -> {
                            throw new IllegalStateException("boom");
                        })
                        .verifyApplied(() -> true)
                        .afterCommit(() -> afterCommitRan.set(true))
                        .build()));
        assertEquals("boom", mutationFailure.getMessage());
        assertEquals(1, docA.beginEditCount);
        assertEquals(0, docA.endEditCommitCount);
        assertEquals(1, docA.endEditAbortCount);
        assertEquals(1, docA.edit.groupUndoCount);
        assertEquals(0, docA.updateModifiedCount);
        assertEquals(0, docA.completePack.updateProjectCount);
        assertEquals(0, docA.completePack.repaintCanvasCount);
        assertFalse(afterCommitRan.get());

        // Case 2: verifyApplied returns false
        final IllegalStateException postconditionFailure = assertThrows(
                IllegalStateException.class,
                () -> writer.apply(EditorAuthoringWrite.of("test.fail.verify", "Turboism: Failing Verify")
                        .subject("scene-a:test")
                        .admit((edit, label) -> ((FakeEdit) edit).addUndo(new FakeSimpleUndo(label, null, null), true))
                        .mutate(() -> {})
                        .verifyApplied(() -> false)
                        .afterCommit(() -> afterCommitRan.set(true))
                        .build()));
        assertTrue(postconditionFailure.getMessage().contains("postcondition"));
        assertEquals(2, docA.beginEditCount);
        assertEquals(0, docA.endEditCommitCount);
        assertEquals(2, docA.endEditAbortCount);
        assertEquals(2, docA.edit.groupUndoCount);
        assertEquals(0, docA.updateModifiedCount);
        assertEquals(0, docA.completePack.updateProjectCount);
        assertEquals(0, docA.completePack.repaintCanvasCount);
        assertFalse(afterCommitRan.get());
    }

    @Test
    void sceneDocumentAuthoringWriterRejectsActiveAmbientTransactionBeforeOpeningEditMode() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new StubCoordinatorHost(), new AtomicBoolean());
        final EditorTimelineAccessCore core = host.accessCore(coordinator);
        final SceneDocumentAuthoringWriter writer =
                new SceneDocumentAuthoringWriter(core, host.fileContent, host.sceneA);
        final FakeSceneDoc docA = host.sceneDocA;

        EditorHostThread.dispatch("Ambient transaction rejection test", () -> {
            final EditorAuthoringTransactionCoordinator.Binding binding =
                    new EditorAuthoringTransactionCoordinator.Binding(
                            "plugin.test", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
            coordinator.execute(binding, AuthoringTransactionOptions.of("Ambient test"), () -> {
                assertThrows(
                        EditorAmbientTransactionRejection.class,
                        () -> writer.apply(EditorAuthoringWrite.of("test.ambient", "Turboism: Ambient Test")
                                .subject("scene-a:test")
                                .refusalLabel("Scene.ambientWrite")
                                .admit((edit, label) -> {})
                                .mutate(() -> {})
                                .verifyApplied(() -> true)
                                .build()));
                return "ok";
            });
            return null;
        });

        assertEquals(0, docA.getCurrentEditModeCount, "CSceneEditMode must not be opened during ambient transaction");
        assertEquals(0, docA.beginEditCount);
        assertEquals(0, docA.updateModifiedCount);
    }

    @Test
    void failedPreviewBakeDoesNotDirtySceneDocumentOrPublishCommitNotification() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        FakeBakeUtils.INSTANCE.nextBakeResult = false;
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);

        final ParameterControllers.PreviewBakeResult result = sceneA.previewBakeParameterControllers();
        assertFalse(result.succeeded());
        assertEquals(0, host.sceneDocA.updateModifiedCount);
        assertEquals(0, host.sceneDocA.completePack.updateProjectCount);
        assertEquals(0, host.sceneDocA.completePack.repaintCanvasCount);
        assertTrue(host.committedNotifications.isEmpty());
    }

    @Test
    void missingTimelineEnvelopeAuthorizationFailsClosedOnParameterControllerWrites() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        host.authorizeTimelineWriteEnvelope = false;
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);

        assertThrows(
                UnsupportedOperationException.class, () -> sceneA.setParameterControllerCalculationOrder(List.of()));
        assertThrows(UnsupportedOperationException.class, sceneA::previewBakeParameterControllers);
    }

    @Test
    void sceneDocumentGuardFailsClosedWhenTargetSceneDocumentIsStale() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);
        final ParameterControllers trackPc =
                sceneA.parameterControllerTracks().get(0).parameterControllers().orElseThrow();
        host.activeTabIsAnimation = true;
        host.fileContent.sceneDocs.remove(host.sceneDocA);

        final IllegalStateException writeEx = assertThrows(
                IllegalStateException.class,
                () -> trackPc.upsertPoint(new ParameterControllers.PointSpec(
                        null, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(1f, 2f))));
        assertTrue(writeEx.getMessage().contains("stale"), "Expected stale scene doc error: " + writeEx.getMessage());

        final IllegalStateException bakeEx =
                assertThrows(IllegalStateException.class, sceneA::previewBakeParameterControllers);
        assertTrue(bakeEx.getMessage().contains("stale"), "Expected stale scene doc error: " + bakeEx.getMessage());
    }

    @Test
    void sceneDocumentAuthoringWriterContainsAfterCommitRuntimeException() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        host.activeTabIsAnimation = true;
        final EditorTimelineAccessCore core = host.accessCore(null);
        final SceneDocumentAuthoringWriter writer =
                new SceneDocumentAuthoringWriter(core, host.fileContent, host.sceneA);
        final FakeSceneDoc docA = host.sceneDocA;
        final AtomicBoolean afterCommitInvoked = new AtomicBoolean(false);

        writer.apply(EditorAuthoringWrite.of("test.after-commit.throws", "Turboism: After Commit Failure")
                .subject("scene-a:test")
                .admit((edit, label) -> ((FakeEdit) edit).addUndo(new FakeSimpleUndo(label, null, null), true))
                .mutate(() -> {})
                .verifyApplied(() -> true)
                .afterCommit(() -> {
                    afterCommitInvoked.set(true);
                    throw new IllegalStateException("recursive lifecycle guard");
                })
                .build());

        assertTrue(afterCommitInvoked.get());
        assertEquals(1, docA.beginEditCount);
        assertEquals(1, docA.endEditCommitCount);
        assertEquals(0, docA.endEditAbortCount);
        assertEquals(1, docA.updateModifiedCount);
    }

    @Test
    void sceneDocumentAuthoringWriterHonorsRollbackRestoredAndCompensationContract() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        host.activeTabIsAnimation = true;
        final EditorTimelineAccessCore core = host.accessCore(null);
        final SceneDocumentAuthoringWriter writer =
                new SceneDocumentAuthoringWriter(core, host.fileContent, host.sceneA);
        final FakeSceneDoc docA = host.sceneDocA;

        // Case 1: restored() initially false -> compensation runs AFTER groupUndo and endEdit(abort=true)
        final List<String> events = new ArrayList<>();
        docA.eventLog = events;
        final AtomicBoolean restoredFlag = new AtomicBoolean(false);
        final IllegalStateException failure1 = assertThrows(
                IllegalStateException.class,
                () -> writer.apply(EditorAuthoringWrite.of("test.rollback.compensate", "Turboism: Compensate")
                        .subject("scene-a:test")
                        .admit((edit, label) -> ((FakeEdit) edit).addUndo(new FakeSimpleUndo(label, null, null), true))
                        .mutate(() -> {
                            throw new IllegalStateException("mutation-failed");
                        })
                        .verifyApplied(() -> true)
                        .restored(() -> {
                            events.add("restored:" + restoredFlag.get());
                            return restoredFlag.get();
                        })
                        .compensate(() -> {
                            events.add("compensate");
                            restoredFlag.set(true);
                        })
                        .build()));
        assertEquals("mutation-failed", failure1.getMessage());
        assertEquals(0, failure1.getSuppressed().length);
        assertEquals(List.of("groupUndo", "endEdit:abort", "restored:false", "compensate", "restored:true"), events);

        // Case 2: restored() remains false after compensation -> verification failure attached as suppressed
        events.clear();
        final IllegalStateException failure2 = assertThrows(
                IllegalStateException.class,
                () -> writer.apply(EditorAuthoringWrite.of("test.rollback.unrestored", "Turboism: Unrestored")
                        .subject("scene-a:test")
                        .admit((edit, label) -> ((FakeEdit) edit).addUndo(new FakeSimpleUndo(label, null, null), true))
                        .mutate(() -> {
                            throw new IllegalStateException("mutation-failed-2");
                        })
                        .verifyApplied(() -> true)
                        .restored(() -> {
                            events.add("restored:false");
                            return false;
                        })
                        .compensate(() -> events.add("compensate"))
                        .build()));
        assertEquals("mutation-failed-2", failure2.getMessage());
        assertEquals(1, failure2.getSuppressed().length);
        assertTrue(failure2.getSuppressed()[0].getMessage().contains("Authoring rollback verification failed"));
        assertEquals(List.of("groupUndo", "endEdit:abort", "restored:false", "compensate", "restored:false"), events);

        // Case 3: contribution construction failure happens BEFORE editModeBaseBegin (no leaked bracket)
        final int beginBefore = docA.beginEditCount;
        final dev.turboism.sdk.cubism.history.HistoryEntryDetail mismatchedDetail =
                new dev.turboism.sdk.cubism.history.HistoryEntryDetail(
                        "Mismatch",
                        dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.PARTIAL,
                        dev.turboism.sdk.cubism.history.HistoryOrigin.turboism("dev.turboism.runtime", "other.op"),
                        List.of(new dev.turboism.sdk.cubism.history.HistoryTarget(
                                "EDITOR_OBJECT", Optional.of("scene-a:test"), Optional.empty())),
                        List.of(new dev.turboism.sdk.cubism.history.HistoryChange(
                                dev.turboism.sdk.cubism.history.HistoryChange.Operation.UNKNOWN,
                                Optional.of(0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())),
                        Optional.empty(),
                        Optional.of("test.mismatch"));
        assertThrows(
                IllegalArgumentException.class,
                () -> writer.apply(EditorAuthoringWrite.of("test.bad-contribution", "Turboism: Bad Contribution")
                        .subject("scene-a:test")
                        .admit((edit, label) -> {})
                        .mutate(() -> {})
                        .verifyApplied(() -> true)
                        .detail(mismatchedDetail)
                        .build()));
        assertEquals(beginBefore, docA.beginEditCount, "editModeBaseBegin must not run when contribution fails");
    }

    @Test
    void previewBakeContainsAfterBakeRefreshFailureAndStillNotifiesCommitted() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);
        host.activeTabIsAnimation = true;
        host.sceneDocA.completePack.failUpdateProject = true;

        final ParameterControllers.PreviewBakeResult result = sceneA.previewBakeParameterControllers();
        assertTrue(result.succeeded());
        assertEquals(1, host.committedNotifications.size());
    }

    @Test
    void setParameterKeyframesVerifiesBatchWithSingleKeyframeFramesReadPerAttribute() {
        final FakeTimelineParamCtrlHost host = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final FakeModelTrack modelTrack1 = (FakeModelTrack) host.sceneA.rootTrack.children.get(0);
        final FakeParameterEffect paramEffect = new FakeParameterEffect();
        final FakeAttrF attrX = new FakeAttrF("live2dParam_ParamAngleX", 0f);
        final FakeAttrF attrY = new FakeAttrF("live2dParam_ParamAngleY", 0f);
        final FakeAttrF attrZ = new FakeAttrF("live2dParam_ParamAngleZ", 0f);
        attrX.track = modelTrack1;
        attrY.track = modelTrack1;
        attrZ.track = modelTrack1;
        paramEffect.attrs.add(attrX);
        paramEffect.attrs.add(attrY);
        paramEffect.attrs.add(attrZ);
        modelTrack1.effects.add(paramEffect);

        final AnimationScene sceneA = host.timelineAccess().scene(host.sceneA, host.fileContent);
        final AnimationTrack track = sceneA.parameterControllerTracks().get(0);

        final Map<Integer, Double> framesX = new LinkedHashMap<>();
        final Map<Integer, Double> framesY = new LinkedHashMap<>();
        for (int f = 1; f <= 30; f++) {
            framesX.put(f, f * 0.02);
            framesY.put(f, 1.0 - f * 0.02);
        }
        final Map<ParameterId, Map<Integer, Double>> batch = new LinkedHashMap<>();
        batch.put(new ParameterId("ParamAngleX"), framesX);
        batch.put(new ParameterId("ParamAngleY"), framesY);
        batch.put(new ParameterId("ParamAngleZ"), Map.of());

        final int callsBeforeX = attrX.keyFramesCalls;
        final int callsBeforeY = attrY.keyFramesCalls;
        final int callsBeforeZ = attrZ.keyFramesCalls;

        final int written = track.setParameterKeyframes(batch, OptionalInt.empty());

        assertEquals(60, written);
        assertEquals(0.60, ((Number) attrX.getValueAt(30)).doubleValue(), 1e-4);
        assertEquals(0.40, ((Number) attrY.getValueAt(30)).doubleValue(), 1e-4);
        assertEquals(1, attrX.keyFramesCalls - callsBeforeX);
        assertEquals(1, attrY.keyFramesCalls - callsBeforeY);
        assertEquals(0, attrZ.keyFramesCalls - callsBeforeZ);
    }

    @Test
    void setParameterKeyframesVerificationFailsOnMissingFrameOrValueMismatch() {
        // Case 1: missing target frame
        final FakeTimelineParamCtrlHost missingHost = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final FakeModelTrack missingTrack = (FakeModelTrack) missingHost.sceneA.rootTrack.children.get(0);
        final FakeParameterEffect missingEffect = new FakeParameterEffect();
        final FakeAttrF missingAttr = new FakeAttrF("live2dParam_ParamAngleX", 0f);
        missingAttr.track = missingTrack;
        missingAttr.dropFrameOnSet = 10;
        missingEffect.attrs.add(missingAttr);
        missingTrack.effects.add(missingEffect);

        final AnimationTrack trackMissing = missingHost
                .timelineAccess()
                .scene(missingHost.sceneA, missingHost.fileContent)
                .parameterControllerTracks()
                .get(0);
        final IllegalStateException missingEx = assertThrows(
                IllegalStateException.class,
                () -> trackMissing.setParameterKeyframes(
                        Map.of(new ParameterId("ParamAngleX"), Map.of(5, 0.25, 10, 0.5)), OptionalInt.empty()));
        assertTrue(missingEx.getMessage().contains("postcondition failed"));

        // Case 2: value mismatch
        final FakeTimelineParamCtrlHost mismatchHost = new FakeTimelineParamCtrlHost(VersionProfile.CUBISM_5_3);
        final FakeModelTrack mismatchTrack = (FakeModelTrack) mismatchHost.sceneA.rootTrack.children.get(0);
        final FakeParameterEffect mismatchEffect = new FakeParameterEffect();
        final FakeAttrF mismatchAttr = new FakeAttrF("live2dParam_ParamAngleX", 0f);
        mismatchAttr.track = mismatchTrack;
        mismatchAttr.corruptFrameOnSet = 10;
        mismatchAttr.corruptDelta = 0.25;
        mismatchEffect.attrs.add(mismatchAttr);
        mismatchTrack.effects.add(mismatchEffect);

        final AnimationTrack trackMismatch = mismatchHost
                .timelineAccess()
                .scene(mismatchHost.sceneA, mismatchHost.fileContent)
                .parameterControllerTracks()
                .get(0);
        final IllegalStateException mismatchEx = assertThrows(
                IllegalStateException.class,
                () -> trackMismatch.setParameterKeyframes(
                        Map.of(new ParameterId("ParamAngleX"), Map.of(5, 0.25, 10, 0.5)), OptionalInt.empty()));
        assertTrue(mismatchEx.getMessage().contains("postcondition failed"));
    }

    private static final class StubCoordinatorHost implements EditorAuthoringTransactionCoordinator.Host {
        private final AtomicInteger counter = new AtomicInteger();

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return HistorySnapshot.unavailable();
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return new Object();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {}

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement> requirements) {}

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-" + counter.incrementAndGet());
        }
    }

    // ------------------------------------------------------------------
    // Fake host model implementing Cubism timeline + paramCtrl structures
    // ------------------------------------------------------------------

    public static final class FakeGuid {
        final String value;

        public FakeGuid(final String value) {
            this.value = value;
        }

        public String getGuidString() {
            return value;
        }

        @Override
        public String toString() {
            return value;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof FakeGuid other && value.equals(other.value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }
    }

    public static final class FakeId {
        final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getString() {
            return value;
        }

        @Override
        public String toString() {
            return value;
        }
    }

    public enum FakeCurveType {
        LINEAR,
        BEZIER,
        STEPPED,
        INVERSE_STEPPED
    }

    public enum FakeAssessorMode {
        AUTO,
        MANUAL
    }

    public static final class FakeKey {
        int frame;
        float value;
        FakeCurveType curveType;

        public FakeKey(final int frame, final float value, final FakeCurveType curveType) {
            this.frame = frame;
            this.value = value;
            this.curveType = curveType;
        }

        public int getFrame() {
            return frame;
        }

        public float getValue() {
            return value;
        }

        public FakeCurveType getCurveType() {
            return curveType;
        }
    }

    public static final class FakeMutableSequence {
        final Map<Integer, FakeCurveType> curveTypes = new LinkedHashMap<>();

        public FakeCurveType getCurveType(final int frame) {
            return curveTypes.getOrDefault(frame, FakeCurveType.LINEAR);
        }

        public void setCurveType(final int frame, final FakeCurveType type) {
            curveTypes.put(frame, type);
        }

        public Object getPoint(final int frame) {
            return null;
        }
    }

    public static final class FakeAttrF {
        final FakeGuid guid;
        final FakeId id;
        final String name;
        final List<FakeKey> keys = new ArrayList<>();
        final FakeMutableSequence sequence = new FakeMutableSequence();
        FakeTrack track;
        int keyFramesCalls;
        Integer dropFrameOnSet;
        Integer corruptFrameOnSet;
        double corruptDelta;

        FakeAttrF(final String id, final float initialValue) {
            this.guid = new FakeGuid(id + "-guid");
            this.id = new FakeId(id);
            this.name = id;
            this.keys.add(new FakeKey(0, initialValue, FakeCurveType.LINEAR));
            this.sequence.curveTypes.put(0, FakeCurveType.LINEAR);
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public boolean isActive() {
            return true;
        }

        public boolean isEditable() {
            return true;
        }

        public FakeTrack getTrack() {
            return track;
        }

        public boolean isReadOnly() {
            return false;
        }

        public int[] getKeyFrames() {
            keyFramesCalls++;
            final int[] frames = new int[keys.size()];
            for (int i = 0; i < keys.size(); i++) {
                frames[i] = keys.get(i).frame;
            }
            return frames;
        }

        public Object getValueAt(final int frame) {
            for (final FakeKey k : keys) {
                if (k.frame == frame) {
                    return k.value;
                }
            }
            return 0f;
        }

        public FakeMutableSequence getValueData() {
            return sequence;
        }

        public void setValueAuto(final int frame, final double value) {
            if (dropFrameOnSet != null && dropFrameOnSet == frame) {
                return;
            }
            final double targetValue =
                    corruptFrameOnSet != null && corruptFrameOnSet == frame ? value + corruptDelta : value;
            keys.removeIf(k -> k.frame == frame);
            keys.add(new FakeKey(frame, (float) targetValue, sequence.getCurveType(frame)));
        }

        public float getMinValue() {
            return 0f;
        }

        public float getMaxValue() {
            return 1f;
        }

        public float getDefaultValue() {
            return 1f;
        }

        public List<FakeKey> getKeys() {
            return keys;
        }

        public float getValue(final float frame) {
            return keys.isEmpty() ? 1f : keys.get(keys.size() - 1).value;
        }

        public void setKey(final int frame, final float value, final FakeCurveType curveType) {
            keys.removeIf(k -> k.frame == frame);
            keys.add(new FakeKey(frame, value, curveType));
            sequence.curveTypes.put(frame, curveType);
        }
    }

    public static final class FakeFloat2D {
        float x;
        float y;

        public FakeFloat2D(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }

        public void set(final float x, final float y) {
            this.x = x;
            this.y = y;
        }
    }

    public abstract static class FakePoint {
        final FakeGuid guid;

        protected FakePoint(final String guid) {
            this.guid = new FakeGuid(guid);
        }

        public FakeGuid guid() {
            return guid;
        }

        public boolean canUseEffector() {
            return true;
        }
    }

    public static final class FakeInstantDragPoint extends FakePoint {
        final FakeFloat2D canvasPos;

        public FakeInstantDragPoint(final FakeFloat2D pos) {
            super("pt-" + System.nanoTime());
            this.canvasPos = new FakeFloat2D(pos.x, pos.y);
        }

        public FakeFloat2D canvasPos() {
            return canvasPos;
        }
    }

    public static class FakeMarker {
        final FakeGuid guid;
        FakeGuid trackGuid = new FakeGuid("track-model-1");
        String name;
        boolean enabled = true;
        boolean targetTracking = false;
        boolean standAlone = true;
        FakeGuid pointGuid;
        final List<FakeId> targetParams = new ArrayList<>();
        FakeAssessorMode assessorMode = FakeAssessorMode.AUTO;

        public FakeMarker() {
            this("ctrl-auto-" + System.nanoTime(), "Auto", List.of());
        }

        public FakeMarker(final FakeGuid trackGuid, final FakePoint point, final String name) {
            this("ctrl-single-" + System.nanoTime(), name, List.of());
            this.trackGuid = trackGuid;
            this.pointGuid = point == null ? null : point.guid;
        }

        FakeMarker(final String guid, final String name, final List<String> params) {
            this.guid = new FakeGuid(guid);
            this.name = name;
            for (final String p : params) {
                this.targetParams.add(new FakeId(p));
            }
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeGuid getTrackGuid() {
            return trackGuid;
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isTargetTracking() {
            return targetTracking;
        }

        public List<FakeId> getTargetParams() {
            return targetParams;
        }

        public void setTargetParams(final List<FakeId> params) {
            targetParams.clear();
            targetParams.addAll(params);
        }

        public FakeAssessorMode getAssessorMode() {
            return assessorMode;
        }

        public boolean isStandAlone() {
            return standAlone;
        }

        public void setStandAlone(final boolean standAlone) {
            this.standAlone = standAlone;
        }

        public FakeGuid getPointGuid() {
            return pointGuid;
        }

        public Object setPointGuid(final FakeGuid next) {
            this.pointGuid = next;
            return new FakeSimpleUndo("setPointGuid", this, null);
        }

        public List<FakeGuid> getPointGuids() {
            return pointGuid == null ? List.of() : List.of(pointGuid);
        }

        public Object getTargetAssessor() {
            return null;
        }

        public Object setTargetAssessor(final Object assessor) {
            return null;
        }

        public Object getPointColor() {
            return null;
        }

        public void addOrRemoveControlParam(final FakeId paramId, final boolean add) {
            if (add) {
                if (targetParams.stream().noneMatch(p -> p.value.equals(paramId.value))) {
                    targetParams.add(paramId);
                }
            } else {
                targetParams.removeIf(p -> p.value.equals(paramId.value));
            }
        }
    }

    public static final class FakeLineMarker extends FakeMarker {
        FakeGuid startPointGuid;
        FakeGuid endPointGuid;

        public FakeLineMarker() {
            super("ctrl-line-" + System.nanoTime(), "Line", List.of());
        }

        public FakeLineMarker(final FakeGuid trackGuid, final FakePoint start, final FakePoint end, final String name) {
            super("ctrl-line-" + System.nanoTime(), name, List.of());
            this.trackGuid = trackGuid;
            this.startPointGuid = start == null ? null : start.guid;
            this.endPointGuid = end == null ? null : end.guid;
        }

        public FakeGuid getStartPointGuid() {
            return startPointGuid;
        }

        public FakeGuid getEndPointGuid() {
            return endPointGuid;
        }

        public Object setStartPointGuid(final FakeGuid guid) {
            this.startPointGuid = guid;
            return new FakeSimpleUndo("setStartPointGuid", this, null);
        }

        public Object setEndPointGuid(final FakeGuid guid) {
            this.endPointGuid = guid;
            return new FakeSimpleUndo("setEndPointGuid", this, null);
        }

        @Override
        public List<FakeGuid> getPointGuids() {
            final List<FakeGuid> out = new ArrayList<>();
            if (startPointGuid != null) {
                out.add(startPointGuid);
            }
            if (endPointGuid != null) {
                out.add(endPointGuid);
            }
            return out;
        }
    }

    public static final class FakeParamCtrlGroup {
        final FakeGuid headGuid;
        final List<FakeMarker> markers = new ArrayList<>();

        FakeParamCtrlGroup(final FakeMarker head) {
            this.headGuid = head.guid;
            this.markers.add(head);
        }

        public FakeGuid getHeadGuid() {
            return headGuid;
        }

        public List<FakeMarker> getMarkers() {
            return markers;
        }
    }

    public static final class FakeGroupSet {
        final List<FakeMarker> markers = new ArrayList<>();
        final List<FakeParamCtrlGroup> groups = new ArrayList<>();
        final List<FakePoint> points = new ArrayList<>();

        void addInitial(final FakeMarker m) {
            markers.add(m);
            groups.add(new FakeParamCtrlGroup(m));
        }

        public List<FakeMarker> getAllMarkers() {
            return markers;
        }

        public List<FakeParamCtrlGroup> getGroups() {
            return groups;
        }

        public FakeParamCtrlGroup getGroup(final FakeGuid headGuid) {
            for (final FakeParamCtrlGroup g : groups) {
                if (g.headGuid.equals(headGuid)) {
                    return g;
                }
            }
            return null;
        }

        public Object addMarker(final FakeMarker m) {
            markers.add(m);
            groups.add(new FakeParamCtrlGroup(m));
            return new FakeSimpleUndo("addMarker", this, null);
        }

        public Object removeMarker(final FakeMarker m) {
            markers.remove(m);
            groups.removeIf(g -> g.headGuid.equals(m.guid));
            return new FakeSimpleUndo("removeMarker", this, null);
        }

        public List<FakePoint> getPoints() {
            return points;
        }

        public Object addPoint(final FakePoint pt) {
            points.add(pt);
            return new FakeSimpleUndo("addPoint", this, null);
        }

        public Object removePoint(final FakePoint pt) {
            points.remove(pt);
            return new FakeSimpleUndo("removePoint", this, null);
        }

        public FakePoint getPoint(final FakeGuid guid) {
            if (guid == null) {
                return null;
            }
            for (final FakePoint pt : points) {
                if (guid.equals(pt.guid)) {
                    return pt;
                }
            }
            return null;
        }

        public void setDirty() {}
    }

    public static final class FakeMvParamCtrlGroup {
        public FakeGuid headParamCtrlGuid;
        public boolean isExpanded = true;

        FakeMvParamCtrlGroup(final FakeGuid headGuid) {
            this.headParamCtrlGuid = headGuid;
        }
    }

    public static final class FakeEffectManager {
        final List<Object> effects;

        FakeEffectManager(final List<Object> effects) {
            this.effects = effects;
        }

        public Object[] getEffects() {
            return effects.toArray();
        }
    }

    public static final class FakeMarkerType {}

    public static class FakeEffect {
        final FakeId effectId;
        final boolean active = true;
        final String name;
        final List<FakeAttrF> attrs = new ArrayList<>();

        FakeEffect(final String id, final String name) {
            this.effectId = new FakeId(id);
            this.name = name;
        }

        public FakeId getId() {
            return effectId;
        }

        public boolean isActive() {
            return active;
        }

        public String getName() {
            return name;
        }

        public Object[] getAttrs() {
            return attrs.toArray();
        }
    }

    public static final class FakeParameterEffect extends FakeEffect {
        FakeParameterEffect() {
            super("Parameter", "Parameter");
        }
    }

    public static final class FakeParamCtrlGroupsEffect extends FakeEffect {
        public static final String PARAM_CTRL_GROUP_BLEND_ATTR_ID = "ParamCtrlGroup_Blend_";
        final List<FakeMvParamCtrlGroup> mvGroups = new ArrayList<>();
        final Map<String, FakeAttrF> blendAttrsByHead = new LinkedHashMap<>();

        FakeParamCtrlGroupsEffect() {
            super("ParamCtrlGroups", "ParamCtrlGroups");
        }

        @Override
        public String getName() {
            return super.getName();
        }

        public List<FakeMvParamCtrlGroup> getParamCtrlGroupList() {
            return mvGroups;
        }

        public FakeAttrF findParamCtrlGroupBlendAttr(final FakeParamCtrlGroup group) {
            if (group == null) {
                return null;
            }
            return blendAttrsByHead.get(group.headGuid.value);
        }

        public void moveParamCtrlMarkerAttr(final FakeAttrF attr, final int index) {}

        public Object addMarkerAttrs(final FakeMarker marker) {
            return new FakeSimpleUndo("addMarkerAttrs", this, null);
        }

        public Object removeMarkerAttrs(final FakeMarker marker) {
            return new FakeSimpleUndo("removeMarkerAttrs", this, null);
        }
    }

    public static class FakeTrack {
        final FakeGuid guid;
        final String name;
        final List<Object> effects = new ArrayList<>();
        final FakeEffectManager effectManager = new FakeEffectManager(effects);

        FakeTrack(final String guid, final String name) {
            this.guid = new FakeGuid(guid);
            this.name = name;
        }

        public FakeEffectManager getEffectManager() {
            return effectManager;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public int getStart() {
            return 0;
        }

        public int getDuration() {
            return 60;
        }

        public boolean isVisible() {
            return true;
        }

        public boolean isEditable() {
            return true;
        }

        public boolean isMuted() {
            return false;
        }

        public boolean isRepeat() {
            return false;
        }

        public boolean isGuide() {
            return false;
        }

        public int[] getKeyFrames() {
            return new int[0];
        }

        public Map<Integer, String> getUserData() {
            return Map.of();
        }

        public List<Object> getEffects() {
            return effects;
        }
    }

    public interface FakeParamCtrlSupportedTrack {
        FakeGroupSet getParamCtrlGroupSet();

        FakeParamCtrlGroupsEffect getParamCtrlGroupsEffect();
    }

    public static final class FakeModelSource {
        final FakeGuid guid;
        final List<FakeScene> linkedScenes = new ArrayList<>();

        FakeModelSource(final String guid) {
            this.guid = new FakeGuid(guid);
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public List<FakeScene> getLinkedScenes() {
            return linkedScenes;
        }
    }

    public static final class FakeModelTrack extends FakeTrack implements FakeParamCtrlSupportedTrack {
        final FakeModelSource modelSource;
        final FakeGroupSet groupSet = new FakeGroupSet();

        FakeModelTrack(final String guid, final String name, final FakeModelSource modelSource) {
            super(guid, name);
            this.modelSource = modelSource;
        }

        public FakeModelSource getModel() {
            return modelSource;
        }

        @Override
        public FakeGroupSet getParamCtrlGroupSet() {
            return groupSet;
        }

        @Override
        public FakeParamCtrlGroupsEffect getParamCtrlGroupsEffect() {
            for (final Object eff : effects) {
                if (eff instanceof FakeParamCtrlGroupsEffect pc) {
                    return pc;
                }
            }
            return null;
        }
    }

    public static final class FakeMoc3Track extends FakeTrack implements FakeParamCtrlSupportedTrack {
        final FakeGroupSet groupSet = new FakeGroupSet();

        FakeMoc3Track(final String guid, final String name) {
            super(guid, name);
        }

        @Override
        public FakeGroupSet getParamCtrlGroupSet() {
            return groupSet;
        }

        @Override
        public FakeParamCtrlGroupsEffect getParamCtrlGroupsEffect() {
            for (final Object eff : effects) {
                if (eff instanceof FakeParamCtrlGroupsEffect pc) {
                    return pc;
                }
            }
            return null;
        }
    }

    public static final class FakeImageTrack extends FakeTrack {
        FakeImageTrack(final String guid, final String name) {
            super(guid, name);
        }
    }

    public static final class FakeGroupTrack extends FakeTrack {
        final List<FakeTrack> children = new ArrayList<>();

        FakeGroupTrack(final String guid, final String name) {
            super(guid, name);
        }

        public List<FakeTrack> getChildren() {
            return children;
        }
    }

    public static final class FakeCalcOrderEntry {
        final FakeGuid trackGuid;
        final FakeGuid headGuid;
        boolean enabled;

        public FakeCalcOrderEntry(final FakeGuid trackGuid, final FakeGuid headGuid, final boolean enabled) {
            this.trackGuid = trackGuid;
            this.headGuid = headGuid;
            this.enabled = enabled;
        }

        public FakeGuid getTrackGuid() {
            return trackGuid;
        }

        public FakeGuid getHeadGuid() {
            return headGuid;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }

        public FakeParamCtrlGroup groupFromScene(final FakeScene scene) {
            final FakeTrack t = scene.getParamCtrlTrackSource(trackGuid);
            if (t instanceof FakeParamCtrlSupportedTrack st) {
                return st.getParamCtrlGroupSet().getGroup(headGuid);
            }
            return null;
        }
    }

    public static final class FakeCalcOrderSet {
        final List<FakeCalcOrderEntry> entries;

        FakeCalcOrderSet(final List<FakeCalcOrderEntry> entries) {
            this.entries = entries;
        }

        public List<FakeCalcOrderEntry> getList() {
            return entries;
        }

        public void setList(final List<FakeCalcOrderEntry> next) {
            entries.clear();
            entries.addAll(next);
        }

        public void refresh(final FakeScene scene) {}

        public Object createUndo() {
            return new FakeSimpleUndo("calcOrderUndo", this, null);
        }
    }

    public static final class FakeMovieInfo {
        public int getStartFrame() {
            return 0;
        }

        public int getDuration() {
            return 60;
        }

        public float getFps() {
            return 30f;
        }

        public int getWidth() {
            return 1920;
        }

        public int getHeight() {
            return 1080;
        }

        public boolean isLoopMotion() {
            return false;
        }

        public int getWorkspaceStart() {
            return 0;
        }

        public int getWorkspaceEnd() {
            return 60;
        }
    }

    public interface FakeParamCtrlTrackProvider {
        List<FakeTrack> getAllParamCtrlTrackSource();

        FakeTrack getParamCtrlTrackSource(FakeGuid guid);
    }

    public static final class FakeScene implements FakeParamCtrlTrackProvider {
        final FakeGuid guid;
        final String name;
        final FakeMovieInfo movieInfo = new FakeMovieInfo();
        final FakeGroupTrack rootTrack = new FakeGroupTrack("root", "Root");
        final List<FakeCalcOrderEntry> calcOrder = new ArrayList<>();
        final FakeCalcOrderSet calcOrderSet = new FakeCalcOrderSet(calcOrder);

        FakeScene(final String guid, final String name) {
            this.guid = new FakeGuid(guid);
            this.name = name;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public String getSceneName() {
            return name;
        }

        public String getTag() {
            return null;
        }

        public Map<Integer, String> getMarker() {
            return Map.of();
        }

        public FakeMovieInfo getMovieInfo() {
            return movieInfo;
        }

        public FakeGroupTrack getRootTrack() {
            return rootTrack;
        }

        public List<FakeCalcOrderEntry> getCalcOrder() {
            return calcOrder;
        }

        public FakeCalcOrderSet getCalcOrderSet() {
            return calcOrderSet;
        }

        public void setCalcOrder(final List<FakeCalcOrderEntry> next) {
            calcOrder.clear();
            calcOrder.addAll(next);
        }

        @Override
        public List<FakeTrack> getAllParamCtrlTrackSource() {
            final List<FakeTrack> result = new ArrayList<>();
            for (final FakeTrack t : rootTrack.children) {
                if (t instanceof FakeParamCtrlSupportedTrack) {
                    result.add(t);
                }
            }
            return result;
        }

        @Override
        public FakeTrack getParamCtrlTrackSource(final FakeGuid targetGuid) {
            for (final FakeTrack t : rootTrack.children) {
                if (t instanceof FakeParamCtrlSupportedTrack && t.guid.equals(targetGuid)) {
                    return t;
                }
            }
            return null;
        }
    }

    public abstract static class FakeUndoable {
        final List<Object> listeners = new ArrayList<>();

        public boolean addListener(final Object listener) {
            listeners.add(listener);
            return true;
        }
    }

    public static final class FakeEdit extends FakeUndoable {
        final List<Object> undos = new ArrayList<>();
        int groupUndoCount;
        FakeSceneDoc owner;

        public boolean addUndo(final Object undo, final boolean flag) {
            undos.add(undo);
            return true;
        }

        public void groupUndo() {
            groupUndoCount++;
            if (owner != null && owner.eventLog != null) {
                owner.eventLog.add("groupUndo");
            }
        }
    }

    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    public static final class FakeArrayList<E> extends ArrayList<E> {
        public FakeArrayList(final java.util.Collection<? extends E> items) {
            super(items);
        }
    }

    public static final class FakeSimpleUndo extends FakeUndoable {
        public FakeSimpleUndo(final String label, final Object target, final Object extra) {}
    }

    public static final class FakeCompletePack {
        int repaintCanvasCount;
        int updateProjectCount;
        boolean failUpdateProject;

        public void repaintCanvas(final boolean immediate) {
            repaintCanvasCount++;
        }

        public void updateProject() {
            updateProjectCount++;
            if (failUpdateProject) {
                throw new IllegalStateException("Simulated post-bake completePack refresh failure");
            }
        }
    }

    public static final class FakeSceneDoc {
        final FakeScene scene;
        final FakeCompletePack completePack = new FakeCompletePack();
        final FakeEdit edit = new FakeEdit();
        List<String> eventLog;
        int getCurrentEditModeCount;
        int beginEditCount;
        int endEditCommitCount;
        int endEditAbortCount;
        int updateModifiedCount;

        FakeSceneDoc(final FakeScene scene) {
            this.scene = scene;
            this.edit.owner = this;
        }

        public FakeScene getSceneSource() {
            return scene;
        }

        public int getWidth() {
            return scene.movieInfo.getWidth();
        }

        public int getHeight() {
            return scene.movieInfo.getHeight();
        }

        public FakeCompletePack getCompletePack() {
            return completePack;
        }

        public FakeEdit beginEdit(final String label) {
            beginEditCount++;
            return edit;
        }

        public FakeSceneDoc getCurrentEditMode() {
            getCurrentEditModeCount++;
            return this;
        }

        public void endEdit(final boolean cancel, final Object ignored) {
            if (cancel) {
                endEditAbortCount++;
                if (eventLog != null) {
                    eventLog.add("endEdit:abort");
                }
            } else {
                endEditCommitCount++;
                if (eventLog != null) {
                    eventLog.add("endEdit:commit");
                }
            }
        }

        public void updateModified() {
            updateModifiedCount++;
        }
    }

    public static final class FakeAnimation {
        final List<FakeScene> scenes = new ArrayList<>();

        public List<FakeScene> getScenes() {
            return scenes;
        }
    }

    public static final class FakeProject {
        final List<Object> children = new ArrayList<>();

        public List<Object> getChildren() {
            return children;
        }
    }

    public static final class FakeAppController {
        public static FakeAppController INSTANCE;
        final FakeProject currentProject = new FakeProject();

        public static FakeAppController getInstance() {
            return INSTANCE;
        }

        public FakeProject getCurrentProject() {
            return currentProject;
        }
    }

    public static final class FakeFileContent {
        final List<FakeSceneDoc> sceneDocs = new ArrayList<>();
        final FakeAnimation animation = new FakeAnimation();

        public List<FakeSceneDoc> getSceneDocs() {
            return sceneDocs;
        }

        public FakeAnimation getAnimation() {
            return animation;
        }
    }

    public static final class FakeBakeUtils {
        public static FakeBakeUtils INSTANCE;
        final FakeTimelineParamCtrlHost host;
        boolean nextBakeResult = true;

        public FakeBakeUtils() {
            this.host = null;
        }

        FakeBakeUtils(final FakeTimelineParamCtrlHost host) {
            this.host = host;
        }

        public List<FakeCalcOrderEntry> bakeGroups(final FakeScene scene) {
            final List<FakeCalcOrderEntry> result = new ArrayList<>();
            for (final FakeCalcOrderEntry e : scene.calcOrder) {
                if (e.enabled) {
                    result.add(e);
                }
            }
            return result;
        }

        public boolean previewBake(final FakeScene scene, final List<FakeParamCtrlGroup> groups, final boolean flag) {
            if (host != null) {
                host.lastBakedSceneGuid = scene.guid.value;
            }
            if (flag) {
                throw new AssertionError("Permanent bake must pass Boolean.FALSE (headless synchronous path)");
            }
            return nextBakeResult;
        }

        public void clearPreviewCache(final FakeScene scene) {}

        public boolean hasPreviewCacheForFrame(final FakeScene scene, final int frame) {
            return frame == 0;
        }

        public Object refreshPreviewCacheFrame(final Object sceneInstance, final int frame) {
            return new Object();
        }

        public Object activeFrame() {
            return new Object();
        }

        public String exportJson(final Object groupSet) {
            return "{}";
        }

        public Object importJson(final Object groupSet, final String json) {
            if (groupSet instanceof FakeGroupSet gs) {
                gs.addMarker(new FakeMarker("ctrl-imported-" + System.nanoTime(), "ImportedCtrl", List.of()));
            }
            return new FakeSimpleUndo("importJson", groupSet, null);
        }
    }

    private static final class FakeTimelineParamCtrlHost {
        final VersionProfile profile;
        final FakeModelSource modelSource1 = new FakeModelSource("model-guid-1");
        final FakeModelSource modelSource2 = new FakeModelSource("model-guid-2");
        final FakeScene sceneA = new FakeScene("scene-a", "SceneA");
        final FakeScene sceneB = new FakeScene("scene-b", "SceneB");
        final FakeFileContent fileContent = new FakeFileContent();
        final FakeSceneDoc sceneDocA;
        final FakeSceneDoc sceneDocB;
        final List<String> committedNotifications = new ArrayList<>();
        boolean activeTabIsAnimation = false;
        boolean authorizeTimelineWriteEnvelope = true;
        int modelingUndoCount;
        int modelingDirtyCount;
        String lastBakedSceneGuid;

        FakeTimelineParamCtrlHost(final VersionProfile profile) {
            this.profile = profile;
            FakeBakeUtils.INSTANCE = new FakeBakeUtils(this);
            FakeAppController.INSTANCE = new FakeAppController();
            FakeAppController.INSTANCE.currentProject.children.add(fileContent);
            fileContent.animation.scenes.add(sceneA);
            fileContent.animation.scenes.add(sceneB);

            // Scene A: 2 LIVE2D_MODEL tracks + 1 MOC3 track + 1 IMAGE track
            final FakeModelTrack modelTrack1 = new FakeModelTrack("track-model-1", "ModelTrack1", modelSource1);
            final FakeMarker m1 = new FakeMarker("ctrl-m1", "HeadAimM1", List.of("ParamAngleX"));
            modelTrack1.groupSet.addInitial(m1);
            final FakeParamCtrlGroupsEffect eff1 = new FakeParamCtrlGroupsEffect();
            final FakeAttrF markerAttr1 = new FakeAttrF("ParamCtrlMarker_ctrl-m1", 0f);
            final FakeAttrF blendAttr1 = new FakeAttrF("ParamCtrlGroup_Blend_ctrl-m1", 1.0f);
            markerAttr1.track = modelTrack1;
            blendAttr1.track = modelTrack1;
            eff1.attrs.add(markerAttr1);
            eff1.attrs.add(blendAttr1);
            eff1.mvGroups.add(new FakeMvParamCtrlGroup(m1.guid));
            eff1.blendAttrsByHead.put(m1.guid.value, blendAttr1);
            modelTrack1.effects.add(eff1);

            final FakeModelTrack modelTrack2 = new FakeModelTrack("track-model-2", "ModelTrack2", modelSource2);
            final FakeMarker m2 = new FakeMarker("ctrl-m2", "HeadAimM2", List.of("ParamAngleY"));
            modelTrack2.groupSet.addInitial(m2);

            final FakeMoc3Track moc3Track = new FakeMoc3Track("track-moc3-1", "Moc3Track1");
            final FakeMarker m3 = new FakeMarker("ctrl-moc3", "Moc3Ctrl", List.of("ParamBodyAngleX"));
            moc3Track.groupSet.addInitial(m3);

            final FakeImageTrack imageTrack = new FakeImageTrack("track-image-1", "BgImage");

            sceneA.rootTrack.children.addAll(List.of(modelTrack1, modelTrack2, moc3Track, imageTrack));
            sceneA.calcOrder.add(new FakeCalcOrderEntry(modelTrack1.guid, m1.guid, true));
            sceneA.calcOrder.add(new FakeCalcOrderEntry(modelTrack2.guid, m2.guid, true));
            sceneA.calcOrder.add(new FakeCalcOrderEntry(moc3Track.guid, m3.guid, true));

            // Scene B: 1 LIVE2D_MODEL track
            final FakeModelTrack sceneBTrack = new FakeModelTrack("track-b-1", "SceneBTrack", modelSource1);
            final FakeMarker mb = new FakeMarker("ctrl-b1", "SceneBCtrl", List.of("ParamAngleZ"));
            sceneBTrack.groupSet.addInitial(mb);
            sceneB.rootTrack.children.add(sceneBTrack);
            sceneB.calcOrder.add(new FakeCalcOrderEntry(sceneBTrack.guid, mb.guid, true));

            modelSource1.linkedScenes.add(sceneA);
            modelSource1.linkedScenes.add(sceneB);
            modelSource2.linkedScenes.add(sceneA);

            this.sceneDocA = new FakeSceneDoc(sceneA);
            this.sceneDocB = new FakeSceneDoc(sceneB);
            fileContent.sceneDocs.add(sceneDocA);
            fileContent.sceneDocs.add(sceneDocB);
        }

        private EditorModelGuard modelingDocumentGuard() {
            return (id, m) -> {
                if (activeTabIsAnimation) {
                    throw new IllegalStateException("The active Cubism document is not a modeling document.");
                }
            };
        }

        EditorTimelineAccessCore accessCore(final EditorAuthoringTransactionCoordinator coordinator) {
            final VerifiedMemberResolver resolver = resolver();
            return new EditorTimelineAccessCore(
                    resolver,
                    modelingDocumentGuard(),
                    "model-1",
                    modelSource1,
                    coordinator,
                    modelingAuthoringRuntime(resolver));
        }

        private PhysicsAuthoringRuntime modelingAuthoringRuntime(final VerifiedMemberResolver resolver) {
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter modelingWriter = write -> {
                if (activeTabIsAnimation) {
                    throw new IllegalStateException("The active Cubism document is not a modeling document.");
                }
                modelingUndoCount++;
                modelingDirtyCount++;
            };
            return new PhysicsAuthoringRuntime(
                    modelingWriter, resolver, (subject, label) -> committedNotifications.add(subject + "|" + label));
        }

        EditorAnimationTimelineAccess timelineAccess() {
            final VerifiedMemberResolver resolver = resolver();
            return new EditorAnimationTimelineAccess(
                    resolver,
                    modelingDocumentGuard(),
                    "model-1",
                    modelSource1,
                    null,
                    modelingAuthoringRuntime(resolver));
        }

        VerifiedMemberResolver resolver() {
            final List<StaticSelector> selectors = new ArrayList<>();
            final Map<String, List<String>> capEvidence = new LinkedHashMap<>();

            // --- Timeline read + edit selectors ---
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-source.class", EditorTestFixtures.internal(FakeScene.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.scene-name",
                    FakeScene.class,
                    "getSceneName",
                    "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.guid",
                    FakeScene.class,
                    "getGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.tag", FakeScene.class, "getTag", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.marker", FakeScene.class, "getMarker", "()Ljava/util/Map;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.movie-info",
                    FakeScene.class,
                    "getMovieInfo",
                    "()L" + EditorTestFixtures.internal(FakeMovieInfo.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.root-track",
                    FakeScene.class,
                    "getRootTrack",
                    "()L" + EditorTestFixtures.internal(FakeGroupTrack.class) + ";"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.movie-info.class", EditorTestFixtures.internal(FakeMovieInfo.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.start-frame", FakeMovieInfo.class, "getStartFrame", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.duration", FakeMovieInfo.class, "getDuration", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.fps", FakeMovieInfo.class, "getFps", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.width", FakeMovieInfo.class, "getWidth", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.height", FakeMovieInfo.class, "getHeight", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.loop-motion", FakeMovieInfo.class, "isLoopMotion", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.workspace-start", FakeMovieInfo.class, "getWorkspaceStart", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.workspace-end", FakeMovieInfo.class, "getWorkspaceEnd", "()I"));

            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-source.class", EditorTestFixtures.internal(FakeTrack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.guid",
                    FakeTrack.class,
                    "getGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.name", FakeTrack.class, "getName", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.start", FakeTrack.class, "getStart", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.duration", FakeTrack.class, "getDuration", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.visible", FakeTrack.class, "isVisible", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.editable", FakeTrack.class, "isEditable", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.mute", FakeTrack.class, "isMuted", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.repeat", FakeTrack.class, "isRepeat", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.guide", FakeTrack.class, "isGuide", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.key-frames", FakeTrack.class, "getKeyFrames", "()[I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.user-data", FakeTrack.class, "getUserData", "()Ljava/util/Map;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.effect-manager",
                    FakeTrack.class,
                    "getEffectManager",
                    "()L" + EditorTestFixtures.internal(FakeEffectManager.class) + ";"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.effect-manager.class", EditorTestFixtures.internal(FakeEffectManager.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect-manager.effects",
                    FakeEffectManager.class,
                    "getEffects",
                    "()[Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.effects", FakeTrack.class, "getEffects", "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-group.class", EditorTestFixtures.internal(FakeGroupTrack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-group.children",
                    FakeGroupTrack.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-model.class", EditorTestFixtures.internal(FakeModelTrack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.model",
                    FakeModelTrack.class,
                    "getModel",
                    "()L" + EditorTestFixtures.internal(FakeModelSource.class) + ";"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-moc3.class", EditorTestFixtures.internal(FakeMoc3Track.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-image.class", EditorTestFixtures.internal(FakeImageTrack.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-guide-image.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-sound.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-scene.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-text.class", EditorTestFixtures.internal(FakeMarkerType.class)));

            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.guid",
                    FakeModelSource.class,
                    "getGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.linked-scenes",
                    FakeModelSource.class,
                    "getLinkedScenes",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.guid.string", FakeGuid.class, "getGuidString", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.guid.value", FakeGuid.class, "getGuidString", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.id.string", FakeId.class, "getString", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.id.value", FakeId.class, "getString", "()Ljava/lang/String;"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.parameter-id.create",
                    EditorTestFixtures.internal(FakeId.class),
                    "(Ljava/lang/String;)V",
                    StaticSelector.ACCESS_PUBLIC));

            // Effect & Attribute selectors
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.effect.class", EditorTestFixtures.internal(FakeEffect.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.effect-parameter.class",
                    EditorTestFixtures.internal(FakeParameterEffect.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.effect-parts-visible.class",
                    EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.id",
                    FakeEffect.class,
                    "getId",
                    "()L" + EditorTestFixtures.internal(FakeId.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.active", FakeEffect.class, "isActive", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.attrs", FakeEffect.class, "getAttrs", "()[Ljava/lang/Object;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.attr.class", EditorTestFixtures.internal(FakeAttrF.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.attr-f.class", EditorTestFixtures.internal(FakeAttrF.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.attr-i.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.attr-pt.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.vector2.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.bezier-point.class", EditorTestFixtures.internal(FakeMarkerType.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.guid",
                    FakeAttrF.class,
                    "getGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.id",
                    FakeAttrF.class,
                    "getId",
                    "()L" + EditorTestFixtures.internal(FakeId.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.name", FakeAttrF.class, "getName", "()Ljava/lang/String;"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.attr.active", FakeAttrF.class, "isActive", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.editable", FakeAttrF.class, "isEditable", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.track",
                    FakeAttrF.class,
                    "getTrack",
                    "()L" + EditorTestFixtures.internal(FakeTrack.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.read-only", FakeAttrF.class, "isReadOnly", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.key-frames", FakeAttrF.class, "getKeyFrames", "()[I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.value", FakeAttrF.class, "getValueAt", "(I)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.set-value-auto", FakeAttrF.class, "setValueAuto", "(ID)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.value-data",
                    FakeAttrF.class,
                    "getValueData",
                    "()L" + EditorTestFixtures.internal(FakeMutableSequence.class) + ";"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.mutable-sequence.class",
                    EditorTestFixtures.internal(FakeMutableSequence.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.mutable-sequence.curve-type",
                    FakeMutableSequence.class,
                    "getCurveType",
                    "(I)L" + EditorTestFixtures.internal(FakeCurveType.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.mutable-sequence.set-curve-type",
                    FakeMutableSequence.class,
                    "setCurveType",
                    "(IL" + EditorTestFixtures.internal(FakeCurveType.class) + ";)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.mutable-sequence.point",
                    FakeMutableSequence.class,
                    "getPoint",
                    "(I)Ljava/lang/Object;"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.attr-f.min", FakeAttrF.class, "getMinValue", "()F"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.attr-f.max", FakeAttrF.class, "getMaxValue", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.default", FakeAttrF.class, "getDefaultValue", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.keys", FakeAttrF.class, "getKeys", "()Ljava/util/List;"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.attr-f.value", FakeAttrF.class, "getValue", "(F)F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.set-key",
                    FakeAttrF.class,
                    "setKey",
                    "(IFL" + EditorTestFixtures.internal(FakeCurveType.class) + ";)V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.key-f.class", EditorTestFixtures.internal(FakeKey.class)));
            selectors.add(EditorTestFixtures.method("cubism.editor-model.key.frame", FakeKey.class, "getFrame", "()I"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.key-f.value", FakeKey.class, "getValue", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.key.curve-type",
                    FakeKey.class,
                    "getCurveType",
                    "()L" + EditorTestFixtures.internal(FakeCurveType.class) + ";"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.curve-type.class", EditorTestFixtures.internal(FakeCurveType.class)));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.curve-type.linear",
                    EditorTestFixtures.internal(FakeCurveType.class),
                    "LINEAR",
                    "L" + EditorTestFixtures.internal(FakeCurveType.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.curve-type.bezier",
                    EditorTestFixtures.internal(FakeCurveType.class),
                    "BEZIER",
                    "L" + EditorTestFixtures.internal(FakeCurveType.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.curve-type.step",
                    EditorTestFixtures.internal(FakeCurveType.class),
                    "STEPPED",
                    "L" + EditorTestFixtures.internal(FakeCurveType.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.curve-type.inverse-step",
                    EditorTestFixtures.internal(FakeCurveType.class),
                    "INVERSE_STEPPED",
                    "L" + EditorTestFixtures.internal(FakeCurveType.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));

            // Edit / undo plumbing
            selectors.add(StaticSelector.staticMethod(
                    "cubism.editor-model.app-controller.instance",
                    EditorTestFixtures.internal(FakeAppController.class),
                    "getInstance",
                    "()L" + EditorTestFixtures.internal(FakeAppController.class) + ";",
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.app-controller.current-project",
                    FakeAppController.class,
                    "getCurrentProject",
                    "()L" + EditorTestFixtures.internal(FakeProject.class) + ";"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.project.class", EditorTestFixtures.internal(FakeProject.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.project.children", FakeProject.class, "getChildren", "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.animation-file-content.class",
                    EditorTestFixtures.internal(FakeFileContent.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.animation",
                    FakeFileContent.class,
                    "getAnimation",
                    "()L" + EditorTestFixtures.internal(FakeAnimation.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.scenes", FakeAnimation.class, "getScenes", "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeFileContent.class,
                    "getSceneDocs",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-document.class", EditorTestFixtures.internal(FakeSceneDoc.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.scene-source",
                    FakeSceneDoc.class,
                    "getSceneSource",
                    "()L" + EditorTestFixtures.internal(FakeScene.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.width", FakeSceneDoc.class, "getWidth", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.height", FakeSceneDoc.class, "getHeight", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDoc.class,
                    "getCompletePack",
                    "()L" + EditorTestFixtures.internal(FakeCompletePack.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDoc.class,
                    "getCurrentEditMode",
                    "()L" + EditorTestFixtures.internal(FakeSceneDoc.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeSceneDoc.class,
                    "beginEdit",
                    "(Ljava/lang/String;)L" + EditorTestFixtures.internal(FakeEdit.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.end", FakeSceneDoc.class, "endEdit", "(ZLjava/lang/Object;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.update-modified", FakeSceneDoc.class, "updateModified", "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add", FakeEdit.class, "addUndo", "(Ljava/lang/Object;Z)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.group-undo", FakeEdit.class, "groupUndo", "()V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add-listener",
                    FakeUndoable.class,
                    "addListener",
                    "(Ljava/lang/Object;)Z"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.simple-undo.create",
                    EditorTestFixtures.internal(FakeSimpleUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    FakeCompletePack.class,
                    "repaintCanvas",
                    "(Z)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));

            final Set<String> caps = new java.util.LinkedHashSet<>();
            caps.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
            capEvidence.put(
                    EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID,
                    List.copyOf(EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES));
            if (authorizeTimelineWriteEnvelope) {
                caps.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
                capEvidence.put(
                        EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                        List.copyOf(EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES));
            }

            if (profile.hasParamCtrl) {
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-track-source.class",
                        EditorTestFixtures.internal(FakeParamCtrlSupportedTrack.class)));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source.group-set",
                        FakeParamCtrlSupportedTrack.class,
                        "getParamCtrlGroupSet",
                        "()L" + EditorTestFixtures.internal(FakeGroupSet.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source.group-effect",
                        FakeParamCtrlSupportedTrack.class,
                        "getParamCtrlGroupsEffect",
                        "()L" + EditorTestFixtures.internal(FakeParamCtrlGroupsEffect.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source.or-add-group-effect",
                        FakeParamCtrlSupportedTrack.class,
                        "getParamCtrlGroupsEffect",
                        "()L" + EditorTestFixtures.internal(FakeParamCtrlGroupsEffect.class) + ";"));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-group-set.class",
                        EditorTestFixtures.internal(FakeGroupSet.class)));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.markers",
                        FakeGroupSet.class,
                        "getAllMarkers",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.groups",
                        FakeGroupSet.class,
                        "getGroups",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.group",
                        FakeGroupSet.class,
                        "getGroup",
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)L"
                                + EditorTestFixtures.internal(FakeParamCtrlGroup.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.add-marker",
                        FakeGroupSet.class,
                        "addMarker",
                        "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.remove-marker",
                        FakeGroupSet.class,
                        "removeMarker",
                        "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.point-list",
                        FakeGroupSet.class,
                        "getPoints",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.add-point",
                        FakeGroupSet.class,
                        "addPoint",
                        "(L" + EditorTestFixtures.internal(FakePoint.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.remove-point",
                        FakeGroupSet.class,
                        "removePoint",
                        "(L" + EditorTestFixtures.internal(FakePoint.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.point",
                        FakeGroupSet.class,
                        "getPoint",
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)L"
                                + EditorTestFixtures.internal(FakePoint.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.set-dirty", FakeGroupSet.class, "setDirty", "()V"));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-marker.class", EditorTestFixtures.internal(FakeMarker.class)));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-single-marker.class",
                        EditorTestFixtures.internal(FakeMarker.class)));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-line-marker.class",
                        EditorTestFixtures.internal(FakeLineMarker.class)));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.param-ctrl-single-marker.create",
                        EditorTestFixtures.internal(FakeMarker.class),
                        "()V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.param-ctrl-single-marker.create-with-point",
                        EditorTestFixtures.internal(FakeMarker.class),
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";L"
                                + EditorTestFixtures.internal(FakePoint.class) + ";Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.param-ctrl-line-marker.create",
                        EditorTestFixtures.internal(FakeLineMarker.class),
                        "()V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.param-ctrl-line-marker.create-with-points",
                        EditorTestFixtures.internal(FakeLineMarker.class),
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";L"
                                + EditorTestFixtures.internal(FakePoint.class) + ";L"
                                + EditorTestFixtures.internal(FakePoint.class) + ";Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.guid",
                        FakeMarker.class,
                        "getGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.track-guid",
                        FakeMarker.class,
                        "getTrackGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-single-marker.point-guid",
                        FakeMarker.class,
                        "getPointGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-single-marker.set-point-guid",
                        FakeMarker.class,
                        "setPointGuid",
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-line-marker.start-point-guid",
                        FakeLineMarker.class,
                        "getStartPointGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-line-marker.end-point-guid",
                        FakeLineMarker.class,
                        "getEndPointGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-line-marker.set-start-point-guid",
                        FakeLineMarker.class,
                        "setStartPointGuid",
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-line-marker.set-end-point-guid",
                        FakeLineMarker.class,
                        "setEndPointGuid",
                        "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-point.guid",
                        FakePoint.class,
                        "guid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-point.can-use-effector",
                        FakePoint.class,
                        "canUseEffector",
                        "()Z"));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.instant-drag-edit-point.class",
                        EditorTestFixtures.internal(FakeInstantDragPoint.class)));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.instant-drag-edit-point.create",
                        EditorTestFixtures.internal(FakeInstantDragPoint.class),
                        "(L" + EditorTestFixtures.internal(FakeFloat2D.class) + ";)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.instant-drag-edit-point.canvas-pos",
                        FakeInstantDragPoint.class,
                        "canvasPos",
                        "()L" + EditorTestFixtures.internal(FakeFloat2D.class) + ";"));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.vector2.create",
                        EditorTestFixtures.internal(FakeFloat2D.class),
                        "(FF)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.vector2.set", FakeFloat2D.class, "set", "(FF)V"));
                selectors.add(
                        EditorTestFixtures.method("cubism.editor-model.vector2.x", FakeFloat2D.class, "x", "()F"));
                selectors.add(
                        EditorTestFixtures.method("cubism.editor-model.vector2.y", FakeFloat2D.class, "y", "()F"));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.param-ctrl-json-serializer.companion",
                        EditorTestFixtures.internal(FakeBakeUtils.class),
                        "INSTANCE",
                        "L" + EditorTestFixtures.internal(FakeBakeUtils.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.param-ctrl-json-serializer.create",
                        EditorTestFixtures.internal(FakeBakeUtils.class),
                        "()V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-json-serializer.export",
                        FakeBakeUtils.class,
                        "exportJson",
                        "(Ljava/lang/Object;)Ljava/lang/String;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-json-serializer.import",
                        FakeBakeUtils.class,
                        "importJson",
                        "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs",
                        FakeParamCtrlGroupsEffect.class,
                        "removeMarkerAttrs",
                        "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.name",
                        FakeMarker.class,
                        "getName",
                        "()Ljava/lang/String;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-name",
                        FakeMarker.class,
                        "setName",
                        "(Ljava/lang/String;)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.stand-alone", FakeMarker.class, "isStandAlone", "()Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-stand-alone",
                        FakeMarker.class,
                        "setStandAlone",
                        "(Z)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.control-param-ids",
                        FakeMarker.class,
                        "getTargetParams",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param",
                        FakeMarker.class,
                        "addOrRemoveControlParam",
                        "(L" + EditorTestFixtures.internal(FakeId.class) + ";Z)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.point-guids",
                        FakeMarker.class,
                        "getPointGuids",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.target-assessor",
                        FakeMarker.class,
                        "getTargetAssessor",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-target-assessor",
                        FakeMarker.class,
                        "setTargetAssessor",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.point-color",
                        FakeMarker.class,
                        "getPointColor",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group.head-guid",
                        FakeParamCtrlGroup.class,
                        "getHeadGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group.markers",
                        FakeParamCtrlGroup.class,
                        "getMarkers",
                        "()Ljava/util/List;"));

                // Calculation order & preview bake
                selectors.add(StaticSelector.constructor(
                        "cubism.editor-model.c-array-list.create",
                        EditorTestFixtures.internal(FakeArrayList.class),
                        "(Ljava/util/Collection;)V",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.scene-source.param-ctrl-calc-order-set",
                        FakeScene.class,
                        "getCalcOrderSet",
                        "()L" + EditorTestFixtures.internal(FakeCalcOrderSet.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.list",
                        FakeCalcOrderSet.class,
                        "getList",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.set-list",
                        FakeCalcOrderSet.class,
                        "setList",
                        "(Ljava/util/List;)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.refresh",
                        FakeCalcOrderSet.class,
                        "refresh",
                        "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.undo",
                        FakeCalcOrderSet.class,
                        "createUndo",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.track-guid",
                        FakeCalcOrderEntry.class,
                        "getTrackGuid",
                        "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.enabled",
                        FakeCalcOrderEntry.class,
                        "isEnabled",
                        "()Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.set-enabled",
                        FakeCalcOrderEntry.class,
                        "setEnabled",
                        "(Z)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
                        FakeCalcOrderEntry.class,
                        "groupFromScene",
                        "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)L"
                                + EditorTestFixtures.internal(FakeParamCtrlGroup.class) + ";"));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.param-ctrl-bake-utils.instance",
                        EditorTestFixtures.internal(FakeBakeUtils.class),
                        "INSTANCE",
                        "L" + EditorTestFixtures.internal(FakeBakeUtils.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
                        FakeBakeUtils.class,
                        "bakeGroups",
                        "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.preview-bake",
                        FakeBakeUtils.class,
                        "previewBake",
                        "(L" + EditorTestFixtures.internal(FakeScene.class) + ";Ljava/util/List;Z)Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.clear-preview-cache",
                        FakeBakeUtils.class,
                        "clearPreviewCache",
                        "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.preview-cache-frame",
                        FakeBakeUtils.class,
                        "hasPreviewCacheForFrame",
                        "(L" + EditorTestFixtures.internal(FakeScene.class) + ";I)Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache-frame",
                        FakeBakeUtils.class,
                        "refreshPreviewCacheFrame",
                        "(Ljava/lang/Object;I)Ljava/lang/Object;"));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.editor-window-holder.instance",
                        EditorTestFixtures.internal(FakeBakeUtils.class),
                        "INSTANCE",
                        "L" + EditorTestFixtures.internal(FakeBakeUtils.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.editor-window-holder.active-frame",
                        FakeBakeUtils.class,
                        "activeFrame",
                        "()Ljava/lang/Object;"));

                // Timeline paramCtrl provider & CMvEffect_ParamCtrlGroups selectors (5.2.00+)
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-track-provider.class",
                        EditorTestFixtures.internal(FakeParamCtrlTrackProvider.class)));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-provider.all-tracks",
                        FakeParamCtrlTrackProvider.class,
                        "getAllParamCtrlTrackSource",
                        "()Ljava/util/List;"));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.param-ctrl-group-effect.class",
                        EditorTestFixtures.internal(FakeParamCtrlGroupsEffect.class)));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs",
                        FakeParamCtrlGroupsEffect.class,
                        "addMarkerAttrs",
                        "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.name",
                        FakeParamCtrlGroupsEffect.class,
                        "getName",
                        "()Ljava/lang/String;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.group-list",
                        FakeParamCtrlGroupsEffect.class,
                        "getParamCtrlGroupList",
                        "()Ljava/util/List;"));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix",
                        EditorTestFixtures.internal(FakeParamCtrlGroupsEffect.class),
                        "PARAM_CTRL_GROUP_BLEND_ATTR_ID",
                        "Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
                selectors.add(StaticSelector.classSelector(
                        "cubism.editor-model.mv-param-ctrl-group.class",
                        EditorTestFixtures.internal(FakeMvParamCtrlGroup.class)));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.mv-param-ctrl-group.head-guid",
                        EditorTestFixtures.internal(FakeMvParamCtrlGroup.class),
                        "headParamCtrlGuid",
                        "L" + EditorTestFixtures.internal(FakeGuid.class) + ";",
                        StaticSelector.ACCESS_PUBLIC));
                selectors.add(StaticSelector.field(
                        "cubism.editor-model.mv-param-ctrl-group.expanded",
                        EditorTestFixtures.internal(FakeMvParamCtrlGroup.class),
                        "isExpanded",
                        "Z",
                        StaticSelector.ACCESS_PUBLIC));

                caps.add(EditorParameterControllerReadSelectorContract.CAPABILITY_ID);
                caps.add(EditorParameterControllerWriteSelectorContract.CAPABILITY_ID);
                caps.add(EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID);
                capEvidence.put(
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        List.copyOf(EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES));
                capEvidence.put(
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        List.copyOf(EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES));
                capEvidence.put(
                        EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID,
                        List.copyOf(EditorParameterControllerTimelineSelectorContract.REQUIRED_ALIASES));
            }

            if (profile.hasGroupBlend) {
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.find-blend-attr",
                        FakeParamCtrlGroupsEffect.class,
                        "findParamCtrlGroupBlendAttr",
                        "(L" + EditorTestFixtures.internal(FakeParamCtrlGroup.class) + ";)L"
                                + EditorTestFixtures.internal(FakeAttrF.class) + ";"));
                caps.add(EditorParameterControllerGroupBlendSelectorContract.CAPABILITY_ID);
                capEvidence.put(
                        EditorParameterControllerGroupBlendSelectorContract.CAPABILITY_ID,
                        List.copyOf(EditorParameterControllerGroupBlendSelectorContract.REQUIRED_ALIASES));
            }

            final Set<String> registeredAliases = new java.util.HashSet<>();
            for (final StaticSelector s : selectors) {
                registeredAliases.add(s.alias());
            }
            for (final List<String> requiredList : capEvidence.values()) {
                for (final String alias : requiredList) {
                    if (registeredAliases.add(alias)) {
                        if (alias.endsWith(".class")) {
                            selectors.add(StaticSelector.classSelector(
                                    alias, EditorTestFixtures.internal(FakeMarkerType.class)));
                        } else {
                            selectors.add(
                                    EditorTestFixtures.method(alias, Object.class, "toString", "()Ljava/lang/String;"));
                        }
                    }
                }
            }

            return TestVerifiedResolvers.create(
                    profile.version,
                    EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                    caps,
                    capEvidence,
                    selectors,
                    EditorSceneTrackParameterControllerProjectionTest.class.getClassLoader());
        }
    }
}
