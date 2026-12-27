package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.ObjectSnapshot;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.plugin.Registration;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class NativeMirrorSyncEngineCacheTest {

    private static final float CANVAS_WIDTH = 1000.0f;
    private static final float CANVAS_HEIGHT = 1000.0f;

    @Test
    void cachesObjectAndParameterIndexesAndGridMapsAcrossDragFrames() {
        final StubRig rig = StubRig.create(200, 12, 80, 9, 60, 0);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.select(rel0.leftGuid());

        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());

        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        assertEquals(1, rig.allObjectsCalls.get(), "onAfterBeginEdit should index objects once");

        // Snapshot references before dragging
        final ObjectSnapshot initialLeftSnap = rig.engine.lastSyncedSnapshotForTest(rig.modelGuid, rel0.leftGuid());
        final ObjectSnapshot initialRightSnap = rig.engine.lastSyncedSnapshotForTest(rig.modelGuid, rel0.rightGuid());
        assertNotNull(initialLeftSnap);
        assertNotNull(initialRightSnap);

        // Reset counters for unselected relations to verify they are skipped per frame
        rig.resetPerObjectKeyformReads();
        final int baselineAllObjectsCalls = rig.allObjectsCalls.get();
        final int baselineParamSetCalls = rig.paramSetCalls.get();
        final int baselineGridReadCalls = rig.gridReadCalls.get();

        // Simulate 25 interactive drag frames mutating ONLY keyform 0 on left0
        for (int frame = 1; frame <= 25; frame++) {
            left0.forms.get(0).positions[0] = 100.0f + frame * 2.0f;
            rig.engine.onBeforeUpdate(rig.modelSource);

            // Mirror sync reflects x across canvas center (500.0): 1000 - x
            final float expectedMirroredX = CANVAS_WIDTH - (100.0f + frame * 2.0f);
            assertEquals(expectedMirroredX, right0.forms.get(0).positions[0], 1.0E-3f);
        }

        // Requirement 1: onBeforeUpdate must NOT rescan all objects on drag frames
        assertEquals(
                baselineAllObjectsCalls,
                rig.allObjectsCalls.get(),
                "onBeforeUpdate must reuse session object index instead of calling modelSourceGetAllObjects per frame");

        // Requirement 5 & 6: Parameter index built at most once; grid read at most once per endpoint
        assertTrue(
                rig.paramSetCalls.get() - baselineParamSetCalls <= 1,
                "Parameter set should be scanned at most once per edit session, got "
                        + (rig.paramSetCalls.get() - baselineParamSetCalls));
        assertTrue(
                rig.gridReadCalls.get() - baselineGridReadCalls <= 2,
                "Grid entries should be read at most once per endpoint per session, got "
                        + (rig.gridReadCalls.get() - baselineGridReadCalls));

        // Requirement 3: Unselected relations with no selected ancestor skip per-frame snapshotting
        for (int r = 1; r < rig.relations.size(); r++) {
            final MirrorRelationDefinition unselected = rig.relations.get(r);
            assertEquals(
                    0,
                    rig.objectsByGuid.get(unselected.leftGuid()).keyformReadCount,
                    "Unselected relation left endpoint should not be snapshotted during onBeforeUpdate");
            assertEquals(
                    0,
                    rig.objectsByGuid.get(unselected.rightGuid()).keyformReadCount,
                    "Unselected relation right endpoint should not be snapshotted during onBeforeUpdate");
        }

        // Requirement 4: Post-sync snapshot refresh preserves float[] reference equality for unchanged keyforms
        final ObjectSnapshot afterLeftSnap = rig.engine.lastSyncedSnapshotForTest(rig.modelGuid, rel0.leftGuid());
        final ObjectSnapshot afterRightSnap = rig.engine.lastSyncedSnapshotForTest(rig.modelGuid, rel0.rightGuid());
        for (int k = 1; k < left0.forms.size(); k++) {
            final String leftFormGuid = left0.forms.get(k).guid;
            final String rightFormGuid = right0.forms.get(k).guid;
            assertSame(
                    initialLeftSnap.forms().get(leftFormGuid).positions(),
                    afterLeftSnap.forms().get(leftFormGuid).positions(),
                    "Unchanged left keyform " + k + " must reuse its float[] buffer");
            assertSame(
                    initialRightSnap.forms().get(rightFormGuid).positions(),
                    afterRightSnap.forms().get(rightFormGuid).positions(),
                    "Unchanged right keyform " + k + " must reuse its float[] buffer");
        }

        // Requirement 3 (end-edit verification): Mutate an unselected relation and verify onBeforeEndEdit reconciles it
        final MirrorRelationDefinition rel1 = rig.relations.get(1);
        final StubControllable left1 = rig.objectsByGuid.get(rel1.leftGuid());
        final StubControllable right1 = rig.objectsByGuid.get(rel1.rightGuid());
        left1.forms.get(0).positions[0] = 222.0f;

        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, false));
        assertEquals(CANVAS_WIDTH - 222.0f, right1.forms.get(0).positions[0], 1.0E-3f);

        // Ending edit drops the session cache
        rig.engine.onAfterEndEdit(rig.editMode);
        assertFalse(rig.engine.hasActiveSessionForTest(rig.modelGuid));
    }

    @Test
    void resolvesAncestorDeformerChainFromSessionMapWithoutLinearObjectScans() {
        final StubRig rig = StubRig.create(100, 4, 20, 3, 20, 4);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());

        // Select the root ancestor deformer (4 levels up)
        rig.select(rig.rootAncestorGuid);

        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        final int afterBeginCalls = rig.allObjectsCalls.get();
        assertEquals(1, afterBeginCalls);

        // Simulate Ctrl-drag parent deformer compensating both child endpoints
        for (int frame = 1; frame <= 10; frame++) {
            left0.forms.get(0).positions[0] += 1.0f;
            right0.forms.get(0).positions[0] += 1.0f;
            rig.engine.onBeforeUpdate(rig.modelSource);
        }
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, false));

        // Zero calls to handles.findObjectByGuid (which invokes modelSourceGetAllObjects)
        assertEquals(
                afterBeginCalls,
                rig.allObjectsCalls.get(),
                "hasSelectedAncestorDeformer must resolve ancestors from session object map");
        assertTrue(rig.conflicts.isEmpty(), "Ancestor deformer compensation must not trigger conflict blocking");
    }

    @Test
    void invalidatesCachesOnStructureChangeEditEndUndoRedoAndRemoveModel() {
        final StubRig rig = StubRig.create(30, 2, 10, 3, 16, 0);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.select(rel0.leftGuid());
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());

        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);

        // Frame 1 populates relation grid cache
        left0.forms.get(0).positions[0] = 150.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);
        final int gridsAfterFrame1 = rig.gridReadCalls.get();

        // Frame 2 hits relation grid cache
        left0.forms.get(0).positions[0] = 160.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);
        assertEquals(gridsAfterFrame1, rig.gridReadCalls.get(), "Second drag frame should hit cached grid index");

        // Structural change: add a new key to left0 and right0, changing structureKey and invalidating cache
        final StubForm newLeftForm = new StubForm("left-extra-form", new float[] {250.0f, 500.0f, 260.0f, 500.0f});
        final StubForm newRightForm = new StubForm("right-extra-form", new float[] {750.0f, 500.0f, 740.0f, 500.0f});
        left0.addKeyform(rig.params.get(0).guid, 0.5f, newLeftForm);
        right0.addKeyform(rig.params.get(0).guid, 0.5f, newRightForm);
        rig.engine.onBeforeUpdate(rig.modelSource);

        // Mutate the newly added form on the next frame: invalidated cache must re-read grids and mirror the new form
        newLeftForm.positions[0] = 300.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);
        assertTrue(
                rig.gridReadCalls.get() > gridsAfterFrame1, "Structure change must invalidate per-relation grid cache");
        assertEquals(CANVAS_WIDTH - 300.0f, newRightForm.positions[0], 1.0E-3f);

        // Undo/redo scope must immediately drop active session cache
        assertTrue(rig.engine.hasActiveSessionForTest(rig.modelGuid));
        rig.engine.onUndoRedoScope(new Object(), true);
        assertFalse(rig.engine.hasActiveSessionForTest(rig.modelGuid));
        rig.engine.onUndoRedoScope(new Object(), false);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }

        // Next edit creates a fresh session and re-indexes objects
        final int beforeNewEdit = rig.allObjectsCalls.get();
        rig.engine.onAfterBeginEdit(rig.editMode, new StubGroupUndo());
        assertEquals(beforeNewEdit + 1, rig.allObjectsCalls.get());
        assertTrue(rig.engine.hasActiveSessionForTest(rig.modelGuid));

        // removeModel drops active session cache
        rig.engine.removeModel(rig.modelGuid);
        assertFalse(rig.engine.hasActiveSessionForTest(rig.modelGuid));
    }

    @Test
    void syntheticLargeRigBenchmarkDemonstratesLowLatencyAndBoundedAllocations() {
        // Large synthetic rig: N=600 objects, R=30 relations, P=80 params, K=27 keyforms (3x3x3), V=150 verts
        final StubRig rig = StubRig.create(600, 30, 80, 27, 150, 3);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.select(rel0.leftGuid());
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());

        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);

        // Warmup 5 frames
        for (int frame = 0; frame < 5; frame++) {
            left0.forms.get(0).positions[0] = 100.0f + frame;
            rig.engine.onBeforeUpdate(rig.modelSource);
        }

        final int frames = 60;
        final int objCallsBefore = rig.allObjectsCalls.get();
        final int paramCallsBefore = rig.paramSetCalls.get();
        final int gridCallsBefore = rig.gridReadCalls.get();
        final int formPosReadsBefore = rig.formPositionReads.get();
        final long allocBefore = currentThreadAllocatedBytes();
        final long startNs = System.nanoTime();

        for (int frame = 0; frame < frames; frame++) {
            left0.forms.get(0).positions[0] = 200.0f + frame;
            rig.engine.onBeforeUpdate(rig.modelSource);
        }

        final long elapsedNs = System.nanoTime() - startNs;
        final long allocAfter = currentThreadAllocatedBytes();
        final double formPosReadsPerFrame = (rig.formPositionReads.get() - formPosReadsBefore) / (double) frames;

        // Zero object scans, zero parameter scans, zero grid reads across all 60 steady-state drag frames
        assertEquals(objCallsBefore, rig.allObjectsCalls.get());
        assertEquals(paramCallsBefore, rig.paramSetCalls.get());
        assertEquals(gridCallsBefore, rig.gridReadCalls.get());
        assertTrue(
                formPosReadsPerFrame <= 6.0,
                "Expected active-keyform fast path to read <= 6 form position arrays per frame (K=27), got "
                        + formPosReadsPerFrame);

        final double avgFrameMs = (elapsedNs / 1_000_000.0) / frames;
        final long bytesPerFrame = (allocBefore >= 0 && allocAfter >= 0) ? (allocAfter - allocBefore) / frames : -1;
        System.out.printf(
                "BENCHMARK syntheticLargeRig (N=600,R=30,K=27,V=150): avgFrameMs=%.4f, bytesPerFrame=%d, formPosReadsPerFrame=%.2f%n",
                avgFrameMs, bytesPerFrame, formPosReadsPerFrame);
        // Sanity check: 60 FPS budget is 16.6ms; cached steady-state drag frame should be well under 5ms even on CI
        assertTrue(
                avgFrameMs < 5.0,
                "Expected cached per-frame mirror sync < 5ms on synthetic large rig, got "
                        + avgFrameMs
                        + " ms (alloc/frame="
                        + bytesPerFrame
                        + " bytes)");
    }

    @Test
    void steadyStateDragReadsOnlyActiveKeyformAndSkipsStructureAndSelectionReallocation() {
        final StubRig rig = StubRig.create(120, 10, 40, 27, 80, 3);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.select(rel0.leftGuid());
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());

        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        // Warm up frame 1 (populates session grid/param caches)
        left0.forms.get(0).positions[0] = 120.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);

        final int frames = 20;
        rig.resetPerObjectKeyformReads();
        final int posReadsBefore = rig.formPositionReads.get();
        final int currentKeyformCallsBefore = rig.currentKeyformCalls.get();

        for (int frame = 1; frame <= frames; frame++) {
            // Exercise both instanceGetCurrentKeyform and instanceGetCurrentGridKeyform fallback
            left0.useGridKeyformFallback = (frame % 2 == 0);
            right0.useGridKeyformFallback = (frame % 2 == 1);
            left0.forms.get(0).positions[0] = 130.0f + frame;
            rig.engine.onBeforeUpdate(rig.modelSource);
            assertEquals(CANVAS_WIDTH - (130.0f + frame), right0.forms.get(0).positions[0], 1.0E-3f);
        }

        final int posReadsPerFrame = (rig.formPositionReads.get() - posReadsBefore) / frames;
        assertTrue(
                posReadsPerFrame <= 6,
                "Steady-state drag should only inspect active keyform + synced target (<=6 reads/frame), got "
                        + posReadsPerFrame);
        // Cached selection skips ancestor deformer walks for all unselected relations (r = 1..9)
        for (int r = 1; r < rig.relations.size(); r++) {
            final MirrorRelationDefinition unselected = rig.relations.get(r);
            assertEquals(
                    0,
                    rig.objectsByGuid.get(unselected.leftGuid()).parentDeformerReadCount,
                    "Selection cache should skip ancestor deformer walk for unselected left endpoint " + r);
            assertEquals(
                    0,
                    rig.objectsByGuid.get(unselected.rightGuid()).parentDeformerReadCount,
                    "Selection cache should skip ancestor deformer walk for unselected right endpoint " + r);
        }
        assertTrue(
                rig.currentKeyformCalls.get() > currentKeyformCallsBefore,
                "Active keyform handles must be invoked on steady-state drag frames");
    }

    @Test
    void nullActiveKeyformFallsBackToFullScanAndStillMirrors() {
        final StubRig rig = StubRig.create(40, 2, 10, 9, 20, 0);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.select(rel0.leftGuid());
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());

        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);

        // Simulate parameter positioned between keyforms: both active keyform handles return null
        left0.activeKeyform = null;
        right0.activeKeyform = null;

        left0.forms.get(4).positions[0] = 310.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);
        assertEquals(CANVAS_WIDTH - 310.0f, right0.forms.get(4).positions[0], 1.0E-3f);
    }

    @Test
    void editBoundariesReuseBaselinesSkipUntouchedRelationsAndClearOnCancel() {
        final StubRig rig = StubRig.create(120, 10, 30, 9, 40, 1);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.select(rel0.leftGuid());
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());

        // Edit 1: normal commit
        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        left0.forms.get(0).positions[0] = 180.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);
        assertEquals(CANVAS_WIDTH - 180.0f, right0.forms.get(0).positions[0], 1.0E-3f);
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, false));

        final int allObjectsBeforeEnd = rig.allObjectsCalls.get();
        final int posReadsBeforeEnd = rig.formPositionReads.get();
        rig.engine.onAfterEndEdit(rig.editMode);
        assertEquals(
                allObjectsBeforeEnd,
                rig.allObjectsCalls.get(),
                "Normal onAfterEndEdit must reuse session lastSyncedSnapshots without rescanning all objects");
        assertEquals(
                posReadsBeforeEnd,
                rig.formPositionReads.get(),
                "Normal onAfterEndEdit must not re-snapshot all relations");

        // Edit 2: onAfterBeginEdit reuses existing baselines and only freezes basis for active rel0
        rig.resetPerObjectKeyformReads();
        final int posReadsBeforeEdit2 = rig.formPositionReads.get();
        rig.editMode.currentUndo = new StubGroupUndo();
        rig.engine.onAfterBeginEdit(rig.editMode, rig.editMode.currentUndo);
        // Only the 1 active relation's frozen basis reads default keyform positions (<= 2 reads, vs 180 full-snapshot
        // reads)
        assertTrue(
                rig.formPositionReads.get() - posReadsBeforeEdit2 <= 2,
                "onAfterBeginEdit should reuse valid latestBaselinesByModel and skip untouched relations, got "
                        + (rig.formPositionReads.get() - posReadsBeforeEdit2));
        for (int r = 1; r < rig.relations.size(); r++) {
            final MirrorRelationDefinition untouched = rig.relations.get(r);
            assertEquals(
                    0,
                    rig.objectsByGuid.get(untouched.leftGuid()).keyformReadCount,
                    "Untouched relation left endpoint should not be re-snapshotted on onAfterBeginEdit");
            assertEquals(
                    0,
                    rig.objectsByGuid.get(untouched.rightGuid()).keyformReadCount,
                    "Untouched relation right endpoint should not be re-snapshotted on onAfterBeginEdit");
        }

        // Cancel Edit 2: baselines must be cleared so Edit 3 recaptures fresh snapshots
        left0.forms.get(0).positions[0] = 240.0f;
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, true));
        rig.engine.onAfterEndEdit(rig.editMode);

        final int posReadsBeforeEdit3 = rig.formPositionReads.get();
        rig.editMode.currentUndo = new StubGroupUndo();
        rig.engine.onAfterBeginEdit(rig.editMode, rig.editMode.currentUndo);
        assertTrue(
                rig.formPositionReads.get() > posReadsBeforeEdit3,
                "Cancelled edit must clear baselines so the next edit recaptures fresh host snapshots");
    }

    @Test
    void shortCircuitsAllFiveCallbacksWhenZeroRelationsAndSwitchesDynamically() throws Exception {
        final StubRig rig = StubRig.create(12, 1, 3, 3, 4, 0);
        final MirrorRelationDefinition rel0 = rig.relations.get(0);
        rig.coordinator.clearPlugin("test-plugin");
        assertFalse(rig.coordinator.hasAnyRelations());
        assertFalse(rig.coordinator.hasAnyEnabledRelations());

        final int guidBefore = rig.modelSourceGuidCalls.get();
        final int editDocBefore = rig.editModeGetDocCalls.get();
        final int appCtrlBefore = rig.appCtrlCalls.get();
        final int allObjectsBefore = rig.allObjectsCalls.get();

        // Zero relations: all five callbacks must short-circuit before modelIdentity / host handles / EDT refresh.
        rig.engine.onBeforeUpdate(rig.modelSource);
        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, false));
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, true));
        rig.engine.onAfterEndEdit(rig.editMode);
        rig.engine.onUndoRedoScope(new Object(), true);
        rig.engine.onUndoRedoScope(new Object(), false);
        javax.swing.SwingUtilities.invokeAndWait(() -> {});

        assertEquals(guidBefore, rig.modelSourceGuidCalls.get(), "Zero-relation hooks must skip modelIdentity");
        assertEquals(editDocBefore, rig.editModeGetDocCalls.get(), "Zero-relation hooks must skip editModeGetDoc");
        assertEquals(appCtrlBefore, rig.appCtrlCalls.get(), "Zero-relation undo/redo must skip EDT refresh");
        assertEquals(allObjectsBefore, rig.allObjectsCalls.get());

        // Dynamically activate a relation: callbacks must resume mirroring.
        final Registration reg = rig.coordinator.activateRelation("test-plugin", rel0, new MirrorRelationListener() {});
        assertTrue(rig.coordinator.hasAnyRelations());
        assertTrue(rig.coordinator.hasAnyEnabledRelations());

        rig.select(rel0.leftGuid());
        final StubControllable left0 = rig.objectsByGuid.get(rel0.leftGuid());
        final StubControllable right0 = rig.objectsByGuid.get(rel0.rightGuid());
        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        left0.forms.get(0).positions[0] = 175.0f;
        rig.engine.onBeforeUpdate(rig.modelSource);
        assertEquals(CANVAS_WIDTH - 175.0f, right0.forms.get(0).positions[0], 1.0E-3f);

        // cancel=true on onBeforeEndEdit must still short-circuit before touching host handles.
        final int guidBeforeCancel = rig.modelSourceGuidCalls.get();
        final int editDocBeforeCancel = rig.editModeGetDocCalls.get();
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, true));
        assertEquals(guidBeforeCancel, rig.modelSourceGuidCalls.get());
        assertEquals(editDocBeforeCancel, rig.editModeGetDocCalls.get());

        // Release relation and complete edit to clear active session; fast-path must re-engage.
        reg.close();
        assertFalse(rig.coordinator.hasAnyRelations());
        assertFalse(rig.coordinator.hasAnyEnabledRelations());
        rig.engine.onAfterEndEdit(rig.editMode);
        assertFalse(rig.engine.hasActiveSessionForTest(rig.modelGuid));

        final int guidAfterRelease = rig.modelSourceGuidCalls.get();
        final int editDocAfterRelease = rig.editModeGetDocCalls.get();
        final int appCtrlAfterRelease = rig.appCtrlCalls.get();
        rig.engine.onBeforeUpdate(rig.modelSource);
        rig.engine.onAfterBeginEdit(rig.editMode, rig.groupUndo);
        assertFalse(rig.engine.onBeforeEndEdit(rig.editMode, false));
        rig.engine.onAfterEndEdit(rig.editMode);
        rig.engine.onUndoRedoScope(new Object(), true);
        rig.engine.onUndoRedoScope(new Object(), false);
        javax.swing.SwingUtilities.invokeAndWait(() -> {});

        assertEquals(guidAfterRelease, rig.modelSourceGuidCalls.get());
        assertEquals(editDocAfterRelease, rig.editModeGetDocCalls.get());
        assertEquals(appCtrlAfterRelease, rig.appCtrlCalls.get());
    }

    private static long currentThreadAllocatedBytes() {
        final var bean = ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            return sunBean.getCurrentThreadAllocatedBytes();
        }
        return -1L;
    }

    // ---- Pure-Java Stub Cubism Host Rig ----

    private static final class StubRig {
        final String modelGuid;
        final StubDoc doc = new StubDoc();
        final StubModelSource modelSource = new StubModelSource("model-stub-1", doc);
        final StubEditMode editMode = new StubEditMode(doc);
        final StubGroupUndo groupUndo = new StubGroupUndo();
        final StubAppCtrl appCtrl = new StubAppCtrl();
        final StubUpdateManager updateManager = new StubUpdateManager();
        final Map<String, StubControllable> objectsByGuid = new LinkedHashMap<>();
        final List<StubParam> params = new ArrayList<>();
        final List<MirrorRelationDefinition> relations = new ArrayList<>();
        final List<MirrorConflictEvent> conflicts = new ArrayList<>();
        final String rootAncestorGuid;

        final AtomicInteger allObjectsCalls = new AtomicInteger();
        final AtomicInteger paramSetCalls = new AtomicInteger();
        final AtomicInteger gridReadCalls = new AtomicInteger();
        final AtomicInteger appCtrlCalls = new AtomicInteger();
        final AtomicInteger editModeGetDocCalls = new AtomicInteger();
        final AtomicInteger modelSourceGuidCalls = new AtomicInteger();
        final AtomicInteger formPositionReads = new AtomicInteger();
        final AtomicInteger parentDeformerReads = new AtomicInteger();
        final AtomicInteger currentKeyformCalls = new AtomicInteger();

        final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
        final NativeMirrorOperations operations;
        final NativeMirrorSyncEngine engine;

        private StubRig(final String rootAncestorGuid, final CubismMirrorHostHandles handles) {
            this.rootAncestorGuid = rootAncestorGuid;
            this.doc.modelSource = this.modelSource;
            this.doc.editMode = this.editMode;
            this.editMode.currentUndo = this.groupUndo;
            this.modelGuid = handles.modelIdentity(this.modelSource);
            this.operations = new NativeMirrorOperations(handles);
            this.engine = new NativeMirrorSyncEngine(coordinator, operations);
        }

        void select(final String... guids) {
            updateManager.selectionGuids.clear();
            for (final String g : guids) {
                updateManager.selectionGuids.add(g);
            }
        }

        void resetPerObjectKeyformReads() {
            for (final StubControllable obj : objectsByGuid.values()) {
                obj.keyformReadCount = 0;
                obj.parentDeformerReadCount = 0;
            }
        }

        static StubRig create(
                final int totalObjects,
                final int relationCount,
                final int totalParams,
                final int keyformCount,
                final int vertexCount,
                final int ancestorDepth) {
            final Map<String, Class<?>> classes = new HashMap<>();
            classes.put("modelingDocumentClass", StubDoc.class);
            classes.put("artMeshSourceClass", StubControllable.class);
            classes.put("warpSourceClass", Void.class);
            classes.put("rotationSourceClass", Void.class);
            classes.put("function0Class", Runnable.class);

            final StubRig[] holder = new StubRig[1];
            final Map<String, MethodHandle> mh = buildHandles(holder);
            final CubismMirrorHostHandles handles = new CubismMirrorHostHandles(classes::get, mh::get);

            String rootAncestor = "";
            final List<StubControllable> ancestorChain = new ArrayList<>();
            String prevParent = "";
            for (int d = 0; d < ancestorDepth; d++) {
                final String guid = "deformer-ancestor-" + d;
                final StubControllable def = new StubControllable(guid, "Deformer_" + d, prevParent);
                ancestorChain.add(def);
                if (d == 0) {
                    rootAncestor = guid;
                }
                prevParent = guid;
            }
            final String leafParent = prevParent;

            final StubRig rig = new StubRig(rootAncestor, handles);
            holder[0] = rig;
            rig.appCtrl.docs.add(rig.doc);
            rig.appCtrl.updateManager = rig.updateManager;

            // Create parameters
            for (int p = 0; p < totalParams; p++) {
                final StubParam param = new StubParam("param-guid-" + p, "Param_" + p, -1.0f, 0.0f, 1.0f);
                rig.params.add(param);
                rig.modelSource.paramSet.sources.add(param);
            }

            // Register ancestor deformers
            for (final StubControllable def : ancestorChain) {
                rig.objectsByGuid.put(def.guid, def);
                rig.modelSource.allObjects.add(def);
            }

            // Create relation pairs with keyform grids
            final List<MirrorParameterRule> rules = List.of(
                    MirrorParameterRule.sameParameter("Param_0", false, false),
                    MirrorParameterRule.sameParameter("Param_1", false, false),
                    MirrorParameterRule.sameParameter("Param_2", false, false));
            final List<Integer> identityVertMap = new ArrayList<>(vertexCount);
            for (int v = 0; v < vertexCount; v++) {
                identityVertMap.add(v);
            }

            for (int r = 0; r < relationCount; r++) {
                final String leftGuid = "left-guid-" + r;
                final String rightGuid = "right-guid-" + r;
                final StubControllable left = new StubControllable(leftGuid, "Left_" + r, leafParent);
                final StubControllable right = new StubControllable(rightGuid, "Right_" + r, leafParent);

                populateGrid(left, right, rig.params, keyformCount, vertexCount);

                rig.objectsByGuid.put(leftGuid, left);
                rig.objectsByGuid.put(rightGuid, right);
                rig.modelSource.allObjects.add(left);
                rig.modelSource.allObjects.add(right);

                final MirrorRelationDefinition def = new MirrorRelationDefinition(
                        "rel-" + r,
                        rig.modelGuid,
                        "Rel " + r,
                        MirrorObjectKind.ART_MESH,
                        leftGuid,
                        rightGuid,
                        "Left_" + r,
                        "Right_" + r,
                        Optional.empty(),
                        MirrorAxisSpec.canvasVertical(),
                        identityVertMap,
                        rules,
                        MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                        false,
                        MirrorSyncChannels.all(),
                        true);
                rig.relations.add(def);
                rig.coordinator.activateRelation("test-plugin", def, new MirrorRelationListener() {
                    @Override
                    public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                        rig.conflicts.add(event);
                    }
                });
            }

            // Fill remaining non-mirrored objects up to totalObjects
            int extra = 0;
            while (rig.modelSource.allObjects.size() < totalObjects) {
                final String guid = "filler-obj-" + (extra++);
                final StubControllable filler = new StubControllable(guid, "Filler_" + extra, "");
                rig.objectsByGuid.put(guid, filler);
                rig.modelSource.allObjects.add(filler);
            }

            return rig;
        }

        private static void populateGrid(
                final StubControllable left,
                final StubControllable right,
                final List<StubParam> params,
                final int keyformCount,
                final int vertexCount) {
            if (keyformCount <= 3) {
                final StubParam p0 = params.get(0);
                for (int i = 0; i < keyformCount; i++) {
                    final float val = -1.0f + i;
                    final float[] leftPos = makePositions(vertexCount, 100.0f + i * 10.0f);
                    final float[] rightPos = makePositions(vertexCount, CANVAS_WIDTH - (100.0f + i * 10.0f));
                    left.addKeyform(p0.guid, val, new StubForm(left.guid + "-f-" + i, leftPos));
                    right.addKeyform(p0.guid, val, new StubForm(right.guid + "-f-" + i, rightPos));
                }
                if (!left.forms.isEmpty()) {
                    left.activeKeyform = left.forms.get(0);
                }
                if (!right.forms.isEmpty()) {
                    right.activeKeyform = right.forms.get(0);
                }
                return;
            }
            // 3x3 or 3x3x3 grid
            final int dims = keyformCount >= 27 ? 3 : 2;
            final List<Float> axisVals = List.of(-1.0f, 0.0f, 1.0f);
            for (int d = 0; d < dims; d++) {
                left.grid.bindings.add(new StubBinding(params.get(d).guid, new ArrayList<>(axisVals)));
                right.grid.bindings.add(new StubBinding(params.get(d).guid, new ArrayList<>(axisVals)));
            }
            int idx = 0;
            for (final float v0 : axisVals) {
                for (final float v1 : axisVals) {
                    if (dims == 2) {
                        final Map<String, Float> coords = new LinkedHashMap<>();
                        coords.put(params.get(0).guid, v0);
                        coords.put(params.get(1).guid, v1);
                        addMultiDimForm(left, right, idx++, vertexCount, coords);
                    } else {
                        for (final float v2 : axisVals) {
                            final Map<String, Float> coords = new LinkedHashMap<>();
                            coords.put(params.get(0).guid, v0);
                            coords.put(params.get(1).guid, v1);
                            coords.put(params.get(2).guid, v2);
                            addMultiDimForm(left, right, idx++, vertexCount, coords);
                        }
                    }
                }
            }
        }

        private static void addMultiDimForm(
                final StubControllable left,
                final StubControllable right,
                final int idx,
                final int vertexCount,
                final Map<String, Float> coords) {
            final float baseX = 100.0f + idx * 5.0f;
            final StubForm lf = new StubForm(left.guid + "-f-" + idx, makePositions(vertexCount, baseX));
            final StubForm rf =
                    new StubForm(right.guid + "-f-" + idx, makePositions(vertexCount, CANVAS_WIDTH - baseX));
            left.forms.add(lf);
            left.formsByGuid.put(lf.guid, lf);
            left.grid.onGrid.add(new StubKeyformOnGrid(lf.guid, coords));
            if (left.activeKeyform == null) {
                left.activeKeyform = lf;
            }
            right.forms.add(rf);
            right.formsByGuid.put(rf.guid, rf);
            right.grid.onGrid.add(new StubKeyformOnGrid(rf.guid, coords));
            if (right.activeKeyform == null) {
                right.activeKeyform = rf;
            }
        }

        private static float[] makePositions(final int vertexCount, final float baseX) {
            final float[] pos = new float[vertexCount * 2];
            for (int v = 0; v < vertexCount; v++) {
                pos[v * 2] = baseX + v;
                pos[v * 2 + 1] = 250.0f + v;
            }
            return pos;
        }

        private static Map<String, MethodHandle> buildHandles(final StubRig[] holder) {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final Map<String, MethodHandle> m = new HashMap<>();
            try {
                final MethodHandle identityStr =
                        lookup.findStatic(StubRig.class, "asString", MethodType.methodType(String.class, Object.class));
                m.put("guidGetUuidString", identityStr);
                m.put("idGetIdString", identityStr);

                m.put(
                        "appCtrlInstance",
                        lookup.findStatic(
                                        StubRig.class,
                                        "getAppCtrl",
                                        MethodType.methodType(Object.class, StubRig[].class))
                                .bindTo(holder));
                m.put(
                        "appCtrlGetAllModelDocs",
                        lookup.findStatic(
                                StubRig.class, "getAllModelDocs", MethodType.methodType(List.class, Object.class)));
                m.put(
                        "appCtrlGetUpdateManager",
                        lookup.findStatic(
                                StubRig.class, "getUpdateManager", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "updateManagerGetSelectionGuids",
                        lookup.findStatic(
                                StubRig.class, "getSelectionGuids", MethodType.methodType(List.class, Object.class)));

                m.put(
                        "docGetModelSource",
                        lookup.findStatic(
                                StubRig.class, "docGetModelSource", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "docGetCurrentEditMode",
                        lookup.findStatic(
                                StubRig.class,
                                "docGetCurrentEditMode",
                                MethodType.methodType(Object.class, Object.class)));

                m.put(
                        "editModeGetDoc",
                        lookup.findStatic(
                                        StubRig.class,
                                        "editModeGetDoc",
                                        MethodType.methodType(Object.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "editModeIsEditing",
                        lookup.findStatic(
                                StubRig.class,
                                "editModeIsEditing",
                                MethodType.methodType(boolean.class, Object.class)));
                m.put(
                        "editModeGetCurrentUndo",
                        lookup.findStatic(
                                StubRig.class,
                                "editModeGetCurrentUndo",
                                MethodType.methodType(Object.class, Object.class)));

                m.put(
                        "groupUndoPlusAssign",
                        lookup.findStatic(
                                StubRig.class,
                                "noopVoid2",
                                MethodType.methodType(void.class, Object.class, Object.class)));
                m.put(
                        "groupUndoGetEditCount",
                        lookup.findStatic(StubRig.class, "zeroInt1", MethodType.methodType(int.class, Object.class)));
                m.put(
                        "groupUndoUndo",
                        lookup.findStatic(StubRig.class, "noopVoid1", MethodType.methodType(void.class, Object.class)));

                m.put(
                        "modelSourceGetGuid",
                        lookup.findStatic(
                                        StubRig.class,
                                        "modelSourceGetGuid",
                                        MethodType.methodType(Object.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "modelSourceGetCanvas",
                        lookup.findStatic(
                                StubRig.class,
                                "modelSourceGetCanvas",
                                MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "modelSourceGetDocument",
                        lookup.findStatic(
                                StubRig.class,
                                "modelSourceGetDocument",
                                MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "modelSourceGetCurrentInstance",
                        lookup.findStatic(
                                StubRig.class,
                                "modelSourceGetCurrentInstance",
                                MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "modelGetObjectByGuid",
                        lookup.findStatic(
                                        StubRig.class,
                                        "modelGetObjectByGuid",
                                        MethodType.methodType(
                                                Object.class, StubRig[].class, Object.class, Object.class))
                                .bindTo(holder));
                m.put(
                        "instanceGetCurrentKeyform",
                        lookup.findStatic(
                                        StubRig.class,
                                        "instanceGetCurrentKeyform",
                                        MethodType.methodType(Object.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "instanceGetCurrentGridKeyform",
                        lookup.findStatic(
                                        StubRig.class,
                                        "instanceGetCurrentGridKeyform",
                                        MethodType.methodType(Object.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "modelSourceGetAllObjects",
                        lookup.findStatic(
                                        StubRig.class,
                                        "modelSourceGetAllObjects",
                                        MethodType.methodType(List.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "modelSourceGetParameterSourceSet",
                        lookup.findStatic(
                                StubRig.class,
                                "modelSourceGetParamSet",
                                MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "modelSourceUpdateModelInstances",
                        lookup.findStatic(StubRig.class, "noopVoid1", MethodType.methodType(void.class, Object.class)));
                m.put(
                        "modelSourceUpdateParamInstanceKeepValue",
                        lookup.findStatic(StubRig.class, "noopVoid1", MethodType.methodType(void.class, Object.class)));

                m.put(
                        "modelGetDeformerTransform",
                        lookup.findStatic(
                                StubRig.class,
                                "nullObj2",
                                MethodType.methodType(Object.class, Object.class, Object.class)));
                m.put(
                        "modelGetParameterSet",
                        lookup.findStatic(
                                StubRig.class, "nullObj1", MethodType.methodType(Object.class, Object.class)));

                m.put(
                        "canvasGetPixelWidth",
                        lookup.findStatic(
                                StubRig.class, "canvasWidth", MethodType.methodType(int.class, Object.class)));
                m.put(
                        "canvasGetPixelHeight",
                        lookup.findStatic(
                                StubRig.class, "canvasHeight", MethodType.methodType(int.class, Object.class)));

                m.put(
                        "controllableGetGuid",
                        lookup.findStatic(
                                StubRig.class, "ctrlGetGuid", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "controllableGetId",
                        lookup.findStatic(
                                StubRig.class, "ctrlGetId", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "controllableGetLocalName",
                        lookup.findStatic(
                                StubRig.class, "ctrlGetName", MethodType.methodType(String.class, Object.class)));
                m.put(
                        "controllableGetTargetDeformerGuid",
                        lookup.findStatic(
                                        StubRig.class,
                                        "ctrlGetParentDeformer",
                                        MethodType.methodType(Object.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "controllableGetKeyforms",
                        lookup.findStatic(
                                StubRig.class, "ctrlGetKeyforms", MethodType.methodType(List.class, Object.class)));
                m.put(
                        "controllableGetDefaultKeyForm",
                        lookup.findStatic(
                                StubRig.class,
                                "ctrlGetDefaultKeyform",
                                MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "controllableGetKeyFormByGuid",
                        lookup.findStatic(
                                StubRig.class,
                                "ctrlGetKeyformByGuid",
                                MethodType.methodType(Object.class, Object.class, Object.class)));
                m.put(
                        "controllableGetKeyformGridSource",
                        lookup.findStatic(
                                StubRig.class, "ctrlGetGrid", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "controllableGetKeyformMorphTargetSet",
                        lookup.findStatic(
                                StubRig.class, "nullObj1", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "controllableGetHandler",
                        lookup.findStatic(
                                StubRig.class, "nullObj1", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "controllableSetChildrensDirtyFlags",
                        lookup.findStatic(StubRig.class, "noopVoid1", MethodType.methodType(void.class, Object.class)));
                m.put(
                        "deformerSetUpdatedFlag",
                        lookup.findStatic(StubRig.class, "noopVoid1", MethodType.methodType(void.class, Object.class)));

                m.put(
                        "formGetGuid",
                        lookup.findStatic(
                                StubRig.class, "formGetGuid", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "formGetEditVersion",
                        lookup.findStatic(StubRig.class, "zeroInt1", MethodType.methodType(int.class, Object.class)));
                m.put(
                        "formSetUpdated",
                        lookup.findStatic(StubRig.class, "noopVoid1", MethodType.methodType(void.class, Object.class)));
                m.put(
                        "artMeshFormGetPositions",
                        lookup.findStatic(
                                        StubRig.class,
                                        "formGetPositions",
                                        MethodType.methodType(float[].class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "artMeshFormSetPositions",
                        lookup.findStatic(
                                StubRig.class,
                                "formSetPositions",
                                MethodType.methodType(void.class, Object.class, float[].class)));
                m.put(
                        "drawableFormGetOpacity",
                        lookup.findStatic(
                                StubRig.class, "formGetOpacity", MethodType.methodType(float.class, Object.class)));
                m.put(
                        "drawableFormSetOpacity",
                        lookup.findStatic(
                                StubRig.class,
                                "formSetOpacity",
                                MethodType.methodType(void.class, Object.class, float.class)));
                m.put(
                        "drawableFormGetDrawOrder",
                        lookup.findStatic(
                                StubRig.class, "formGetDrawOrder", MethodType.methodType(int.class, Object.class)));
                m.put(
                        "drawableFormSetDrawOrder",
                        lookup.findStatic(
                                StubRig.class,
                                "formSetDrawOrder",
                                MethodType.methodType(void.class, Object.class, int.class)));

                m.put(
                        "paramSetGetSources",
                        lookup.findStatic(
                                        StubRig.class,
                                        "paramSetGetSources",
                                        MethodType.methodType(List.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "paramSourceGetId",
                        lookup.findStatic(
                                StubRig.class, "paramGetId", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "paramSourceGetGuid",
                        lookup.findStatic(
                                StubRig.class, "paramGetGuid", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "paramSourceGetName",
                        lookup.findStatic(
                                StubRig.class, "paramGetName", MethodType.methodType(String.class, Object.class)));
                m.put(
                        "paramSourceGetMin",
                        lookup.findStatic(
                                StubRig.class, "paramGetMin", MethodType.methodType(float.class, Object.class)));
                m.put(
                        "paramSourceGetMax",
                        lookup.findStatic(
                                StubRig.class, "paramGetMax", MethodType.methodType(float.class, Object.class)));
                m.put(
                        "paramSourceGetDefault",
                        lookup.findStatic(
                                StubRig.class, "paramGetDefault", MethodType.methodType(float.class, Object.class)));
                m.put(
                        "paramSourceIsMorphTarget",
                        lookup.findStatic(
                                StubRig.class, "falseBool1", MethodType.methodType(boolean.class, Object.class)));

                m.put(
                        "gridGetBindings",
                        lookup.findStatic(
                                StubRig.class, "gridGetBindings", MethodType.methodType(List.class, Object.class)));
                m.put(
                        "gridGetKeyformsOnGrid",
                        lookup.findStatic(
                                        StubRig.class,
                                        "gridGetKeyformsOnGrid",
                                        MethodType.methodType(List.class, StubRig[].class, Object.class))
                                .bindTo(holder));
                m.put(
                        "gridFindBinding",
                        lookup.findStatic(
                                StubRig.class,
                                "gridFindBinding",
                                MethodType.methodType(Object.class, Object.class, Object.class)));
                m.put(
                        "gridAddKey",
                        lookup.findStatic(
                                StubRig.class,
                                "noopVoidObjFloatObj",
                                MethodType.methodType(void.class, Object.class, float.class, Object.class)));
                m.put(
                        "gridRemoveKey",
                        lookup.findStatic(
                                StubRig.class,
                                "noopVoidObjFloatObj",
                                MethodType.methodType(void.class, Object.class, float.class, Object.class)));
                m.put(
                        "gridRemoveAllKey",
                        lookup.findStatic(
                                StubRig.class,
                                "noopVoid3",
                                MethodType.methodType(void.class, Object.class, Object.class, Object.class)));
                m.put(
                        "gridSetDirtyFlag",
                        lookup.findStatic(
                                StubRig.class,
                                "noopVoidObjBool",
                                MethodType.methodType(void.class, Object.class, boolean.class)));

                m.put(
                        "keyformOnGridGetAccessKey",
                        lookup.findStatic(
                                StubRig.class, "kogGetAccessKey", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "keyformOnGridGetFormGuid",
                        lookup.findStatic(
                                StubRig.class, "kogGetFormGuid", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "accessKeyGetList",
                        lookup.findStatic(
                                StubRig.class, "accessKeyGetList", MethodType.methodType(List.class, Object.class)));
                m.put(
                        "keyOnParamGetParamGuid",
                        lookup.findStatic(
                                StubRig.class, "kopGetParamGuid", MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "keyOnParamGetValue",
                        lookup.findStatic(
                                StubRig.class, "kopGetValue", MethodType.methodType(float.class, Object.class)));
                m.put(
                        "bindingGetParamGuid",
                        lookup.findStatic(
                                StubRig.class,
                                "bindingGetParamGuid",
                                MethodType.methodType(Object.class, Object.class)));
                m.put(
                        "bindingGetKeys",
                        lookup.findStatic(
                                StubRig.class, "bindingGetKeys", MethodType.methodType(List.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
            return m;
        }

        // Static bridge methods for MethodHandle.invokeExact
        static String asString(final Object o) {
            return o == null ? "" : o.toString();
        }

        static Object getAppCtrl(final StubRig[] h) {
            if (h[0] != null) {
                h[0].appCtrlCalls.incrementAndGet();
            }
            return h[0].appCtrl;
        }

        static List<Object> getAllModelDocs(final Object appCtrl) {
            return ((StubAppCtrl) appCtrl).docs;
        }

        static Object getUpdateManager(final Object appCtrl) {
            return ((StubAppCtrl) appCtrl).updateManager;
        }

        static List<Object> getSelectionGuids(final Object mgr) {
            return ((StubUpdateManager) mgr).selectionGuids;
        }

        static Object docGetModelSource(final Object doc) {
            return ((StubDoc) doc).modelSource;
        }

        static Object docGetCurrentEditMode(final Object doc) {
            return ((StubDoc) doc).editMode;
        }

        static Object editModeGetDoc(final StubRig[] h, final Object em) {
            if (h[0] != null) {
                h[0].editModeGetDocCalls.incrementAndGet();
            }
            return ((StubEditMode) em).doc;
        }

        static boolean editModeIsEditing(final Object em) {
            return true;
        }

        static Object editModeGetCurrentUndo(final Object em) {
            return ((StubEditMode) em).currentUndo;
        }

        static Object modelSourceGetGuid(final StubRig[] h, final Object ms) {
            if (h[0] != null) {
                h[0].modelSourceGuidCalls.incrementAndGet();
            }
            return ((StubModelSource) ms).guid;
        }

        static Object modelSourceGetCanvas(final Object ms) {
            return ms;
        }

        static Object modelSourceGetDocument(final Object ms) {
            return ((StubModelSource) ms).doc;
        }

        static Object modelSourceGetCurrentInstance(final Object ms) {
            return ms;
        }

        static Object modelGetObjectByGuid(final StubRig[] h, final Object model, final Object guid) {
            return h[0] == null || guid == null ? null : h[0].objectsByGuid.get(guid.toString());
        }

        static Object instanceGetCurrentKeyform(final StubRig[] h, final Object inst) {
            if (h[0] != null) {
                h[0].currentKeyformCalls.incrementAndGet();
            }
            final StubControllable ctrl = (StubControllable) inst;
            return ctrl.useGridKeyformFallback ? null : ctrl.activeKeyform;
        }

        static Object instanceGetCurrentGridKeyform(final StubRig[] h, final Object inst) {
            if (h[0] != null) {
                h[0].currentKeyformCalls.incrementAndGet();
            }
            return ((StubControllable) inst).activeKeyform;
        }

        static List<Object> modelSourceGetAllObjects(final StubRig[] h, final Object ms) {
            h[0].allObjectsCalls.incrementAndGet();
            return ((StubModelSource) ms).allObjects;
        }

        static Object modelSourceGetParamSet(final Object ms) {
            return ((StubModelSource) ms).paramSet;
        }

        static int canvasWidth(final Object c) {
            return (int) CANVAS_WIDTH;
        }

        static int canvasHeight(final Object c) {
            return (int) CANVAS_HEIGHT;
        }

        static Object ctrlGetGuid(final Object c) {
            return ((StubControllable) c).guid;
        }

        static Object ctrlGetId(final Object c) {
            return ((StubControllable) c).id;
        }

        static String ctrlGetName(final Object c) {
            return ((StubControllable) c).id;
        }

        static Object ctrlGetParentDeformer(final StubRig[] h, final Object c) {
            final StubControllable ctrl = (StubControllable) c;
            ctrl.parentDeformerReadCount++;
            if (h[0] != null) {
                h[0].parentDeformerReads.incrementAndGet();
            }
            return ctrl.parentDeformerGuid;
        }

        static List<StubForm> ctrlGetKeyforms(final Object c) {
            final StubControllable ctrl = (StubControllable) c;
            ctrl.keyformReadCount++;
            return ctrl.forms;
        }

        static Object ctrlGetDefaultKeyform(final Object c) {
            final StubControllable ctrl = (StubControllable) c;
            return ctrl.forms.isEmpty() ? null : ctrl.forms.get(0);
        }

        static Object ctrlGetKeyformByGuid(final Object c, final Object guid) {
            return ((StubControllable) c).formsByGuid.get(guid.toString());
        }

        static Object ctrlGetGrid(final Object c) {
            return ((StubControllable) c).grid;
        }

        static Object formGetGuid(final Object f) {
            return ((StubForm) f).guid;
        }

        static float[] formGetPositions(final StubRig[] h, final Object f) {
            if (h[0] != null) {
                h[0].formPositionReads.incrementAndGet();
            }
            return ((StubForm) f).positions;
        }

        static void formSetPositions(final Object f, final float[] pos) {
            ((StubForm) f).positions = pos;
        }

        static float formGetOpacity(final Object f) {
            return ((StubForm) f).opacity;
        }

        static void formSetOpacity(final Object f, final float op) {
            ((StubForm) f).opacity = op;
        }

        static int formGetDrawOrder(final Object f) {
            return ((StubForm) f).drawOrder;
        }

        static void formSetDrawOrder(final Object f, final int order) {
            ((StubForm) f).drawOrder = order;
        }

        static List<Object> paramSetGetSources(final StubRig[] h, final Object ps) {
            h[0].paramSetCalls.incrementAndGet();
            return ((StubParamSet) ps).sources;
        }

        static Object paramGetId(final Object p) {
            return ((StubParam) p).id;
        }

        static Object paramGetGuid(final Object p) {
            return ((StubParam) p).guid;
        }

        static String paramGetName(final Object p) {
            return ((StubParam) p).id;
        }

        static float paramGetMin(final Object p) {
            return ((StubParam) p).min;
        }

        static float paramGetMax(final Object p) {
            return ((StubParam) p).max;
        }

        static float paramGetDefault(final Object p) {
            return ((StubParam) p).def;
        }

        static List<StubBinding> gridGetBindings(final Object g) {
            return ((StubGrid) g).bindings;
        }

        static List<StubKeyformOnGrid> gridGetKeyformsOnGrid(final StubRig[] h, final Object g) {
            h[0].gridReadCalls.incrementAndGet();
            return ((StubGrid) g).onGrid;
        }

        static Object gridFindBinding(final Object g, final Object paramGuid) {
            final String target = paramGuid.toString();
            for (final StubBinding b : ((StubGrid) g).bindings) {
                if (target.equals(b.paramGuid)) {
                    return b;
                }
            }
            return null;
        }

        static Object kogGetAccessKey(final Object kog) {
            return ((StubKeyformOnGrid) kog).accessKey;
        }

        static Object kogGetFormGuid(final Object kog) {
            return ((StubKeyformOnGrid) kog).formGuid;
        }

        @SuppressWarnings("unchecked")
        static List<Object> accessKeyGetList(final Object ak) {
            return (List<Object>) ak;
        }

        static Object kopGetParamGuid(final Object kop) {
            return ((StubKeyOnParam) kop).paramGuid;
        }

        static float kopGetValue(final Object kop) {
            return ((StubKeyOnParam) kop).value;
        }

        static Object bindingGetParamGuid(final Object b) {
            return ((StubBinding) b).paramGuid;
        }

        static List<Float> bindingGetKeys(final Object b) {
            return ((StubBinding) b).keys;
        }

        static Object nullObj1(final Object a) {
            return null;
        }

        static Object nullObj2(final Object a, final Object b) {
            return null;
        }

        static int zeroInt1(final Object a) {
            return 0;
        }

        static boolean falseBool1(final Object a) {
            return false;
        }

        static void noopVoid1(final Object a) {}

        static void noopVoid2(final Object a, final Object b) {}

        static void noopVoid3(final Object a, final Object b, final Object c) {}

        static void noopVoidObjBool(final Object a, final boolean b) {}

        static void noopVoidObjFloatObj(final Object a, final float b, final Object c) {}
    }

    private static final class StubAppCtrl {
        final List<Object> docs = new ArrayList<>();
        StubUpdateManager updateManager;
    }

    private static final class StubUpdateManager {
        final List<Object> selectionGuids = new ArrayList<>();
    }

    private static final class StubDoc {
        StubModelSource modelSource;
        StubEditMode editMode;
    }

    private static final class StubEditMode {
        final StubDoc doc;
        StubGroupUndo currentUndo;

        StubEditMode(final StubDoc doc) {
            this.doc = doc;
        }
    }

    private static final class StubGroupUndo {}

    private static final class StubModelSource {
        final String guid;
        final StubDoc doc;
        final List<Object> allObjects = new ArrayList<>();
        final StubParamSet paramSet = new StubParamSet();

        StubModelSource(final String guid, final StubDoc doc) {
            this.guid = guid;
            this.doc = doc;
        }
    }

    private static final class StubParamSet {
        final List<Object> sources = new ArrayList<>();
    }

    private static final class StubParam {
        final String guid;
        final String id;
        final float min;
        final float def;
        final float max;

        StubParam(final String guid, final String id, final float min, final float def, final float max) {
            this.guid = guid;
            this.id = id;
            this.min = min;
            this.def = def;
            this.max = max;
        }
    }

    private static final class StubControllable {
        final String guid;
        final String id;
        final String parentDeformerGuid;
        final List<StubForm> forms = new ArrayList<>();
        final Map<String, StubForm> formsByGuid = new HashMap<>();
        final StubGrid grid = new StubGrid();
        StubForm activeKeyform;
        boolean useGridKeyformFallback;
        int keyformReadCount;
        int parentDeformerReadCount;

        StubControllable(final String guid, final String id, final String parentDeformerGuid) {
            this.guid = guid;
            this.id = id;
            this.parentDeformerGuid = parentDeformerGuid;
        }

        void addKeyform(final String paramGuid, final float value, final StubForm form) {
            forms.add(form);
            formsByGuid.put(form.guid, form);
            activeKeyform = form;
            StubBinding binding = null;
            for (final StubBinding b : grid.bindings) {
                if (b.paramGuid.equals(paramGuid)) {
                    binding = b;
                    break;
                }
            }
            if (binding == null) {
                binding = new StubBinding(paramGuid, new ArrayList<>());
                grid.bindings.add(binding);
            }
            binding.keys.add(value);
            grid.onGrid.add(new StubKeyformOnGrid(form.guid, Map.of(paramGuid, value)));
        }
    }

    private static final class StubForm {
        final String guid;
        float[] positions;
        float opacity = 1.0f;
        int drawOrder = 500;

        StubForm(final String guid, final float[] positions) {
            this.guid = guid;
            this.positions = positions;
        }
    }

    private static final class StubGrid {
        final List<StubBinding> bindings = new ArrayList<>();
        final List<StubKeyformOnGrid> onGrid = new ArrayList<>();
    }

    private static final class StubBinding {
        final String paramGuid;
        final List<Float> keys;

        StubBinding(final String paramGuid, final List<Float> keys) {
            this.paramGuid = paramGuid;
            this.keys = keys;
        }
    }

    private static final class StubKeyformOnGrid {
        final String formGuid;
        final List<StubKeyOnParam> accessKey = new ArrayList<>();

        StubKeyformOnGrid(final String formGuid, final Map<String, Float> coords) {
            this.formGuid = formGuid;
            for (final Map.Entry<String, Float> e : coords.entrySet()) {
                accessKey.add(new StubKeyOnParam(e.getKey(), e.getValue()));
            }
        }
    }

    private static final class StubKeyOnParam {
        final String paramGuid;
        final float value;

        StubKeyOnParam(final String paramGuid, final float value) {
            this.paramGuid = paramGuid;
            this.value = value;
        }
    }
}
