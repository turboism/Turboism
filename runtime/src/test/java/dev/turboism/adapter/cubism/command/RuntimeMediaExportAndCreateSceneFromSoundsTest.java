package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCreateSceneFromSoundsRequest;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.Stubs;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RuntimeMediaExportAndCreateSceneFromSoundsTest {

    @TempDir
    Path tempDir;

    @Test
    void mediaExportCommandsRequireActiveWriteGrantAndRouteTypedOptions() throws Exception {
        final Path outMp4 = tempDir.resolve("scene.mp4");
        final Path outGif = tempDir.resolve("scene.gif");
        final Path outPng = tempDir.resolve("frame.png");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final List<ResolvedEditorFileCommand> executed = new ArrayList<>();
            final EditorCommandAdapter recordingAdapter = recordingAdapter(executed, new ArrayList<>());
            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_PROCESS, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());
            final CubismPermissionGate noProcessGate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());

            final RuntimeUserFileAccessService mp4Files = fileService(outMp4, scheduler, scope);
            final UserFileHandle mp4Write = requestGrant(mp4Files, "mp4", UserFileMode.WRITE);
            final RuntimeEditorCommandService deniedVideoService =
                    new RuntimeEditorCommandService(recordingAdapter, noProcessGate, mp4Files);
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    deniedVideoService
                            .execute(new EditorFileCommandRequest(
                                    EditorFileCommand.EXPORT_VIDEO,
                                    mp4Write,
                                    EditorOverwritePolicy.REPLACE_EXISTING,
                                    Optional.of(EditorVideoExportOptions.defaults())))
                            .status());
            assertEquals(0, executed.size());

            final RuntimeEditorCommandService mp4Service =
                    new RuntimeEditorCommandService(recordingAdapter, gate, mp4Files);

            final EditorCommandResult videoResult = mp4Service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.EXPORT_VIDEO,
                    mp4Write,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(EditorVideoExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, videoResult.status());
            assertEquals(1, executed.size());
            assertEquals(EditorFileCommand.EXPORT_VIDEO, executed.get(0).command());
            assertTrue(executed.get(0).options().orElseThrow() instanceof EditorVideoExportOptions);

            // READ grant must be rejected for WRITE export command
            Files.writeString(outMp4, "existing");
            final UserFileHandle readGrant = requestGrant(mp4Files, "read", UserFileMode.READ);
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorFileCommandRequest(
                            EditorFileCommand.EXPORT_VIDEO,
                            readGrant,
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            Optional.of(EditorVideoExportOptions.defaults())));
            assertEquals(1, executed.size());

            final RuntimeUserFileAccessService gifFiles = fileService(outGif, scheduler, scope);
            final UserFileHandle gifWrite = requestGrant(gifFiles, "gif", UserFileMode.WRITE);
            final RuntimeEditorCommandService gifService =
                    new RuntimeEditorCommandService(recordingAdapter, gate, gifFiles);
            final EditorCommandResult gifResult = gifService.execute(new EditorFileCommandRequest(
                    EditorFileCommand.EXPORT_ANIMATED_GIF,
                    gifWrite,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(EditorAnimatedGifExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, gifResult.status());
            assertEquals(EditorFileCommand.EXPORT_ANIMATED_GIF, executed.get(1).command());

            final RuntimeUserFileAccessService pngFiles = fileService(outPng, scheduler, scope);
            final UserFileHandle singlePngWrite = requestGrant(pngFiles, "png-single", UserFileMode.WRITE);
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorFileCommandRequest(
                            EditorFileCommand.EXPORT_PNG_SEQUENCE,
                            singlePngWrite,
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            Optional.of(EditorPngSequenceExportOptions.defaults())));
            final UserFileHandle pngWrite = pngFiles.requestBundleWrite(new UserFileRequest(
                            "png", "png", List.of(), UserFileMode.WRITE, UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(2, TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final RuntimeEditorCommandService pngService =
                    new RuntimeEditorCommandService(recordingAdapter, gate, pngFiles);
            final EditorCommandResult pngResult = pngService.execute(new EditorFileCommandRequest(
                    EditorFileCommand.EXPORT_PNG_SEQUENCE,
                    pngWrite,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(EditorPngSequenceExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, pngResult.status());
            assertEquals(EditorFileCommand.EXPORT_PNG_SEQUENCE, executed.get(2).command());
            assertTrue(executed.get(2).bundleScoped());
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void createSceneFromSoundsResolvesReadGrantsAndRejectsRevokedHandles() throws Exception {
        final Path wav = tempDir.resolve("voice.wav");
        Files.writeString(wav, "RIFF");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final List<List<File>> soundCalls = new ArrayList<>();
            final EditorCommandAdapter recordingAdapter = recordingAdapter(new ArrayList<>(), soundCalls);
            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                            Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test")),
                    ignored -> {},
                    Clock.systemUTC());
            final RuntimeUserFileAccessService files = fileService(wav, scheduler, scope);
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(recordingAdapter, gate, files);

            final UserFileHandle readGrant = requestGrant(files, "voice", UserFileMode.READ);
            final EditorCreateSceneFromSoundsRequest request =
                    new EditorCreateSceneFromSoundsRequest(List.of(readGrant));
            final EditorCommandResult result = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals(1, soundCalls.size());
            assertEquals(List.of(wav.toRealPath().toFile()), soundCalls.get(0));

            readGrant.revoke();
            final EditorCommandResult revokedResult = service.execute(request);
            assertNotEquals(EditorCommandResult.Status.EXECUTED, revokedResult.status());
            assertEquals(1, soundCalls.size());
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void createSceneFromSoundsThroughVerifiedOperationsBakesLipSyncCopiesTransformAndReusesRegisteredAudio()
            throws Exception {
        final Path wav = tempDir.resolve("dialogue.wav");
        Files.writeString(wav, "RIFF");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams =
                    List.of("ParamMouthOpenY");
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.defaultDuration = 10;

            final VerifiedEditorFileCommandOperationsTest.FakeHost host =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost();
            host.app.viewContext = host.sceneView;
            host.sceneDoc.width = 1280;
            host.sceneDoc.height = 720;
            host.track.visualEffect.xy.value =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost.FakeVector2(12f, 34f);
            host.track.visualEffect.anchorXY.value =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost.FakeVector2(5f, 6f);
            host.track.visualEffect.scaleX.sequence.baseValue = 1.5;
            host.track.visualEffect.scaleY.sequence.baseValue = 0.75;

            final RuntimeUserFileAccessService files = fileService(wav, scheduler, scope);
            final RuntimeEditorCommandService service = verifiedCreateSceneService(host, "5.3.05", files);
            final UserFileHandle readGrant = requestGrant(files, "dialogue", UserFileMode.READ);
            final EditorCreateSceneFromSoundsRequest request =
                    new EditorCreateSceneFromSoundsRequest(List.of(readGrant));

            final EditorCommandResult first = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, first.status());
            assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            assertEquals(-1, host.sceneDoc.animation.resourceManager.rootGroup.lastInsertIndex);
            assertEquals(1, host.sceneDoc.content.addedScenes.size());
            assertEquals(List.of(Boolean.TRUE), host.sceneDoc.content.addedOpenFlags);
            assertEquals(1, host.sceneDoc.content.sceneDocs.size());
            assertEquals(1, host.sceneDoc.editMode.committedGroups.size());
            assertEquals(1, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
            assertEquals(1, host.sceneDoc.content.lastModifiedUpdates);

            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSceneSource createdScene =
                    host.sceneDoc.content.addedScenes.get(0);
            assertEquals("dialogue", createdScene.sceneName);
            assertEquals(1280, createdScene.canvas.pixelWidth);
            assertEquals(720, createdScene.canvas.pixelHeight);
            assertEquals(10, createdScene.movieInfo.duration);
            assertEquals(10, createdScene.movieInfo.workspaceEnd);
            assertEquals(2, createdScene.tracks.size());
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack soundTrack =
                    (VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack) createdScene.tracks.get(0);
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrack modelTrack =
                    (VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrack) createdScene.tracks.get(1);
            assertEquals(wav.toRealPath().toFile(), soundTrack.soundResource.srcFile);
            assertEquals(1, soundTrack.soundLevelCalls);
            assertEquals(10, modelTrack.duration);
            assertEquals(12f, modelTrack.visualEffect.xy.value.x);
            assertEquals(34f, modelTrack.visualEffect.xy.value.y);
            assertEquals(5f, modelTrack.visualEffect.anchorXY.value.x);
            assertEquals(6f, modelTrack.visualEffect.anchorXY.value.y);
            assertEquals(1.5, modelTrack.visualEffect.scaleX.sequence.baseValue);
            assertEquals(0.75, modelTrack.visualEffect.scaleY.sequence.baseValue);
            // Frames 0, 2, 4, 6, 8, 10 -> 6 keyframes baked + 1 optimizeCurve call
            assertEquals(6, modelTrack.lipSyncEffect.soundLevelAttr.sequence.keyframes.size());
            assertEquals(1, modelTrack.lipSyncEffect.soundLevelAttr.sequence.optimizeCount);

            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeLinkedSound firstSound =
                    soundTrack.soundResource;

            // Second call with the same audio file must reuse the registered CResource_Linked_Sound
            final EditorCommandResult second = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, second.status());
            assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            assertEquals(2, host.sceneDoc.content.addedScenes.size());
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSceneSource secondScene =
                    host.sceneDoc.content.addedScenes.get(1);
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack secondSoundTrack =
                    (VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack) secondScene.tracks.get(0);
            org.junit.jupiter.api.Assertions.assertSame(firstSound, secondSoundTrack.soundResource);
        } finally {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams =
                    List.of("ParamMouthOpenY");
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void createSceneFromSoundsSkipsLipSyncWhenModelLacksLipSyncParameters() throws Exception {
        final Path wav = tempDir.resolve("narration.wav");
        Files.writeString(wav, "RIFF");
        try {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams = List.of();
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.defaultDuration = 12;

            final VerifiedEditorFileCommandOperationsTest.FakeHost host =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost();
            host.app.viewContext = host.sceneView;
            final VerifiedTypedEditorCommandOperations ops = host.ops("5.0.00");

            final EditorCommandResult result =
                    ops.executeCreateSceneFromSounds(List.of(wav.toRealPath().toFile()), Optional.empty());
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals(1, host.sceneDoc.content.addedScenes.size());
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSceneSource scene =
                    host.sceneDoc.content.addedScenes.get(0);
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack soundTrack =
                    (VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack) scene.tracks.get(0);
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrack modelTrack =
                    (VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrack) scene.tracks.get(1);
            assertEquals(0, soundTrack.soundLevelCalls);
            assertTrue(modelTrack.lipSyncEffect.soundLevelAttr.sequence.keyframes.isEmpty());
            assertEquals(0, modelTrack.lipSyncEffect.soundLevelAttr.sequence.optimizeCount);
            assertEquals(12, modelTrack.duration);
            assertEquals(12, scene.movieInfo.duration);
            assertEquals(1, host.sceneDoc.editMode.committedGroups.size());
        } finally {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams =
                    List.of("ParamMouthOpenY");
        }
    }

    @Test
    void createSceneFromSoundsRollsBackRootGroupAndSceneDocsOnMidBatchFailure() throws Exception {
        final Path preExistingWav = tempDir.resolve("existing.wav");
        final Path firstWav = tempDir.resolve("line1.wav");
        final Path failingWav = tempDir.resolve("line2.wav");
        Files.writeString(preExistingWav, "RIFF");
        Files.writeString(firstWav, "RIFF");
        Files.writeString(failingWav, "RIFF");
        try {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams =
                    List.of("ParamMouthOpenY");
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.defaultDuration = 8;

            // Case 1: getSoundLevel throws on the second audio file
            final VerifiedEditorFileCommandOperationsTest.FakeHost host1 =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost();
            host1.app.viewContext = host1.sceneView;
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeLinkedSound preExisting =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost.FakeLinkedSound(
                            preExistingWav.toRealPath().toFile());
            host1.sceneDoc.animation.resourceManager.rootGroup.add(preExisting, -1);

            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile =
                    failingWav.toRealPath().toFile();
            final EditorCommandResult failedOnLipSync = host1.ops("5.3.05")
                    .executeCreateSceneFromSounds(
                            List.of(
                                    firstWav.toRealPath().toFile(),
                                    failingWav.toRealPath().toFile()),
                            Optional.empty());
            assertEquals(EditorCommandResult.Status.FAILED, failedOnLipSync.status());
            assertEquals(1, host1.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            org.junit.jupiter.api.Assertions.assertSame(
                    preExisting, host1.sceneDoc.animation.resourceManager.rootGroup.entries.get(0));
            assertTrue(host1.sceneDoc.content.sceneDocs.isEmpty());
            assertTrue(host1.sceneDoc.content.addedScenes.isEmpty());
            assertTrue(!host1.sceneDoc.editMode.isEditing());
            assertEquals(1, host1.sceneDoc.editMode.cancelCount);
            assertTrue(host1.sceneDoc.editMode.committedGroups.isEmpty());

            // Case 2: addScene throws on the second scene after first scene was already added
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
            final VerifiedEditorFileCommandOperationsTest.FakeHost host2 =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost();
            host2.app.viewContext = host2.sceneView;
            host2.sceneDoc.animation.resourceManager.rootGroup.add(preExisting, -1);
            host2.sceneDoc.content.failOnAddSceneCall = 2;

            final EditorCommandResult failedOnAddScene = host2.ops("5.3.05")
                    .executeCreateSceneFromSounds(
                            List.of(
                                    firstWav.toRealPath().toFile(),
                                    failingWav.toRealPath().toFile()),
                            Optional.empty());
            assertEquals(EditorCommandResult.Status.FAILED, failedOnAddScene.status());
            assertEquals(1, host2.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            org.junit.jupiter.api.Assertions.assertSame(
                    preExisting, host2.sceneDoc.animation.resourceManager.rootGroup.entries.get(0));
            assertTrue(host2.sceneDoc.content.sceneDocs.isEmpty());
            assertEquals(1, host2.sceneDoc.content.deletedScenes.size());
            assertTrue(!host2.sceneDoc.editMode.isEditing());
            assertEquals(1, host2.sceneDoc.editMode.cancelCount);
            assertTrue(host2.sceneDoc.editMode.committedGroups.isEmpty());
        } finally {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
        }
    }

    @Test
    void createSceneFromSoundsSupportsAtomicGroupUndoAndRedoPreservingPreExistingResources() throws Exception {
        final Path existingWav = tempDir.resolve("reused.wav");
        final Path newWav = tempDir.resolve("fresh.wav");
        Files.writeString(existingWav, "RIFF");
        Files.writeString(newWav, "RIFF");
        try {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams =
                    List.of("ParamMouthOpenY");
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.defaultDuration = 6;

            final VerifiedEditorFileCommandOperationsTest.FakeHost host =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost();
            host.app.viewContext = host.sceneView;
            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeLinkedSound preExisting =
                    new VerifiedEditorFileCommandOperationsTest.FakeHost.FakeLinkedSound(
                            existingWav.toRealPath().toFile());
            host.sceneDoc.animation.resourceManager.rootGroup.add(preExisting, -1);

            final EditorCommandResult result = host.ops("5.3.05")
                    .executeCreateSceneFromSounds(
                            List.of(
                                    existingWav.toRealPath().toFile(),
                                    newWav.toRealPath().toFile()),
                            Optional.empty());
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals(2, host.sceneDoc.content.sceneDocs.size());
            assertEquals(2, host.sceneDoc.content.addedScenes.size());
            assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), host.sceneDoc.content.addedOpenFlags);
            assertEquals(2, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            assertEquals(1, host.sceneDoc.editMode.committedGroups.size());
            assertEquals(1, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
            assertEquals(1, host.sceneDoc.content.lastModifiedUpdates);

            final VerifiedEditorFileCommandOperationsTest.FakeHost.FakeGroupUndo groupUndo =
                    host.sceneDoc.editMode.committedGroups.get(0);

            // Undo: deletes both scenes and removes ONLY the newly added sound resource
            groupUndo.undo();
            assertTrue(host.sceneDoc.content.sceneDocs.isEmpty());
            assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
            assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            org.junit.jupiter.api.Assertions.assertSame(
                    preExisting, host.sceneDoc.animation.resourceManager.rootGroup.entries.get(0));
            assertEquals(2, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
            assertEquals(2, host.sceneDoc.content.lastModifiedUpdates);

            // Redo: restores both scenes and re-inserts the newly added sound resource
            groupUndo.redo();
            assertEquals(2, host.sceneDoc.content.sceneDocs.size());
            assertEquals(2, host.sceneDoc.content.addedScenes.size());
            assertEquals(2, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            assertEquals(3, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
            assertEquals(3, host.sceneDoc.content.lastModifiedUpdates);

            // Second Undo: confirms redo re-tracked added docs and resource entries accurately
            groupUndo.undo();
            assertTrue(host.sceneDoc.content.sceneDocs.isEmpty());
            assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
            org.junit.jupiter.api.Assertions.assertSame(
                    preExisting, host.sceneDoc.animation.resourceManager.rootGroup.entries.get(0));
        } finally {
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeModelTrackCompanion.nextLipSyncParams =
                    List.of("ParamMouthOpenY");
            VerifiedEditorFileCommandOperationsTest.FakeHost.FakeSoundTrack.failSoundLevelForFile = null;
        }
    }

    private static RuntimeEditorCommandService verifiedCreateSceneService(
            final VerifiedEditorFileCommandOperationsTest.FakeHost host,
            final String version,
            final RuntimeUserFileAccessService files) {
        final VerifiedTypedEditorCommandOperations ops = host.ops(version);
        final EditorCommandAdapter verifiedAdapter = new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of();
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                return ops.execute(command);
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return ops.execute(command);
            }

            @Override
            public EditorCommandResult executeCreateSceneFromSounds(
                    final List<File> soundFiles, final Optional<String> targetModelName) {
                return ops.executeCreateSceneFromSounds(soundFiles, targetModelName);
            }
        };
        final CubismPermissionGate gate = new CubismPermissionGate(
                "test.plugin",
                List.of(
                        Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test")),
                ignored -> {},
                Clock.systemUTC());
        return new RuntimeEditorCommandService(verifiedAdapter, gate, files);
    }

    @Test
    void userFileGrantResolverRejectsCrossPluginHandlesAndMissingCaller() throws Exception {
        final Path wav = tempDir.resolve("owned.wav");
        Files.writeString(wav, "RIFF");
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        try {
            final RuntimeUserFileAccessService files = fileService(wav, scheduler, scope);
            final UserFileHandle readGrant = requestGrant(files, "owned", UserFileMode.READ);
            assertEquals(
                    wav.toRealPath(),
                    dev.turboism.userfile.UserFileGrantResolver.resolveReadFile("test.plugin", readGrant));
            org.junit.jupiter.api.Assertions.assertNull(
                    dev.turboism.userfile.UserFileGrantResolver.resolveReadFile("other.plugin", readGrant));
            org.junit.jupiter.api.Assertions.assertNull(
                    dev.turboism.userfile.UserFileGrantResolver.resolveReadFile(null, readGrant));
        } finally {
            scope.close();
            if (!scheduler.isClosed()) {
                scheduler.shutdown();
            }
        }
    }

    private static RuntimeUserFileAccessService fileService(
            final Path path, final RuntimeScheduler scheduler, final DisposableScope scope) {
        return new RuntimeUserFileAccessService(
                "test.plugin",
                Set.of(
                        PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                        PermissionIds.TURBOISM_FILE_READ,
                        PermissionIds.TURBOISM_FILE_WRITE),
                UserFileGrantSource.fixedSelection(path),
                new RuntimePluginTaskScheduler("test.plugin", scheduler, scope),
                scope);
    }

    private static UserFileHandle requestGrant(
            final RuntimeUserFileAccessService service, final String purpose, final UserFileMode mode)
            throws Exception {
        return service.request(new UserFileRequest(purpose, purpose, List.of(), mode, UserFileLifetime.UNTIL_DISABLE))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS)
                .handle()
                .orElseThrow();
    }

    private static EditorCommandAdapter recordingAdapter(
            final List<ResolvedEditorFileCommand> fileCommands, final List<List<File>> soundCalls) {
        return new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of();
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                fileCommands.add(command);
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult executeCreateSceneFromSounds(
                    final List<File> soundFiles, final Optional<String> targetModelName) {
                soundCalls.add(List.copyOf(soundFiles));
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, "createSceneFromSounds");
            }
        };
    }
}
