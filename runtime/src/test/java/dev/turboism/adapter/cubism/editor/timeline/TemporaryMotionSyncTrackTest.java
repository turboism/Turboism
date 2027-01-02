package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncWriteSelectorContract;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies track-level temporary MotionSync read/write/clear/reset, single {@code ACEditMode}
 * Undo+Redo (combining {@code SimpleUndo} and {@code getTempoInfoListUndo()}), rollback on failure,
 * non-dialog event-driven async baking on {@code LIVE2D_MODEL} and {@code MOC3} tracks without
 * mutating {@code .cmo3} settings, and permission boundaries on {@link AnimationTrack}.
 */
final class TemporaryMotionSyncTrackTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        FakeHost.resetCounters();
    }

    @AfterEach
    void tearDown() {
        FakeHost.resetCounters();
    }

    @Test
    void motionSyncStateProjectsAccessibleReferredTemporaryAndTemporaryFlag() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);
        final FakeTrack modelTrack = new FakeTrack("track-model");
        final FakeTrack moc3Track = new FakeTrack("track-moc3");
        final FakeTrack soundTrack = new FakeTrack("track-sound");

        final FakeSettingSource modelSetting = host.newNativeSetting("ModelBase", "Model Base", true);
        host.tempMap.seedReferred(modelTrack.guid, List.of(modelSetting));

        final AnimationTrack projectedModel = projectedTrack(core, host, modelTrack, AnimationTrackKind.LIVE2D_MODEL);
        final AnimationTrack projectedMoc3 = projectedTrack(core, host, moc3Track, AnimationTrackKind.MOC3);
        final AnimationTrack projectedSound = projectedTrack(core, host, soundTrack, AnimationTrackKind.SOUND);

        final AnimationTrackMotionSyncState modelState =
                projectedModel.motionSyncState().orElseThrow();
        assertTrue(modelState.accessibleSetting().isPresent());
        assertEquals("ModelBase", modelState.accessibleSetting().get().id());
        assertFalse(modelState.accessibleSettingTemporary());
        assertEquals(1, modelState.referredSettings().size());
        assertFalse(modelState.hasTemporarySettings());

        final AnimationTrackMotionSyncState moc3State =
                projectedMoc3.motionSyncState().orElseThrow();
        assertTrue(moc3State.accessibleSetting().isEmpty());
        assertFalse(moc3State.accessibleSettingTemporary());
        assertFalse(moc3State.hasTemporarySettings());

        assertEquals(Optional.empty(), projectedSound.motionSyncState());
    }

    @Test
    void nonModelTracksFailFastWithIllegalArgumentExceptionBeforeEditMode() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);
        final FakeTrack soundTrack = new FakeTrack("track-sound");
        final AnimationTrack projectedSound = projectedTrack(core, host, soundTrack, AnimationTrackKind.SOUND);

        final MotionSyncSettings.Setting tempSetting = sdkSetting("TempA", "Temp A");
        final MotionSyncSettings.TrackBakeRequest bakeRequest = new MotionSyncSettings.TrackBakeRequest(
                tempDir.resolve("missing.wav"), 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true);

        assertThrows(
                IllegalArgumentException.class,
                () -> projectedSound.loadTemporaryMotionSyncSettings(List.of(tempSetting)));
        assertThrows(IllegalArgumentException.class, () -> projectedSound.resetTemporaryMotionSyncTarget("TempA"));
        assertThrows(IllegalArgumentException.class, projectedSound::clearTemporaryMotionSyncSettings);
        assertThrows(IllegalArgumentException.class, () -> projectedSound.bakeMotionSyncAsync(bakeRequest));
        assertTrue(host.events.isEmpty(), "ACEditMode must never begin for non-model tracks: " + host.events);
    }

    @Test
    void loadResetAndClearCommitInSingleAceEditModeWithSimpleUndoAndTempoInfoListUndo() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);
        final FakeTrack moc3Track = new FakeTrack("track-moc3");
        final AnimationTrack projectedMoc3 = projectedTrack(core, host, moc3Track, AnimationTrackKind.MOC3);

        final MotionSyncSettings.Setting tempA = sdkSetting("TempA", "Temp A");
        final MotionSyncSettings.Setting tempB = sdkSetting("TempB", "Temp B");

        // 1. Load temporary settings
        final AnimationTrackMotionSyncState afterLoad =
                projectedMoc3.loadTemporaryMotionSyncSettings(List.of(tempA, tempB));
        assertTrue(afterLoad.hasTemporarySettings());
        assertEquals(2, afterLoad.temporarySettings().size());
        assertEquals("TempA", afterLoad.accessibleSetting().orElseThrow().id());
        assertTrue(afterLoad.accessibleSettingTemporary());

        assertEquals(1, host.countEventPrefix("begin:"));
        assertEquals(1, host.countEvent("end:false"));
        assertEquals(1, host.countEventPrefix("simpleUndo:"));
        assertEquals(1, host.countEvent("tempoInfoListUndo"));
        assertEquals(1, host.countEvent("updateModified"));
        assertEquals(1, host.countEvent("repaintCanvas:true"));
        assertEquals(1, host.undoStack.size());

        // Undo the load -> BOTH _temporaryMap and _temporarySettingInfoList restored atomically!
        host.undoStack.get(0).undo();
        final AnimationTrackMotionSyncState afterUndoLoad =
                projectedMoc3.motionSyncState().orElseThrow();
        assertFalse(afterUndoLoad.hasTemporarySettings());
        assertTrue(afterUndoLoad.accessibleSetting().isEmpty());
        assertFalse(afterUndoLoad.accessibleSettingTemporary());

        // Redo the load -> BOTH restored!
        host.undoStack.get(0).redo();
        final AnimationTrackMotionSyncState afterRedoLoad =
                projectedMoc3.motionSyncState().orElseThrow();
        assertTrue(afterRedoLoad.hasTemporarySettings());
        assertEquals("TempA", afterRedoLoad.accessibleSetting().orElseThrow().id());
        assertTrue(afterRedoLoad.accessibleSettingTemporary());

        // 2. Reset target ID on temporary setting TempB: real Cubism returns "TempB" immediately
        //    without reordering _sources (TempA remains the accessible source).
        final Optional<String> updatedTarget = projectedMoc3.resetTemporaryMotionSyncTarget("TempB");
        assertEquals(Optional.of("TempB"), updatedTarget);
        assertEquals(
                "TempA",
                projectedMoc3
                        .motionSyncState()
                        .orElseThrow()
                        .accessibleSetting()
                        .orElseThrow()
                        .id());
        assertEquals(2, host.countEventPrefix("begin:"));
        assertEquals(2, host.countEvent("end:false"));
        assertEquals(2, host.countEventPrefix("simpleUndo:"));
        assertEquals(2, host.countEvent("tempoInfoListUndo"));

        // Undo and redo reset -> TempA remains accessible and TempA/TempB stay intact
        host.undoStack.get(1).undo();
        assertEquals(
                "TempA",
                projectedMoc3
                        .motionSyncState()
                        .orElseThrow()
                        .accessibleSetting()
                        .orElseThrow()
                        .id());
        host.undoStack.get(1).redo();
        assertEquals(
                "TempA",
                projectedMoc3
                        .motionSyncState()
                        .orElseThrow()
                        .accessibleSetting()
                        .orElseThrow()
                        .id());

        // 3. Clear all temporary settings
        projectedMoc3.clearTemporaryMotionSyncSettings();
        final AnimationTrackMotionSyncState afterClear =
                projectedMoc3.motionSyncState().orElseThrow();
        assertFalse(afterClear.hasTemporarySettings());
        assertTrue(afterClear.accessibleSetting().isEmpty());
        assertEquals(3, host.countEventPrefix("begin:"));
        assertEquals(3, host.countEvent("end:false"));
        assertEquals(3, host.countEventPrefix("simpleUndo:"));
        assertEquals(3, host.countEvent("tempoInfoListUndo"));

        // Undo clear -> temporary settings restored!
        host.undoStack.get(2).undo();
        final AnimationTrackMotionSyncState afterUndoClear =
                projectedMoc3.motionSyncState().orElseThrow();
        assertTrue(afterUndoClear.hasTemporarySettings());
        assertEquals("TempA", afterUndoClear.accessibleSetting().orElseThrow().id());
        assertTrue(afterUndoClear.accessibleSettingTemporary());
    }

    @Test
    void writeFailureRollsBackBothSimpleUndoAndTempoInfoListUndo() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);
        final FakeTrack modelTrack = new FakeTrack("track-model");
        final AnimationTrack projectedModel = projectedTrack(core, host, modelTrack, AnimationTrackKind.LIVE2D_MODEL);

        // Preload a setting
        projectedModel.loadTemporaryMotionSyncSettings(List.of(sdkSetting("Initial", "Initial")));
        assertEquals(
                1,
                projectedModel
                        .motionSyncState()
                        .orElseThrow()
                        .temporarySettings()
                        .size());

        // Force clear to fail postcondition (drop removal) -> must rollback cleanly
        host.tempMap.dropRemoveAll = true;
        assertThrows(IllegalStateException.class, projectedModel::clearTemporaryMotionSyncSettings);
        assertTrue(host.events.contains("groupUndo.undo"));
        assertTrue(host.events.contains("end:true"));
        assertEquals(
                1,
                projectedModel
                        .motionSyncState()
                        .orElseThrow()
                        .temporarySettings()
                        .size());
    }

    @Test
    void modelSeededTrackFiltersTemporarySettingsAndVerifiesLoadResetClearPostconditions() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);
        final FakeTrack modelTrack = new FakeTrack("track-model-seeded");
        final FakeSettingSource cmo3Base = host.newNativeSetting("ModelBase", "Model Base", true);
        host.tempMap.seedReferred(modelTrack.guid, List.of(cmo3Base));

        final AnimationTrack projectedModel = projectedTrack(core, host, modelTrack, AnimationTrackKind.LIVE2D_MODEL);

        // 1. Model-seeded .cmo3 setting is in getCurrentTemporarySetting(), but isTemporary == false.
        final AnimationTrackMotionSyncState initial =
                projectedModel.motionSyncState().orElseThrow();
        assertEquals("ModelBase", initial.accessibleSetting().orElseThrow().id());
        assertFalse(initial.accessibleSettingTemporary());
        assertEquals(1, initial.referredSettings().size());
        assertFalse(initial.hasTemporarySettings());
        assertTrue(initial.temporarySettings().isEmpty());

        // 2. No-op load on a model-seeded track MUST fail postcondition and roll back (no false pass).
        host.tempMap.dropLoad = true;
        assertThrows(
                IllegalStateException.class,
                () -> projectedModel.loadTemporaryMotionSyncSettings(List.of(sdkSetting("TempA", "Temp A"))));
        assertTrue(host.events.contains("groupUndo.undo"));
        assertFalse(projectedModel.motionSyncState().orElseThrow().hasTemporarySettings());
        host.tempMap.dropLoad = false;

        // 3. Real load adds TempA marked temporary while preserving ModelBase as non-temporary.
        final AnimationTrackMotionSyncState afterLoad =
                projectedModel.loadTemporaryMotionSyncSettings(List.of(sdkSetting("TempA", "Temp A")));
        assertTrue(afterLoad.hasTemporarySettings());
        assertEquals(
                List.of("TempA"),
                afterLoad.temporarySettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals(
                List.of("ModelBase", "TempA"),
                afterLoad.referredSettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals("ModelBase", afterLoad.accessibleSetting().orElseThrow().id());
        assertFalse(afterLoad.accessibleSettingTemporary());

        // 4. Failed reset (host returns null) MUST fail readback postcondition and roll back.
        host.tempMap.dropReset = true;
        assertThrows(IllegalStateException.class, () -> projectedModel.resetTemporaryMotionSyncTarget("TempA"));
        assertEquals(
                "ModelBase",
                projectedModel
                        .motionSyncState()
                        .orElseThrow()
                        .accessibleSetting()
                        .orElseThrow()
                        .id());
        host.tempMap.dropReset = false;

        // 5. Real reset on temporary entry TempA returns "TempA" without reordering _sources
        //    (ModelBase stays accessible, matching real CTemporaryMotionSyncSettingMap bytecode).
        assertEquals(Optional.of("TempA"), projectedModel.resetTemporaryMotionSyncTarget("TempA"));
        final AnimationTrackMotionSyncState afterTempReset =
                projectedModel.motionSyncState().orElseThrow();
        assertEquals(
                "ModelBase", afterTempReset.accessibleSetting().orElseThrow().id());
        assertFalse(afterTempReset.accessibleSettingTemporary());

        // 6. Real reset on unchanged model-seeded ModelBase returns "ModelBase" with no new temp entry.
        assertEquals(Optional.of("ModelBase"), projectedModel.resetTemporaryMotionSyncTarget("ModelBase"));
        final AnimationTrackMotionSyncState afterUnchangedModelReset =
                projectedModel.motionSyncState().orElseThrow();
        assertEquals(
                List.of("TempA"),
                afterUnchangedModelReset.temporarySettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());

        // 7. Diverged model-seeded ModelBase: reset restores original ModelBase and forks edited copy
        //    into a new temporary entry (ModelBase_1), with Undo/Redo restoring both map & infoList.
        host.tempMap.temporaryMap.get(modelTrack.guid).sources.get(0).name = "Model Base Edited";
        host.tempMap.dropResetMutation = true;
        assertThrows(IllegalStateException.class, () -> projectedModel.resetTemporaryMotionSyncTarget("ModelBase"));
        host.tempMap.dropResetMutation = false;

        assertEquals(Optional.of("ModelBase_1"), projectedModel.resetTemporaryMotionSyncTarget("ModelBase"));
        final AnimationTrackMotionSyncState afterDivergedReset =
                projectedModel.motionSyncState().orElseThrow();
        assertEquals(
                "ModelBase",
                afterDivergedReset.accessibleSetting().orElseThrow().id());
        assertEquals(
                "Model Base",
                afterDivergedReset.accessibleSetting().orElseThrow().name());
        assertFalse(afterDivergedReset.accessibleSettingTemporary());
        assertEquals(
                List.of("TempA", "ModelBase_1"),
                afterDivergedReset.temporarySettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals(
                "Model Base Edited",
                afterDivergedReset.temporarySettings().get(1).name());

        // Undo diverged reset -> removes ModelBase_1 from both map and infoList and restores edited ModelBase
        final int divergedUndoIndex = host.undoStack.size() - 1;
        host.undoStack.get(divergedUndoIndex).undo();
        final AnimationTrackMotionSyncState afterUndoDiverged =
                projectedModel.motionSyncState().orElseThrow();
        assertEquals(
                List.of("TempA"),
                afterUndoDiverged.temporarySettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals(
                "Model Base Edited",
                afterUndoDiverged.accessibleSetting().orElseThrow().name());

        // Redo diverged reset -> restores ModelBase_1 and original ModelBase
        host.undoStack.get(divergedUndoIndex).redo();
        final AnimationTrackMotionSyncState afterRedoDiverged =
                projectedModel.motionSyncState().orElseThrow();
        assertEquals(
                List.of("TempA", "ModelBase_1"),
                afterRedoDiverged.temporarySettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals(
                "Model Base",
                afterRedoDiverged.accessibleSetting().orElseThrow().name());

        // 8. Clear removes ONLY temporary entries; ModelBase remains intact and postcondition passes!
        projectedModel.clearTemporaryMotionSyncSettings();
        final AnimationTrackMotionSyncState afterClear =
                projectedModel.motionSyncState().orElseThrow();
        assertFalse(afterClear.hasTemporarySettings());
        assertTrue(afterClear.temporarySettings().isEmpty());
        assertEquals(
                List.of("ModelBase"),
                afterClear.referredSettings().stream()
                        .map(MotionSyncSettings.Setting::id)
                        .toList());
        assertEquals("ModelBase", afterClear.accessibleSetting().orElseThrow().id());
        assertFalse(afterClear.accessibleSettingTemporary());
    }

    @Test
    void motionSyncStateFailsClosedWhenReadUnverifiedOrAccessibleSourceTypeUnexpected() {
        final FakeHost host = new FakeHost();
        final FakeTrack modelTrack = new FakeTrack("track-model");
        final FakeTrack moc3Track = new FakeTrack("track-moc3");
        final FakeTrack soundTrack = new FakeTrack("track-sound");

        // Missing temporary read verification authorization -> fail closed on model/MOC3, empty on non-model.
        final EditorTimelineAccessCore unverifiedCore = core(host, false, false, false);
        final AnimationTrack unverifiedModel =
                projectedTrack(unverifiedCore, host, modelTrack, AnimationTrackKind.LIVE2D_MODEL);
        final AnimationTrack unverifiedMoc3 = projectedTrack(unverifiedCore, host, moc3Track, AnimationTrackKind.MOC3);
        final AnimationTrack unverifiedSound =
                projectedTrack(unverifiedCore, host, soundTrack, AnimationTrackKind.SOUND);

        assertThrows(UnsupportedOperationException.class, unverifiedModel::motionSyncState);
        assertThrows(UnsupportedOperationException.class, unverifiedMoc3::motionSyncState);
        assertEquals(Optional.empty(), unverifiedSound.motionSyncState());

        // Unexpected accessible source type -> reject with IllegalStateException instead of Optional.empty().
        final EditorTimelineAccessCore verifiedCore = core(host, true, true, true);
        final AnimationTrack verifiedModel =
                projectedTrack(verifiedCore, host, modelTrack, AnimationTrackKind.LIVE2D_MODEL);
        host.tempMap.corruptAccessibleSource = "not-a-CMotionSyncSettingSource";
        assertThrows(IllegalStateException.class, verifiedModel::motionSyncState);
    }

    @Test
    void bakeMotionSyncAsyncWorksForLive2dModelAndMoc3WithoutMutatingCmo3Settings() throws Exception {
        final Path wav = Files.write(tempDir.resolve("track-bake.wav"), new byte[] {1, 2, 3, 4});
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);

        // Seed a .cmo3 model-level setting that must NEVER be touched
        final FakeSettingSource cmo3Setting = host.newNativeSetting("Cmo3Original", "CMO3 Original", true);
        host.cmo3SettingSet.addOrUpdateItem(cmo3Setting);

        // Test on BOTH LIVE2D_MODEL and MOC3 tracks with temporary settings
        for (final AnimationTrackKind kind : List.of(AnimationTrackKind.LIVE2D_MODEL, AnimationTrackKind.MOC3)) {
            FakeHost.resetCounters();
            final FakeTrack track = new FakeTrack("track-" + kind.name());
            final FakeParamAttr mouthAttr = new FakeParamAttr("live2dParam_ParamMouthOpenY");
            final RecordingCommitTrack commitTrack =
                    new RecordingCommitTrack(projectedTrack(core, host, track, kind), mouthAttr);

            final MotionSyncSettings.Setting tempSetting = sdkSetting("Temp_" + kind.name(), "Temp Setting");
            commitTrack.loadTemporaryMotionSyncSettings(List.of(tempSetting));

            final MotionSyncSettings.TrackBakeRequest request = new MotionSyncSettings.TrackBakeRequest(
                    wav, 30.0, 4, new MotionSyncSettings.BakeOptions(true, true, 0.0f, 1.0f), true);

            final AtomicReference<CompletableFuture<MotionSyncSettings.BakeResult>> futureRef = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> futureRef.set(NativeMotionSyncBridge.bakeTrackAsync(
                    core.resolver,
                    core.modelGuard(),
                    core.identity(),
                    core.model(),
                    host.sceneSource,
                    track.guid,
                    commitTrack,
                    request)));

            final MotionSyncSettings.BakeResult result = futureRef.get().get(10, TimeUnit.SECONDS);
            assertEquals("Temp_" + kind.name(), result.settingId());
            assertEquals(15, result.frameCount());
            assertTrue(result.keyframesWritten() > 0);
            assertEquals(0, FakeHost.analyzeOnEdtCount.get(), "CRI analysis must run off-EDT");
            assertEquals(0, FakeHost.resampleOnEdtCount.get(), "Resampling must run off-EDT");
            assertEquals(0, FakeHost.stepOnEdtCount.get(), "Frame stepping must run off-EDT");
            assertEquals(1, FakeHost.analyzeCallCount.get());
            assertEquals(1, FakeHost.resampleCallCount.get());
            assertEquals(14, FakeHost.stepCallCount.get());
            assertTrue(commitTrack.commitOnEdt.get(), "Stage 3 keyframe commit must run on EDT");
            assertFalse(mouthAttr.keyframes.isEmpty(), "Keyframes must be committed to target track");
            assertNotSame(
                    host.tempMap.getAccessibleSource(track.guid),
                    FakeHost.analyzerSettingArg.get(),
                    "Off-EDT analyzer must receive a detached setting copy");

            // Verify .cmo3 CMotionSyncSettingSourceSet was completely untouched
            assertEquals(1, host.cmo3SettingSet.getSources().size());
            assertEquals(cmo3Setting, host.cmo3SettingSet.getSources().get(0));
        }
    }

    @Test
    void bakeMotionSyncAsyncOnProjectedTrackPreservesOutOfRangeKeysAndClearsStaleInRangeKeys() throws Exception {
        final Path wav = Files.write(tempDir.resolve("track-bake-range.wav"), new byte[] {1, 2, 3, 4});
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host, true, true, true);
        final FakeTrack track = new FakeTrack("track-projected-range");
        final FakeParamAttr mouthAttr = new FakeParamAttr("live2dParam_ParamMouthOpenY", track);
        // Out-of-range keyframes before and after baked range [4, 14]
        mouthAttr.keyframes.put(0, 0.15);
        mouthAttr.keyframes.put(40, 0.85);
        // Stale in-range keyframe inside [4, 14]
        mouthAttr.keyframes.put(7, 0.99);

        final ProjectedAttribute projectedAttr = new ProjectedAttribute(
                core,
                mouthAttr,
                track,
                host.sceneSource,
                host.fileContent,
                "live2dParam_ParamMouthOpenY",
                "Mouth Open",
                "attr-mouth",
                "effect-param",
                Optional.of(new ParameterId("ParamMouthOpenY")),
                Optional.empty(),
                dev.turboism.sdk.cubism.model.AnimationAttributeKind.FLOAT,
                true,
                true,
                List.of());
        final ProjectedTrack projected =
                projectedTrack(core, host, track, AnimationTrackKind.LIVE2D_MODEL, List.of(projectedAttr));

        final MotionSyncSettings.Setting tempSetting = sdkSetting("TempRange", "Temp Range");
        projected.loadTemporaryMotionSyncSettings(List.of(tempSetting));

        final MotionSyncSettings.TrackBakeRequest request = new MotionSyncSettings.TrackBakeRequest(
                wav, 30.0, 4, new MotionSyncSettings.BakeOptions(false, false, 0.0f, 1.0f), true);

        final AtomicReference<CompletionStage<MotionSyncSettings.BakeResult>> futureRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> futureRef.set(projected.bakeMotionSyncAsync(request)));
        final MotionSyncSettings.BakeResult result =
                futureRef.get().toCompletableFuture().get(10, TimeUnit.SECONDS);

        assertEquals("TempRange", result.settingId());
        assertEquals(15, result.frameCount());
        assertEquals(11, result.keyframesWritten());
        assertEquals(0.15, mouthAttr.keyframes.get(0), 1e-6);
        assertEquals(0.85, mouthAttr.keyframes.get(40), 1e-6);
        assertTrue(Math.abs(mouthAttr.keyframes.get(7) - 0.99) > 1e-3);

        // Single undo restores pre-bake attribute keyframes atomically
        host.undoStack.get(host.undoStack.size() - 1).undo();
        assertEquals(0.15, mouthAttr.keyframes.get(0), 1e-6);
        assertEquals(0.99, mouthAttr.keyframes.get(7), 1e-6);
        assertEquals(0.85, mouthAttr.keyframes.get(40), 1e-6);
    }

    @Test
    void permissionCheckedAnimationTrackEnforcesReadWriteAndUserFileGrantBoundaries() throws Exception {
        final Path wav = Files.write(tempDir.resolve("perm-track.wav"), new byte[] {9, 8, 7, 6});
        final AtomicReference<MotionSyncSettings.TrackBakeRequest> receivedBake = new AtomicReference<>();
        final MotionSyncSettings.Setting tempSetting = sdkSetting("TempPerm", "Temp Perm");
        final AnimationTrackMotionSyncState state = new AnimationTrackMotionSyncState(
                Optional.of(tempSetting), true, List.of(tempSetting), List.of(tempSetting));

        final AnimationTrack delegateTrack = new StubDelegateTrack(state, receivedBake);

        final AnimationDocument doc = new StubAnimationDocument(delegateTrack);
        final CubismModel stubModel = new StubCubismModel(List.of(doc));

        // 1. Read-only plugin: motionSyncState succeeds; all writes & bakes fail with CubismPermissionException
        final CubismModel roModel = buildPermissionCheckedModel(
                "plugin-rw", stubModel, List.of(grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ)));
        final AnimationTrack roTrack =
                roModel.animationDocuments().get(0).scenes().get(0).tracks().get(0);
        assertEquals(Optional.of(state), roTrack.motionSyncState());
        assertThrows(
                CubismPermissionException.class, () -> roTrack.loadTemporaryMotionSyncSettings(List.of(tempSetting)));
        assertThrows(CubismPermissionException.class, () -> roTrack.resetTemporaryMotionSyncTarget("TempPerm"));
        assertThrows(CubismPermissionException.class, roTrack::clearTemporaryMotionSyncSettings);
        assertThrows(
                CubismPermissionException.class,
                () -> roTrack.bakeMotionSyncAsync(new MotionSyncSettings.TrackBakeRequest(
                        wav, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true)));

        // 2. Write-only without FILE_READ: UserFileTrackBakeRequest denied
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final RuntimeUserFileAccessService userFiles = new RuntimeUserFileAccessService(
                    "plugin-rw",
                    Set.of(
                            PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                            PermissionIds.TURBOISM_FILE_READ,
                            PermissionIds.TURBOISM_FILE_WRITE),
                    UserFileGrantSource.fixedSelection(wav),
                    new RuntimePluginTaskScheduler("plugin-rw", scheduler, scope),
                    scope);
            final UserFileHandle readGrant = userFiles
                    .request(new UserFileRequest(
                            "audio-async", "audio-async", List.of(), UserFileMode.READ, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();

            final CubismModel rwNoFileModel = buildPermissionCheckedModel(
                    "plugin-rw",
                    stubModel,
                    List.of(
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)));
            final AnimationTrack rwNoFileTrack = rwNoFileModel
                    .animationDocuments()
                    .get(0)
                    .scenes()
                    .get(0)
                    .tracks()
                    .get(0);
            assertEquals(state, rwNoFileTrack.loadTemporaryMotionSyncSettings(List.of(tempSetting)));
            assertEquals(Optional.of("TempPerm"), rwNoFileTrack.resetTemporaryMotionSyncTarget("TempPerm"));
            rwNoFileTrack.clearTemporaryMotionSyncSettings();
            assertThrows(
                    CubismPermissionException.class,
                    () -> rwNoFileTrack.bakeMotionSyncAsync(new MotionSyncSettings.UserFileTrackBakeRequest(
                            readGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), true)));

            // 3. Full permissions (MODEL_READ + MODEL_WRITE + FILE_READ): UserFileTrackBakeRequest resolves grant and
            // delegates
            final CubismModel fullModel = buildPermissionCheckedModel(
                    "plugin-rw",
                    stubModel,
                    List.of(
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            grant(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            grant(PermissionIds.TURBOISM_FILE_READ)));
            final AnimationTrack fullTrack = fullModel
                    .animationDocuments()
                    .get(0)
                    .scenes()
                    .get(0)
                    .tracks()
                    .get(0);
            final MotionSyncSettings.BakeResult bakeResult = fullTrack
                    .bakeMotionSyncAsync(new MotionSyncSettings.UserFileTrackBakeRequest(
                            readGrant, 30.0, 2, MotionSyncSettings.BakeOptions.defaults(), true))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals("TempPerm", bakeResult.settingId());
            assertEquals(wav.toRealPath(), receivedBake.get().audioFile().toRealPath());
            assertEquals(2, receivedBake.get().startFrame());
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    private static PluginPermission grant(final String permissionId) {
        return Stubs.permission(permissionId, "plugin", "test");
    }

    private static CubismModel buildPermissionCheckedModel(
            final String pluginId, final CubismModel delegate, final List<PluginPermission> grants) {
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(
                        RecordingHostSnapshotSource.empty(),
                        new CubismPermissionGate(
                                pluginId,
                                grants,
                                ignored -> {},
                                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(new EditorObjectLifecycleCoordinator())
                .activeScope(() -> true)
                .build();
        return facade.model().active();
    }

    private static EditorTimelineAccessCore core(
            final FakeHost host, final boolean readAuth, final boolean writeAuth, final boolean bakeAuth) {
        return new EditorTimelineAccessCore(
                host.resolver(readAuth, writeAuth, bakeAuth), (id, m) -> {}, "model-1", host.model, null);
    }

    private static ProjectedTrack projectedTrack(
            final EditorTimelineAccessCore core,
            final FakeHost host,
            final FakeTrack track,
            final AnimationTrackKind kind) {
        return projectedTrack(core, host, track, kind, List.of());
    }

    private static ProjectedTrack projectedTrack(
            final EditorTimelineAccessCore core,
            final FakeHost host,
            final FakeTrack track,
            final AnimationTrackKind kind,
            final List<AnimationAttribute> attributes) {
        return new ProjectedTrack(
                core,
                null,
                track,
                host.sceneSource,
                host.fileContent,
                track.guid.value,
                track.guid.value,
                kind,
                0,
                60,
                List.of(),
                true,
                true,
                false,
                false,
                false,
                List.of(),
                attributes,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
    }

    private static MotionSyncSettings.Setting sdkSetting(final String id, final String name) {
        final ParameterId mouth = new ParameterId("ParamMouthOpenY");
        return new MotionSyncSettings.Setting(
                id,
                name,
                true,
                new MotionSyncSettings.PostProcessing(50.0f, 2, 60.0f),
                new MotionSyncSettings.Mapping(
                        MotionSyncSettings.SyncType.CRI,
                        MotionSyncSettings.UseCaseType.MOUTH,
                        List.of(new MotionSyncSettings.CubismParameter(mouth, "Mouth Open", 0.0f, 1.0f, 0.5f, 1)),
                        List.of(new MotionSyncSettings.AudioParameter(
                                "MouthOpen", "Mouth Open", Optional.of(0.0f), Optional.of(1.0f), 1.0f, true)),
                        Map.of(
                                "MouthOpen",
                                new MotionSyncSettings.MappingItem(
                                        "MouthOpen",
                                        MotionSyncSettings.MappingType.SHAPE,
                                        Map.of(mouth, new MotionSyncSettings.ShapeDetail("MouthOpen", 0.8f))))));
    }

    // ------------------------------------------------------------------
    // Fake host model implementing CTemporaryMotionSyncSettingMap + ACEditMode + CRI analyzer
    // ------------------------------------------------------------------

    static final class FakeHost {
        static final AtomicInteger analyzeCallCount = new AtomicInteger();
        static final AtomicInteger analyzeOnEdtCount = new AtomicInteger();
        static final AtomicInteger resampleCallCount = new AtomicInteger();
        static final AtomicInteger resampleOnEdtCount = new AtomicInteger();
        static final AtomicInteger stepCallCount = new AtomicInteger();
        static final AtomicInteger stepOnEdtCount = new AtomicInteger();
        static final AtomicReference<Object> analyzerSettingArg = new AtomicReference<>();

        final List<String> events = new ArrayList<>();
        final List<FakeGroupUndo> undoStack = new ArrayList<>();
        final Object model = new Object();
        final FakeSettingSet cmo3SettingSet = new FakeSettingSet();
        final FakeTempMap tempMap = new FakeTempMap(events);
        final FakeSceneSource sceneSource = new FakeSceneSource(tempMap);
        final FakeCompletePack completePack = new FakeCompletePack(events);
        final FakeEditMode editMode = new FakeEditMode(events, undoStack);
        final FakeSceneDocument sceneDocument = new FakeSceneDocument(sceneSource, editMode, completePack, events);
        final FakeFileContent fileContent = new FakeFileContent(List.of(sceneDocument));

        static void resetCounters() {
            analyzeCallCount.set(0);
            analyzeOnEdtCount.set(0);
            resampleCallCount.set(0);
            resampleOnEdtCount.set(0);
            stepCallCount.set(0);
            stepOnEdtCount.set(0);
            analyzerSettingArg.set(null);
        }

        long countEvent(final String name) {
            return events.stream().filter(name::equals).count();
        }

        long countEventPrefix(final String prefix) {
            return events.stream().filter(e -> e.startsWith(prefix)).count();
        }

        FakeSettingSource newNativeSetting(final String id, final String name, final boolean ready) {
            final FakePostProc pp = new FakePostProc();
            pp.setSampleRate(60.0f);
            final FakeMapping mapping = new FakeMapping(FakeSyncType.CRI);
            final FakeSettingSource src = new FakeSettingSource(new FakeId(id), mapping, pp);
            src.setName(name);
            src.ready = ready;
            return src;
        }

        VerifiedMemberResolver resolver(final boolean readAuth, final boolean writeAuth, final boolean bakeAuth) {
            final Set<String> caps = new LinkedHashSet<>();
            caps.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
            if (readAuth) {
                caps.add(EditorMotionSyncReadSelectorContract.CAPABILITY_ID);
                caps.add(EditorTemporaryMotionSyncReadSelectorContract.CAPABILITY_ID);
            }
            if (writeAuth) {
                caps.add(EditorMotionSyncWriteSelectorContract.CAPABILITY_ID);
                caps.add(EditorTemporaryMotionSyncWriteSelectorContract.CAPABILITY_ID);
            }
            if (bakeAuth) {
                caps.add(EditorMotionSyncBakeSelectorContract.CAPABILITY_ID);
            }

            final List<StaticSelector> selectors = new ArrayList<>();
            // Timeline & Undo envelope
            selectors.add(cls("cubism.editor-model.animation-file-content.class", FakeFileContent.class));
            selectors.add(m(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeFileContent.class,
                    "getSceneDocs",
                    "()Ljava/util/List;"));
            selectors.add(cls("cubism.editor-model.scene-document.class", FakeSceneDocument.class));
            selectors.add(m(
                    "cubism.editor-model.scene-document.scene-source",
                    FakeSceneDocument.class,
                    "getSceneSource",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDocument.class,
                    "getCurrentEditMode",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDocument.class,
                    "getCompletePack",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.scene-document.update-modified",
                    FakeSceneDocument.class,
                    "updateModified",
                    "()V"));
            selectors.add(m(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)Ljava/lang/Object;"));
            selectors.add(
                    m("cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)V"));
            selectors.add(ctor(
                    "cubism.editor-model.simple-undo.create",
                    FakeSimpleUndo.class,
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"));
            selectors.add(m("cubism.editor-model.undo.add", FakeGroupUndo.class, "add", "(Ljava/lang/Object;Z)Z"));
            selectors.add(m(
                    "cubism.editor-model.undo.add-listener",
                    FakeGroupUndo.class,
                    "addListener",
                    "(Ljava/lang/Object;)Z"));
            selectors.add(m("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
            selectors.add(cls("cubism.editor-model.undo-listener.class", FakeUndoListener.class));
            selectors.add(m(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));
            selectors.add(m(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    FakeCompletePack.class,
                    "repaintCanvas",
                    "(Z)V"));
            selectors.add(
                    m("cubism.editor-model.track-source.guid", FakeTrack.class, "getGuid", "()Ljava/lang/Object;"));
            selectors.add(m("cubism.editor-model.guid.value", FakeTrackGuid.class, "getValue", "()Ljava/lang/String;"));
            selectors.add(cls("cubism.editor-model.attr.class", FakeParamAttr.class));
            selectors.add(m("cubism.editor-model.attr.track", FakeParamAttr.class, "track", "()Ljava/lang/Object;"));
            selectors.add(m("cubism.editor-model.attr.editable", FakeParamAttr.class, "editable", "()Z"));
            selectors.add(m("cubism.editor-model.attr-f.read-only", FakeParamAttr.class, "readOnly", "()Z"));
            selectors.add(m("cubism.editor-model.attr.key-frames", FakeParamAttr.class, "keyFrames", "()[I"));
            selectors.add(m("cubism.editor-model.attr.value", FakeParamAttr.class, "value", "(I)Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.attr.set-value-auto",
                    FakeParamAttr.class,
                    "setValueAuto",
                    "(ILjava/lang/Object;)V"));
            selectors.add(
                    m("cubism.editor-model.attr.remove-value-auto", FakeParamAttr.class, "removeValueAuto", "(I)Z"));

            // Temporary MotionSync map
            selectors.add(m(
                    "cubism.editor-model.scene-source.temporary-motion-sync-setting-map",
                    FakeSceneSource.class,
                    "getTemporaryMotionSyncSettingMap",
                    "()Ljava/lang/Object;"));
            selectors.add(cls("cubism.editor-model.temp-motion-sync-map.class", FakeTempMap.class));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.accessible-source",
                    FakeTempMap.class,
                    "getAccessibleSource",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.referred-sources",
                    FakeTempMap.class,
                    "getReferredSources",
                    "(Ljava/lang/Object;)Ljava/util/List;"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.current-temporary-setting",
                    FakeTempMap.class,
                    "getCurrentTemporarySetting",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.is-temporary",
                    FakeTempMap.class,
                    "isTemporary",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Z"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.load-sources",
                    FakeTempMap.class,
                    "loadSourcesToTemporarySetting",
                    "(Ljava/lang/Object;Ljava/util/List;)Z"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id",
                    FakeTempMap.class,
                    "resetSourceListAndUpdateTargetId",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/String;"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources",
                    FakeTempMap.class,
                    "removeAllTemporarySources",
                    "(Ljava/lang/Object;)V"));
            selectors.add(m(
                    "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo",
                    FakeTempMap.class,
                    "getTempoInfoListUndo",
                    "()Ljava/lang/Object;"));

            // MotionSync read/write types
            selectors.add(cls("cubism.editor-model.motion-sync-set.class", FakeSettingSet.class));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-set.sources",
                    FakeSettingSet.class,
                    "getSources",
                    "()Ljava/util/List;"));
            selectors.add(cls("cubism.editor-model.motion-sync-source.class", FakeSettingSource.class));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-source.create",
                    FakeSettingSource.class,
                    "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-source.id",
                    FakeSettingSource.class,
                    "getId",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-source.name",
                    FakeSettingSource.class,
                    "getName",
                    "()Ljava/lang/String;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-source.set-name",
                    FakeSettingSource.class,
                    "setName",
                    "(Ljava/lang/String;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-source.post-proc-setting",
                    FakeSettingSource.class,
                    "getPostProc",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-source.mapping",
                    FakeSettingSource.class,
                    "getMapping",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-source.check-ready-for-analyze",
                    FakeSettingSource.class,
                    "checkReadyForAnalyze",
                    "()Z"));
            selectors.add(ctor("cubism.editor-model.motion-sync-id.create", FakeId.class, "(Ljava/lang/String;)V"));
            selectors.add(m("cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"));
            selectors.add(ctor("cubism.editor-model.motion-sync-post-proc.create", FakePostProc.class, "()V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-post-proc.blend-percentage",
                    FakePostProc.class,
                    "getBlendPercentage",
                    "()F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-post-proc.set-blend-percentage",
                    FakePostProc.class,
                    "setBlendPercentage",
                    "(F)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-post-proc.smooth-amount",
                    FakePostProc.class,
                    "getSmoothAmount",
                    "()I"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-post-proc.set-smooth-amount",
                    FakePostProc.class,
                    "setSmoothAmount",
                    "(I)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-post-proc.sample-rate",
                    FakePostProc.class,
                    "getSampleRate",
                    "()F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-post-proc.set-sample-rate",
                    FakePostProc.class,
                    "setSampleRate",
                    "(F)V"));
            selectors.add(
                    ctor("cubism.editor-model.motion-sync-mapping.create", FakeMapping.class, "(Ljava/lang/Object;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping.sync-type",
                    FakeMapping.class,
                    "getSyncType",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping.use-case",
                    FakeMapping.class,
                    "getUseCase",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping.set-use-case",
                    FakeMapping.class,
                    "setUseCase",
                    "(Ljava/lang/Object;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping.cubism-parameters",
                    FakeMapping.class,
                    "getCubismParameters",
                    "()Ljava/util/List;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping.audio-parameters",
                    FakeMapping.class,
                    "getAudioParameters",
                    "()Ljava/util/List;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping.mapping-map",
                    FakeMapping.class,
                    "getMappingMap",
                    "()Ljava/util/Map;"));
            selectors.add(fld(
                    "cubism.editor-model.motion-sync-sync-type.cri",
                    FakeSyncType.class,
                    "CRI",
                    "L" + internal(FakeSyncType.class) + ";"));
            selectors.add(fld(
                    "cubism.editor-model.motion-sync-use-case.mouth",
                    FakeUseCase.class,
                    "MOUTH",
                    "L" + internal(FakeUseCase.class) + ";"));
            selectors.add(fld(
                    "cubism.editor-model.motion-sync-use-case.common",
                    FakeUseCase.class,
                    "COMMON",
                    "L" + internal(FakeUseCase.class) + ";"));
            selectors.add(fld(
                    "cubism.editor-model.motion-sync-setting-type.shape",
                    FakeSettingType.class,
                    "SHAPE",
                    "L" + internal(FakeSettingType.class) + ";"));
            selectors.add(fld(
                    "cubism.editor-model.motion-sync-setting-type.influency",
                    FakeSettingType.class,
                    "INFLUENCY",
                    "L" + internal(FakeSettingType.class) + ";"));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-cubism-param.create",
                    FakeCubismParam.class,
                    "(Ljava/lang/String;FFLjava/lang/String;FI)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cubism-param.parameter-id",
                    FakeCubismParam.class,
                    "getParameterId",
                    "()Ljava/lang/String;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cubism-param.name",
                    FakeCubismParam.class,
                    "getName",
                    "()Ljava/lang/String;"));
            selectors.add(
                    m("cubism.editor-model.motion-sync-cubism-param.min", FakeCubismParam.class, "getMin", "()F"));
            selectors.add(
                    m("cubism.editor-model.motion-sync-cubism-param.max", FakeCubismParam.class, "getMax", "()F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cubism-param.damper", FakeCubismParam.class, "getDamper", "()F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cubism-param.smooth", FakeCubismParam.class, "getSmooth", "()I"));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-audio-param.create",
                    FakeAudioParam.class,
                    "(Ljava/lang/String;Ljava/lang/String;FFFZ)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-audio-param.audio-id",
                    FakeAudioParam.class,
                    "getAudioId",
                    "()Ljava/lang/String;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-audio-param.name",
                    FakeAudioParam.class,
                    "getName",
                    "()Ljava/lang/String;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-audio-param.min",
                    FakeAudioParam.class,
                    "getMin",
                    "()Ljava/lang/Float;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-audio-param.max",
                    FakeAudioParam.class,
                    "getMax",
                    "()Ljava/lang/Float;"));
            selectors.add(
                    m("cubism.editor-model.motion-sync-audio-param.scale", FakeAudioParam.class, "getScale", "()F"));
            selectors.add(
                    m("cubism.editor-model.motion-sync-audio-param.enabled", FakeAudioParam.class, "isEnabled", "()Z"));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-mapping-item.create",
                    FakeMappingItem.class,
                    "(Ljava/lang/String;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping-item.audio-id",
                    FakeMappingItem.class,
                    "getAudioId",
                    "()Ljava/lang/String;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping-item.type",
                    FakeMappingItem.class,
                    "getType",
                    "()Ljava/lang/Object;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping-item.set-type",
                    FakeMappingItem.class,
                    "setType",
                    "(Ljava/lang/Object;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-mapping-item.details",
                    FakeMappingItem.class,
                    "getDetails",
                    "()Ljava/util/Map;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-detail.audio-id",
                    FakeDetail.class,
                    "getAudioId",
                    "()Ljava/lang/String;"));
            selectors.add(cls("cubism.editor-model.motion-sync-shape-detail.class", FakeShapeDetail.class));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-shape-detail.create",
                    FakeShapeDetail.class,
                    "(Ljava/lang/String;F)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-shape-detail.target", FakeShapeDetail.class, "getTarget", "()F"));
            selectors.add(cls("cubism.editor-model.motion-sync-influency-detail.class", FakeInfluencyDetail.class));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-influency-detail.create",
                    FakeInfluencyDetail.class,
                    "(Ljava/lang/String;FFZ)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-influency-detail.influence",
                    FakeInfluencyDetail.class,
                    "getInfluence",
                    "()F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-influency-detail.scale",
                    FakeInfluencyDetail.class,
                    "getScale",
                    "()F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-influency-detail.reverse",
                    FakeInfluencyDetail.class,
                    "isReverse",
                    "()Z"));

            // Bake analyzer & resampler
            selectors.add(ctor("cubism.editor-model.motion-sync-bake-setting.create", FakeBakeSetting.class, "()V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-bake-setting.set-making-curve",
                    FakeBakeSetting.class,
                    "setMakingCurve",
                    "(Z)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-bake-setting.set-adjust-tracks-len",
                    FakeBakeSetting.class,
                    "setAdjustTracksLen",
                    "(Z)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-bake-setting.set-audio-level-limit",
                    FakeBakeSetting.class,
                    "setAudioLevelLimit",
                    "(F)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-bake-setting.set-mic-input",
                    FakeBakeSetting.class,
                    "setMicInput",
                    "(Z)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-bake-setting.set-audio-level-effect-ratio",
                    FakeBakeSetting.class,
                    "setAudioLevelEffectRatio",
                    "(F)V"));
            selectors.add(ctor(
                    "cubism.editor-model.motion-sync-cri-analyzer.create",
                    FakeCriAnalyzer.class,
                    "(Ljava/lang/Object;)V"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cri-analyzer.analyze",
                    FakeCriAnalyzer.class,
                    "analyze",
                    "(Ljava/io/File;Ljava/lang/Object;D)[[F"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cri-analyzer.initial-params",
                    FakeCriAnalyzer.class,
                    "getInitialParams",
                    "()Ljava/util/Map;"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-cri-analyzer.step-frame",
                    FakeCriAnalyzer.class,
                    "stepFrame",
                    "([FILjava/util/Map;Ljava/util/Map;)Ljava/util/Map;"));
            selectors.add(fld(
                    "cubism.editor-model.motion-sync-resampler.instance",
                    FakeResampler.class,
                    "INSTANCE",
                    "L" + internal(FakeResampler.class) + ";"));
            selectors.add(m(
                    "cubism.editor-model.motion-sync-resampler.resample",
                    FakeResampler.class,
                    "resample",
                    "([[FDD)[[F"));

            final List<Set<String>> contractAliasSets = new ArrayList<>();
            contractAliasSets.add(EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES);
            if (readAuth) {
                contractAliasSets.add(EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES);
                contractAliasSets.add(EditorTemporaryMotionSyncReadSelectorContract.REQUIRED_ALIASES);
            }
            if (writeAuth) {
                contractAliasSets.add(EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES);
                contractAliasSets.add(EditorTemporaryMotionSyncWriteSelectorContract.REQUIRED_ALIASES);
            }
            if (bakeAuth) {
                contractAliasSets.add(EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES);
            }
            for (final Set<String> aliasSet : contractAliasSets) {
                for (final String alias : aliasSet) {
                    if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                        selectors.add(StaticSelector.classSelector(alias, internal(Object.class)));
                    }
                }
            }

            return TestVerifiedResolvers.create(
                    "5.3.02",
                    EditorTemporaryMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                    caps,
                    selectors,
                    TemporaryMotionSyncTrackTest.class.getClassLoader());
        }

        private static String internal(final Class<?> type) {
            return type.getName().replace('.', '/');
        }

        private static StaticSelector cls(final String alias, final Class<?> type) {
            return StaticSelector.classSelector(alias, internal(type));
        }

        private static StaticSelector m(
                final String alias, final Class<?> owner, final String name, final String desc) {
            return StaticSelector.method(alias, internal(owner), name, desc);
        }

        private static StaticSelector ctor(final String alias, final Class<?> owner, final String desc) {
            return StaticSelector.constructor(alias, internal(owner), desc, 0);
        }

        private static StaticSelector fld(
                final String alias, final Class<?> owner, final String name, final String desc) {
            return StaticSelector.field(alias, internal(owner), name, desc, StaticSelector.ACCESS_STATIC);
        }
    }

    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndo();
    }

    public interface FakeUndoEntry {
        void undo();

        void redo();
    }

    public static final class FakeSimpleUndo implements FakeUndoEntry {
        final Object target;
        final Map<FakeTrackGuid, List<FakeSettingSource>> beforeMap;
        Map<FakeTrackGuid, List<FakeSettingSource>> afterMap;
        final Map<Integer, Double> beforeAttr;
        Map<Integer, Double> afterAttr;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this.target = target;
            if (target instanceof FakeTempMap map) {
                map.events.add("simpleUndo:" + label);
                this.beforeMap = map.snapshotMap();
                this.beforeAttr = null;
            } else if (target instanceof FakeParamAttr attr) {
                this.beforeMap = null;
                this.beforeAttr = new TreeMap<>(attr.keyframes);
            } else {
                this.beforeMap = null;
                this.beforeAttr = null;
            }
        }

        @Override
        public void undo() {
            if (target instanceof FakeTempMap map) {
                this.afterMap = map.snapshotMap();
                map.restoreMap(beforeMap);
            } else if (target instanceof FakeParamAttr attr) {
                this.afterAttr = new TreeMap<>(attr.keyframes);
                attr.keyframes.clear();
                attr.keyframes.putAll(beforeAttr);
            }
        }

        @Override
        public void redo() {
            if (target instanceof FakeTempMap map && afterMap != null) {
                map.restoreMap(afterMap);
            } else if (target instanceof FakeParamAttr attr && afterAttr != null) {
                attr.keyframes.clear();
                attr.keyframes.putAll(afterAttr);
            }
        }
    }

    public static final class FakeListUndo implements FakeUndoEntry {
        final FakeTempMap target;
        final List<TempInfo> beforeInfo;
        List<TempInfo> afterInfo;

        FakeListUndo(final FakeTempMap target) {
            this.target = target;
            this.beforeInfo = new ArrayList<>(target.infoList);
        }

        @Override
        public void undo() {
            this.afterInfo = new ArrayList<>(target.infoList);
            target.infoList.clear();
            target.infoList.addAll(beforeInfo);
        }

        @Override
        public void redo() {
            if (afterInfo != null) {
                target.infoList.clear();
                target.infoList.addAll(afterInfo);
            }
        }
    }

    public static final class FakeGroupUndo {
        final List<String> events;
        final List<FakeUndoEntry> entries = new ArrayList<>();
        final List<FakeUndoListener> listeners = new ArrayList<>();

        FakeGroupUndo(final List<String> events) {
            this.events = events;
        }

        public boolean add(final Object entry, final boolean flag) {
            entries.add((FakeUndoEntry) entry);
            return true;
        }

        public boolean addListener(final Object listener) {
            listeners.add((FakeUndoListener) listener);
            return true;
        }

        public void undo() {
            events.add("groupUndo.undo");
            for (int i = entries.size() - 1; i >= 0; i--) {
                entries.get(i).undo();
            }
            for (final FakeUndoListener listener : listeners) {
                listener.onUndo();
            }
        }

        public void redo() {
            for (final FakeUndoEntry entry : entries) {
                entry.redo();
            }
            for (final FakeUndoListener listener : listeners) {
                listener.onUndo();
            }
        }
    }

    public static final class FakeEditMode {
        final List<String> events;
        final List<FakeGroupUndo> undoStack;
        FakeGroupUndo active;

        FakeEditMode(final List<String> events, final List<FakeGroupUndo> undoStack) {
            this.events = events;
            this.undoStack = undoStack;
        }

        public Object begin(final String label) {
            events.add("begin:" + label);
            active = new FakeGroupUndo(events);
            return active;
        }

        public void end(final boolean cancelled, final Object ignored) {
            events.add("end:" + cancelled);
            if (!cancelled && active != null) {
                undoStack.add(active);
            }
            active = null;
        }
    }

    public static final class FakeCompletePack {
        final List<String> events;

        FakeCompletePack(final List<String> events) {
            this.events = events;
        }

        public void updateProject() {
            events.add("updateProject");
        }

        public void repaintCanvas(final boolean immediate) {
            events.add("repaintCanvas:" + immediate);
        }
    }

    public static final class FakeSceneDocument {
        final Object sceneSource;
        final Object editMode;
        final Object completePack;
        final List<String> events;

        FakeSceneDocument(
                final Object sceneSource, final Object editMode, final Object completePack, final List<String> events) {
            this.sceneSource = sceneSource;
            this.editMode = editMode;
            this.completePack = completePack;
            this.events = events;
        }

        public Object getSceneSource() {
            return sceneSource;
        }

        public Object getCurrentEditMode() {
            return editMode;
        }

        public Object getCompletePack() {
            return completePack;
        }

        public void updateModified() {
            events.add("updateModified");
        }
    }

    public static final class FakeFileContent {
        final List<Object> sceneDocs;

        FakeFileContent(final List<Object> sceneDocs) {
            this.sceneDocs = sceneDocs;
        }

        public List<Object> getSceneDocs() {
            return sceneDocs;
        }
    }

    public static final class FakeSceneSource {
        final FakeTempMap tempMap;

        FakeSceneSource(final FakeTempMap tempMap) {
            this.tempMap = tempMap;
        }

        public Object getTemporaryMotionSyncSettingMap() {
            return tempMap;
        }
    }

    public static final class FakeTrackGuid {
        final String value;

        FakeTrackGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class FakeTrack {
        final FakeTrackGuid guid;

        FakeTrack(final String guid) {
            this.guid = new FakeTrackGuid(guid);
        }

        public Object getGuid() {
            return guid;
        }
    }

    record TempInfo(FakeTrackGuid guid, String settingId, boolean temporary) {}

    public static final class FakeTempMap {
        final List<String> events;
        final Map<FakeTrackGuid, FakeSettingSet> temporaryMap = new LinkedHashMap<>();
        final Map<FakeTrackGuid, Map<String, FakeSettingSource>> modelOriginals = new LinkedHashMap<>();
        final List<TempInfo> infoList = new ArrayList<>();
        boolean dropLoad;
        boolean dropReset;
        boolean dropResetMutation;
        boolean dropRemoveAll;
        Object corruptAccessibleSource;

        FakeTempMap(final List<String> events) {
            this.events = events;
        }

        void seedReferred(final FakeTrackGuid guid, final List<FakeSettingSource> sources) {
            final FakeSettingSet set = temporaryMap.computeIfAbsent(guid, ignored -> new FakeSettingSet());
            final Map<String, FakeSettingSource> originals =
                    modelOriginals.computeIfAbsent(guid, ignored -> new LinkedHashMap<>());
            for (final FakeSettingSource src : sources) {
                set.sources.add(src);
                originals.put(src.id.value, copySource(src, src.id.value));
                infoList.add(new TempInfo(guid, src.id.value, false));
            }
        }

        private static FakeSettingSource copySource(final FakeSettingSource src, final String newId) {
            final FakeSettingSource copy = new FakeSettingSource(new FakeId(newId), src.mapping, src.postProc);
            copy.name = src.name;
            copy.ready = src.ready;
            return copy;
        }

        Map<FakeTrackGuid, List<FakeSettingSource>> snapshotMap() {
            final Map<FakeTrackGuid, List<FakeSettingSource>> snap = new LinkedHashMap<>();
            for (final Map.Entry<FakeTrackGuid, FakeSettingSet> e : temporaryMap.entrySet()) {
                final List<FakeSettingSource> copies =
                        new ArrayList<>(e.getValue().sources.size());
                for (final FakeSettingSource src : e.getValue().sources) {
                    copies.add(copySource(src, src.id.value));
                }
                snap.put(e.getKey(), copies);
            }
            return snap;
        }

        void restoreMap(final Map<FakeTrackGuid, List<FakeSettingSource>> snap) {
            temporaryMap.clear();
            for (final Map.Entry<FakeTrackGuid, List<FakeSettingSource>> e : snap.entrySet()) {
                final FakeSettingSet set = new FakeSettingSet();
                set.sources.addAll(e.getValue());
                temporaryMap.put(e.getKey(), set);
            }
        }

        public Object getAccessibleSource(final Object rawGuid) {
            if (corruptAccessibleSource != null) {
                return corruptAccessibleSource;
            }
            final FakeTrackGuid guid = (FakeTrackGuid) rawGuid;
            final FakeSettingSet set = temporaryMap.get(guid);
            return set != null && !set.sources.isEmpty() ? set.sources.get(0) : null;
        }

        public List<Object> getReferredSources(final Object rawGuid) {
            final FakeTrackGuid guid = (FakeTrackGuid) rawGuid;
            final FakeSettingSet set = temporaryMap.get(guid);
            return set != null ? new ArrayList<>(set.sources) : List.of();
        }

        public Object getCurrentTemporarySetting(final Object rawGuid) {
            return temporaryMap.get((FakeTrackGuid) rawGuid);
        }

        public boolean isTemporary(final Object rawGuid, final Object rawSource) {
            final FakeTrackGuid guid = (FakeTrackGuid) rawGuid;
            final FakeSettingSource src = (FakeSettingSource) rawSource;
            return infoList.stream().anyMatch(i -> i.guid == guid && i.settingId.equals(src.id.value) && i.temporary);
        }

        public boolean loadSourcesToTemporarySetting(final Object rawGuid, final List<?> sources) {
            if (dropLoad) {
                return false;
            }
            final FakeTrackGuid guid = (FakeTrackGuid) rawGuid;
            final FakeSettingSet set = temporaryMap.computeIfAbsent(guid, ignored -> new FakeSettingSet());
            for (final Object o : sources) {
                final FakeSettingSource src = (FakeSettingSource) o;
                set.sources.add(src);
                infoList.add(new TempInfo(guid, src.id.value, true));
            }
            return false; // Mirrors real Cubism: false when no rename collision occurred
        }

        public String resetSourceListAndUpdateTargetId(final Object rawGuid, final Object rawSource) {
            if (rawSource == null || dropReset) {
                return null;
            }
            final FakeTrackGuid guid = (FakeTrackGuid) rawGuid;
            final FakeSettingSource src = (FakeSettingSource) rawSource;
            final TempInfo info = infoList.stream()
                    .filter(i -> i.guid == guid && i.settingId.equals(src.id.value))
                    .findFirst()
                    .orElse(null);
            if (info == null) {
                return null;
            }
            // Mirrors real Cubism bytecode: when TemporarySettingInfo.isTemporary() is true,
            // return src.id immediately without reordering _sources.
            if (info.temporary) {
                return src.id.value;
            }
            final FakeSettingSource original =
                    modelOriginals.getOrDefault(guid, Map.of()).get(src.id.value);
            if (original != null && !Objects.equals(original.name, src.name)) {
                final String newId = src.id.value + "_1";
                if (dropResetMutation) {
                    return newId;
                }
                final FakeSettingSet set = temporaryMap.get(guid);
                final FakeSettingSource editedCopy = copySource(src, newId);
                final int idx = set.sources.indexOf(src);
                if (idx >= 0) {
                    set.sources.set(idx, copySource(original, original.id.value));
                }
                set.sources.add(editedCopy);
                infoList.add(new TempInfo(guid, newId, true));
                return newId;
            }
            return src.id.value;
        }

        public void removeAllTemporarySources(final Object rawGuid) {
            if (dropRemoveAll) {
                return;
            }
            final FakeTrackGuid guid = (FakeTrackGuid) rawGuid;
            final List<String> tempIds = infoList.stream()
                    .filter(i -> i.guid == guid && i.temporary)
                    .map(TempInfo::settingId)
                    .toList();
            if (tempIds.isEmpty()) {
                return;
            }
            final FakeSettingSet set = temporaryMap.get(guid);
            if (set != null) {
                set.sources.removeIf(src -> tempIds.contains(src.id.value));
            }
            infoList.removeIf(i -> i.guid == guid && i.temporary);
        }

        public Object getTempoInfoListUndo() {
            events.add("tempoInfoListUndo");
            return new FakeListUndo(this);
        }
    }

    public static final class FakeSettingSet {
        final List<FakeSettingSource> sources = new ArrayList<>();

        public List<FakeSettingSource> getSources() {
            return sources;
        }

        public void addOrUpdateItem(final FakeSettingSource source) {
            sources.add(source);
        }
    }

    public static final class FakeSettingSource {
        final FakeId id;
        final FakeMapping mapping;
        final FakePostProc postProc;
        String name = "";
        boolean ready = true;

        public FakeSettingSource(final Object id, final Object mapping, final Object postProc) {
            this.id = (FakeId) id;
            this.mapping = (FakeMapping) mapping;
            this.postProc = (FakePostProc) postProc;
        }

        public Object getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public Object getPostProc() {
            return postProc;
        }

        public Object getMapping() {
            return mapping;
        }

        public boolean checkReadyForAnalyze() {
            return ready;
        }
    }

    public static final class FakeId {
        final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class FakePostProc {
        float blend = 50.0f;
        int smooth = 2;
        float sampleRate = 60.0f;

        public FakePostProc() {}

        public float getBlendPercentage() {
            return blend;
        }

        public void setBlendPercentage(final float blend) {
            this.blend = blend;
        }

        public int getSmoothAmount() {
            return smooth;
        }

        public void setSmoothAmount(final int smooth) {
            this.smooth = smooth;
        }

        public float getSampleRate() {
            return sampleRate;
        }

        public void setSampleRate(final float sampleRate) {
            this.sampleRate = sampleRate;
        }
    }

    public enum FakeSyncType {
        CRI
    }

    public enum FakeUseCase {
        MOUTH,
        COMMON
    }

    public enum FakeSettingType {
        SHAPE,
        INFLUENCY
    }

    public static final class FakeMapping {
        final Object syncType;
        Object useCase = FakeUseCase.MOUTH;
        final List<Object> cubismParameters = new ArrayList<>();
        final List<Object> audioParameters = new ArrayList<>();
        final Map<Object, Object> mappingMap = new LinkedHashMap<>();

        public FakeMapping(final Object syncType) {
            this.syncType = syncType;
        }

        public Object getSyncType() {
            return syncType;
        }

        public Object getUseCase() {
            return useCase;
        }

        public void setUseCase(final Object useCase) {
            this.useCase = useCase;
        }

        public List<Object> getCubismParameters() {
            return cubismParameters;
        }

        public List<Object> getAudioParameters() {
            return audioParameters;
        }

        public Map<Object, Object> getMappingMap() {
            return mappingMap;
        }
    }

    public static final class FakeCubismParam {
        final String parameterId;
        final float min;
        final float max;
        final String name;
        final float damper;
        final int smooth;

        public FakeCubismParam(
                final String parameterId,
                final float min,
                final float max,
                final String name,
                final float damper,
                final int smooth) {
            this.parameterId = parameterId;
            this.min = min;
            this.max = max;
            this.name = name;
            this.damper = damper;
            this.smooth = smooth;
        }

        public String getParameterId() {
            return parameterId;
        }

        public String getName() {
            return name;
        }

        public float getMin() {
            return min;
        }

        public float getMax() {
            return max;
        }

        public float getDamper() {
            return damper;
        }

        public int getSmooth() {
            return smooth;
        }
    }

    public static final class FakeAudioParam {
        final String audioId;
        final String name;
        final Float min;
        final Float max;
        final float scale;
        final boolean enabled;

        public FakeAudioParam(
                final String audioId,
                final String name,
                final float min,
                final float max,
                final float scale,
                final boolean enabled) {
            this.audioId = audioId;
            this.name = name;
            this.min = min;
            this.max = max;
            this.scale = scale;
            this.enabled = enabled;
        }

        public String getAudioId() {
            return audioId;
        }

        public String getName() {
            return name;
        }

        public Float getMin() {
            return min;
        }

        public Float getMax() {
            return max;
        }

        public float getScale() {
            return scale;
        }

        public boolean isEnabled() {
            return enabled;
        }
    }

    public static final class FakeMappingItem {
        final String audioId;
        Object type = FakeSettingType.SHAPE;
        final Map<Object, Object> details = new LinkedHashMap<>();

        public FakeMappingItem(final String audioId) {
            this.audioId = audioId;
        }

        public String getAudioId() {
            return audioId;
        }

        public Object getType() {
            return type;
        }

        public void setType(final Object type) {
            this.type = type;
        }

        public Map<Object, Object> getDetails() {
            return details;
        }
    }

    public interface FakeDetail {
        String getAudioId();
    }

    public static final class FakeShapeDetail implements FakeDetail {
        final String audioId;
        final float target;

        public FakeShapeDetail(final String audioId, final float target) {
            this.audioId = audioId;
            this.target = target;
        }

        @Override
        public String getAudioId() {
            return audioId;
        }

        public float getTarget() {
            return target;
        }
    }

    public static final class FakeInfluencyDetail implements FakeDetail {
        final String audioId;
        final float influence;
        final float scale;
        final boolean reverse;

        public FakeInfluencyDetail(
                final String audioId, final float influence, final float scale, final boolean reverse) {
            this.audioId = audioId;
            this.influence = influence;
            this.scale = scale;
            this.reverse = reverse;
        }

        @Override
        public String getAudioId() {
            return audioId;
        }

        public float getInfluence() {
            return influence;
        }

        public float getScale() {
            return scale;
        }

        public boolean isReverse() {
            return reverse;
        }
    }

    public static final class FakeBakeSetting {
        public FakeBakeSetting() {}

        public void setMakingCurve(final boolean v) {}

        public void setAdjustTracksLen(final boolean v) {}

        public void setAudioLevelLimit(final float v) {}

        public void setMicInput(final boolean v) {}

        public void setAudioLevelEffectRatio(final float v) {}
    }

    public static final class FakeCriAnalyzer {
        public FakeCriAnalyzer(final Object setting) {
            FakeHost.analyzerSettingArg.set(setting);
        }

        public float[][] analyze(final File file, final Object bakeSetting, final double sampleRate) {
            FakeHost.analyzeCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeHost.analyzeOnEdtCount.incrementAndGet();
            }
            return new float[30][1];
        }

        public Map<String, Float> getInitialParams() {
            return new LinkedHashMap<>(Map.of("ParamMouthOpenY", 0.0f));
        }

        public Map<String, Float> stepFrame(
                final float[] sample, final int frame, final Map<String, Float> prev, final Map<String, Float> work) {
            FakeHost.stepCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeHost.stepOnEdtCount.incrementAndGet();
            }
            return Map.of("ParamMouthOpenY", Math.min(1.0f, frame * 0.05f));
        }
    }

    public static final class FakeResampler {
        public static final FakeResampler INSTANCE = new FakeResampler();

        public float[][] resample(final float[][] in, final double targetFps, final double sourceRate) {
            FakeHost.resampleCallCount.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                FakeHost.resampleOnEdtCount.incrementAndGet();
            }
            return new float[15][1];
        }
    }

    public static final class FakeParamAttr {
        final String id;
        final FakeTrack track;
        final Map<Integer, Double> keyframes = new TreeMap<>();

        FakeParamAttr(final String id) {
            this(id, null);
        }

        FakeParamAttr(final String id, final FakeTrack track) {
            this.id = id;
            this.track = track;
        }

        public Object track() {
            return track;
        }

        public boolean editable() {
            return true;
        }

        public boolean readOnly() {
            return false;
        }

        public int[] keyFrames() {
            return keyframes.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        public Object value(final int frame) {
            return keyframes.get(frame);
        }

        public void setValueAuto(final int frame, final Object value) {
            keyframes.put(frame, ((Number) value).doubleValue());
        }

        public boolean removeValueAuto(final int frame) {
            return keyframes.remove(frame) != null;
        }
    }

    private static final class RecordingCommitTrack implements AnimationTrack {
        private final AnimationTrack delegate;
        private final FakeParamAttr attr;
        final AtomicReference<Boolean> commitOnEdt = new AtomicReference<>(false);

        RecordingCommitTrack(final AnimationTrack delegate, final FakeParamAttr attr) {
            this.delegate = delegate;
            this.attr = attr;
        }

        @Override
        public String guid() {
            return delegate.guid();
        }

        @Override
        public String name() {
            return delegate.name();
        }

        @Override
        public AnimationTrackKind kind() {
            return delegate.kind();
        }

        @Override
        public int startFrame() {
            return delegate.startFrame();
        }

        @Override
        public int durationFrames() {
            return delegate.durationFrames();
        }

        @Override
        public List<Integer> keyframeFrames() {
            return delegate.keyframeFrames();
        }

        @Override
        public boolean visible() {
            return delegate.visible();
        }

        @Override
        public boolean editable() {
            return delegate.editable();
        }

        @Override
        public boolean muted() {
            return delegate.muted();
        }

        @Override
        public boolean repeat() {
            return delegate.repeat();
        }

        @Override
        public List<AnimationTrack> children() {
            return delegate.children();
        }

        @Override
        public List<AnimationAttribute> attributes() {
            return delegate.attributes();
        }

        @Override
        public Optional<String> linkedModelGuid() {
            return delegate.linkedModelGuid();
        }

        @Override
        public Optional<String> linkedSceneGuid() {
            return delegate.linkedSceneGuid();
        }

        @Override
        public Optional<AnimationTrackMotionSyncState> motionSyncState() {
            return delegate.motionSyncState();
        }

        @Override
        public AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
                final List<MotionSyncSettings.Setting> settings) {
            return delegate.loadTemporaryMotionSyncSettings(settings);
        }

        @Override
        public int setParameterKeyframes(
                final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
            commitOnEdt.set(SwingUtilities.isEventDispatchThread());
            int count = 0;
            for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
                attr.keyframes.putAll(entry.getValue());
                count += entry.getValue().size();
            }
            return count;
        }
    }

    private static final class StubDelegateTrack implements AnimationTrack {
        private final AnimationTrackMotionSyncState state;
        private final AtomicReference<MotionSyncSettings.TrackBakeRequest> receivedBake;

        StubDelegateTrack(
                final AnimationTrackMotionSyncState state,
                final AtomicReference<MotionSyncSettings.TrackBakeRequest> receivedBake) {
            this.state = state;
            this.receivedBake = receivedBake;
        }

        @Override
        public String guid() {
            return "track-1";
        }

        @Override
        public String name() {
            return "Model";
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
            return 60;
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
            return List.of();
        }

        @Override
        public Optional<String> linkedModelGuid() {
            return Optional.empty();
        }

        @Override
        public Optional<String> linkedSceneGuid() {
            return Optional.empty();
        }

        @Override
        public Optional<AnimationTrackMotionSyncState> motionSyncState() {
            return Optional.of(state);
        }

        @Override
        public AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
                final List<MotionSyncSettings.Setting> settings) {
            return state;
        }

        @Override
        public Optional<String> resetTemporaryMotionSyncTarget(final String settingId) {
            return Optional.of(settingId);
        }

        @Override
        public void clearTemporaryMotionSyncSettings() {}

        @Override
        public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
                final MotionSyncSettings.TrackBakeRequest request) {
            receivedBake.set(request);
            return CompletableFuture.completedFuture(new MotionSyncSettings.BakeResult(
                    "TempPerm", request.framesPerSecond(), request.startFrame(), 10, 5, Map.of()));
        }
    }

    private static final class StubAnimationDocument implements AnimationDocument {
        private final AnimationScene scene;

        StubAnimationDocument(final AnimationTrack track) {
            this.scene = new AnimationScene() {
                @Override
                public String name() {
                    return "Scene 1";
                }

                @Override
                public String guid() {
                    return "scene-1";
                }

                @Override
                public Optional<String> tag() {
                    return Optional.empty();
                }

                @Override
                public Map<Integer, String> markers() {
                    return Map.of();
                }

                @Override
                public int startFrame() {
                    return 0;
                }

                @Override
                public int durationFrames() {
                    return 60;
                }

                @Override
                public double framesPerSecond() {
                    return 30.0;
                }

                @Override
                public int width() {
                    return 1280;
                }

                @Override
                public int height() {
                    return 720;
                }

                @Override
                public boolean loopMotion() {
                    return false;
                }

                @Override
                public int workspaceStartFrame() {
                    return 0;
                }

                @Override
                public int workspaceEndFrame() {
                    return 60;
                }

                @Override
                public List<AnimationTrack> tracks() {
                    return List.of(track);
                }
            };
        }

        @Override
        public String animationName() {
            return "AnimA";
        }

        @Override
        public int sceneCount() {
            return 1;
        }

        @Override
        public Optional<String> currentSceneName() {
            return Optional.of("Scene 1");
        }

        @Override
        public List<String> sceneNames() {
            return List.of("Scene 1");
        }

        @Override
        public List<AnimationScene> scenes() {
            return List.of(scene);
        }
    }

    private static final class StubCubismModel implements CubismModel {
        private final List<AnimationDocument> docs;

        StubCubismModel(final List<AnimationDocument> docs) {
            this.docs = docs;
        }

        @Override
        public ModelId id() {
            return new ModelId("model-1");
        }

        @Override
        public Parameters parameters() {
            return null;
        }

        @Override
        public Parts parts() {
            return null;
        }

        @Override
        public Drawables drawables() {
            return null;
        }

        @Override
        public Deformers deformers() {
            return null;
        }

        @Override
        public Glues glues() {
            return null;
        }

        @Override
        public List<AnimationDocument> animationDocuments() {
            return docs;
        }

        @Override
        public void update() {}
    }
}
