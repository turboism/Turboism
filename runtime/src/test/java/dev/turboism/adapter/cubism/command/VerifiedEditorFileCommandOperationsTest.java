package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.export.AnimationDeserializeContextSupport;
import dev.turboism.adapter.cubism.command.export.MediaFrameExportPipeline;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelTrackSelectionOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.EditorMotionImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorSceneImportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedEditorFileCommandOperationsTest {

    @TempDir
    Path tempDir;

    @Test
    void executesCsvExportAndImportForModelIdsAndParameters() throws Exception {
        NativeCsvEngineBridgeTest.NativeCsvFakeHost host = new NativeCsvEngineBridgeTest.NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);

        Path idCsv = tempDir.resolve("ids.csv");
        EditorCommandResult exportIds = ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS, idCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, exportIds.status());
        String exportedIds = Files.readString(idCsv);
        assertTrue(exportedIds.contains("GUID,Types,ID,Name,Label color"));
        assertTrue(exportedIds.contains(host.artMesh.guid.uuid + ",ARTMESH,ArtMesh1,Face,NONE:#FFFFFF"));

        Files.writeString(
                idCsv,
                "GUID,Types,ID,Name,Label color\n"
                        + host.artMesh.guid.uuid
                        + ",ARTMESH,ArtMeshFaceRenamed,RenamedFace,PRESET:#FF0000\n");
        EditorCommandResult importIds = ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, idCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, importIds.status());
        assertEquals("ArtMeshFaceRenamed", host.artMesh.id);
        assertEquals("RenamedFace", host.artMesh.localName);
        assertEquals("PRESET:#FF0000", host.artMesh.labelColor);
        assertEquals(1, host.editMode.committedCount);
        assertEquals(1, host.csvEngine.refreshCount);

        Path paramCsv = tempDir.resolve("params.csv");
        EditorCommandResult exportParams =
                ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER, paramCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, exportParams.status());
        String exportedParams = Files.readString(paramCsv);
        assertTrue(exportedParams.contains("GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color"));
        assertTrue(exportedParams.contains(
                host.param.guid.uuid + ",PARAMETER,ParamAngleX,Angle X,ParamGroupHead,-30.0,0.0,30.0,false,Head X,"));

        Files.writeString(
                paramCsv,
                "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n"
                        + host.param.guid.uuid
                        + ",PARAMETER,ParamAngleXRenamed,Head X,ParamGroupHead,-45,5,45,true,Updated,\n");
        EditorCommandResult importParams =
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, paramCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, importParams.status());
        assertEquals("ParamAngleXRenamed", host.param.id.idString);
        assertEquals("Head X", host.param.name);
        assertEquals(-45f, host.param.min);
        assertEquals(5f, host.param.def);
        assertEquals(45f, host.param.max);
        assertTrue(host.param.repeat);
        assertEquals("Updated", host.param.description);
        assertEquals(1, host.completePack.updateParameterCount);
        assertEquals(2, host.editMode.committedCount);
        assertEquals(2, host.csvEngine.refreshCount);
    }

    @Test
    void csvImportsShortCircuitNoOpsAndRollBackOnMidBatchFailure() throws Exception {
        NativeCsvEngineBridgeTest.NativeCsvFakeHost host = new NativeCsvEngineBridgeTest.NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);

        Path noopIds = tempDir.resolve("noop-ids.csv");
        Files.writeString(noopIds, "GUID,Types,ID,Name,Label color\n");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, noopIds))
                        .status());
        assertEquals(0, host.editMode.beginLabels.size(), "header-only model ID CSV must not open an edit session");

        Path noopParams = tempDir.resolve("noop-params.csv");
        Files.writeString(noopParams, "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, noopParams))
                        .status());
        assertEquals(0, host.editMode.beginLabels.size(), "header-only parameter CSV must not open an edit session");

        host.aliasObj.failOnApply = true;
        Path failingIds = tempDir.resolve("fail-ids.csv");
        Files.writeString(
                failingIds,
                "GUID,Types,ID,Name,Label color\n"
                        + host.artMesh.guid.uuid
                        + ",ARTMESH,ArtMeshShouldRollBack,ShouldRollBack,\n"
                        + host.aliasObj.guid.uuid
                        + ",ALIAS,AliasBoom,Boom,\n");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, failingIds))
                        .status());
        assertEquals("ArtMesh1", host.artMesh.id, "first converted object ID must roll back on mid-batch failure");
        assertEquals("Face", host.artMesh.localName, "first renamed object must roll back on mid-batch failure");
        assertEquals("Alias1", host.aliasObj.id);
        assertEquals(1, host.editMode.abortedCount);
        assertEquals(0, host.editMode.committedCount);
    }

    @Test
    void executesExportPhysicsMotionEmbeddedModelAndTemplate() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path physicsFile = tempDir.resolve("model.physics3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_PHYSICS_SETTINGS, physicsFile))
                        .status());
        assertEquals(Boolean.FALSE, host.modelSource.physicsSet.lastIgnorePhysicsFps);
        assertTrue(Files.readString(physicsFile).contains("PhysicsSettingCount"));

        Path physicsIgnoreFpsFile = tempDir.resolve("model-no-fps.physics3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(
                                resolved(
                                        EditorFileCommand.EXPORT_PHYSICS_SETTINGS,
                                        physicsIgnoreFpsFile,
                                        java.util.Optional.of(new dev.turboism.sdk.cubism.command
                                                .EditorFileCommandOptions.PhysicsSettingsExportOptions(true))))
                        .status());
        assertEquals(Boolean.TRUE, host.modelSource.physicsSet.lastIgnorePhysicsFps);
        assertTrue(Files.readString(physicsIgnoreFpsFile).contains("PhysicsSettingCount"));

        Path physicsKeepFpsFile = tempDir.resolve("model-keep-fps.physics3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(
                                resolved(
                                        EditorFileCommand.EXPORT_PHYSICS_SETTINGS,
                                        physicsKeepFpsFile,
                                        java.util.Optional.of(new dev.turboism.sdk.cubism.command
                                                .EditorFileCommandOptions.PhysicsSettingsExportOptions(false))))
                        .status());
        assertEquals(Boolean.FALSE, host.modelSource.physicsSet.lastIgnorePhysicsFps);

        Path mocFile = tempDir.resolve("model.moc3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolvedBundle(EditorFileCommand.EXPORT_EMBEDDED_MODEL, mocFile))
                        .status());
        byte[] mocBytes = Files.readAllBytes(mocFile);
        assertEquals('M', mocBytes[0]);
        assertEquals('O', mocBytes[1]);
        assertEquals('C', mocBytes[2]);
        assertEquals('3', mocBytes[3]);
        assertTrue(Files.isRegularFile(tempDir.resolve("model.1/texture_00.png")));
        assertTrue(Files.readString(tempDir.resolve("model.model3.json")).contains("model.moc3"));
        assertTrue(Files.readString(tempDir.resolve("model.physics3.json")).contains("PhysicsSettingCount"));
        assertTrue(Files.readString(tempDir.resolve("model.cdi3.json")).contains("DisplayInfo"));
        assertModelJsonReferencesExist(tempDir, tempDir.resolve("model.model3.json"));

        Path tplFile = tempDir.resolve("template.cmo3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tplFile))
                        .status());
        assertEquals(1, host.exportedTemplates.size());
        assertEquals(tplFile, host.exportedTemplates.get(0).modelFile());
        assertFalse(host.exportedTemplates.get(0).bundleScoped());
        assertTrue(Files.isRegularFile(tplFile));
        assertTrue(Files.size(tplFile) > 0L);
        assertFalse(Files.exists(tempDir.resolve("thumbnail.png")));
        assertFalse(Files.exists(tempDir.resolve("template.json")));

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.MODELING_TEMPLATE, tplFile))
                        .status());
        assertEquals(List.of(tplFile.toFile()), host.appliedTemplates);
        assertNull(host.app.lastOpenedFile, "MODELING_TEMPLATE must not open a new document via FILE_OPEN_MODEL");

        // Switch to scene view context for animation commands
        host.app.viewContext = host.sceneView;

        Path motionFile = tempDir.resolve("scene.motion3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_MOTION, motionFile))
                        .status());
        assertTrue(Files.readString(motionFile).contains("\"Version\":3"));
        assertTrue(Files.readString(motionFile).contains("v53-motion"));

        Path legacyMotionFile = tempDir.resolve("legacy.motion3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                host.ops("5.0.00")
                        .execute(resolved(EditorFileCommand.EXPORT_MOTION, legacyMotionFile))
                        .status());
        assertTrue(Files.readString(legacyMotionFile).contains("legacy-motion"));

        // Import motion across all 3 version stages: 5.0.00-5.2.03, 5.3.00-5.3.03, and 5.3.04-5.3.05
        String validMotionJson = """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.5, "Fps": 30.0, "AreBeziersRestricted": true },
                  "Curves": []
                }
                """;
        Path importJson = tempDir.resolve("valid.motion3.json");
        Files.writeString(importJson, validMotionJson);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                host.ops("5.0.00")
                        .execute(resolved(EditorFileCommand.IMPORT_MOTION, importJson))
                        .status());
        assertEquals(importJson.toFile(), FakeHost.FakeLegacyMotionImporter.INSTANCE.lastFile);
        assertTrue(FakeHost.FakeLegacyMotionImporter.INSTANCE.lastOverwrite);
        assertTrue(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                host.ops("5.3.02")
                        .execute(resolved(
                                EditorFileCommand.IMPORT_MOTION,
                                importJson,
                                Optional.of(new EditorMotionImportOptions(
                                        EditorModelTrackTarget.first(),
                                        false,
                                        0.001d,
                                        EditorMotionImportOptions.VersionMismatchPolicy.REJECT))))
                        .status());
        assertEquals(importJson.toFile(), FakeHost.FakeV5300MotionImporter.INSTANCE.lastFile);
        assertTrue(
                FakeHost.FakeV5300MotionImporter.INSTANCE.lastOverwrite,
                "host 3rd boolean argument must always be true to keep Undo and timeline UI refresh enabled");
        assertTrue(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, importJson))
                        .status());
        assertEquals(importJson.toFile(), FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile);
        assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastOverwrite);
        assertTrue(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);

        Path can3File = tempDir.resolve("other.can3");
        Files.writeString(can3File, "can3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, can3File))
                        .status());
        assertEquals(can3File.toFile(), FakeHost.FakeSerializer.INSTANCE.lastFile);
        assertEquals(1, host.sceneDoc.content.addedScenes.size());
        assertEquals(1, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
        assertEquals(1, host.sceneDoc.content.lastModifiedUpdates);

        Path newModel = tempDir.resolve("replacement.cmo3");
        writeValidCmo3(newModel);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, newModel)).status());
        assertEquals(newModel.toFile(), ((FakeHost.FakeLinkedModel) host.track.lastResetRef).file);

        Path newRes = tempDir.resolve("resource.cmo3");
        writeValidCmo3(newRes);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, newRes))
                        .status());
        assertEquals(newRes.toFile(), ((FakeHost.FakeFileResource) host.track.resourceRef()).srcFile);
        assertEquals(2, ((FakeHost.FakeFileResource) host.track.resourceRef()).reloadWithContextCount);
    }

    @Test
    void createSceneFromSoundsRegistersAndReusesLinkedSoundResources() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops = host.ops("5.3.05");
        Path existingWav = tempDir.resolve("existing.wav");
        Path newWav = tempDir.resolve("new.wav");
        Files.writeString(existingWav, "RIFF");
        Files.writeString(newWav, "RIFF");

        FakeHost.FakeLinkedSound preRegistered = new FakeHost.FakeLinkedSound(existingWav.toFile());
        host.sceneDoc.animation.resourceManager.rootGroup.add(preRegistered, -1);

        var result = ops.executeCreateSceneFromSounds(List.of(existingWav.toFile(), newWav.toFile()), Optional.empty());
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(2, host.sceneDoc.content.addedScenes.size());
        FakeHost.FakeSoundTrack firstSoundTrack = (FakeHost.FakeSoundTrack)
                host.sceneDoc.content.addedScenes.get(0).tracks.get(0);
        FakeHost.FakeSoundTrack secondSoundTrack = (FakeHost.FakeSoundTrack)
                host.sceneDoc.content.addedScenes.get(1).tracks.get(0);
        assertSame(preRegistered, firstSoundTrack.soundResource);
        assertEquals(newWav.toFile(), secondSoundTrack.soundResource.srcFile);
        assertEquals(2, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
        assertEquals(-1, host.sceneDoc.animation.resourceManager.rootGroup.lastInsertIndex);
    }

    @Test
    void importSceneFromAnimationHandlesDeserializationFailureEmptyScenesAndLegacyVersion() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops5305 = host.ops("5.3.05");
        var ops5002 = host.ops("5.0.02");

        // 5.0.02 must remain UNSUPPORTED_VERSION (5.0.03- version gate)
        Path validCan3 = tempDir.resolve("valid.can3");
        Files.writeString(validCan3, "can3");
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                ops5002.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, validCan3))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());

        // Corrupted .can3 -> FAILED without mutating target content
        Path corruptCan3 = tempDir.resolve("corrupt.can3");
        Files.writeString(corruptCan3, "CORRUPT");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, corruptCan3))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(0, host.sceneDoc.content.lastModifiedUpdates);

        // Empty scene list -> INVALID_STATE without mutating target content
        Path emptyCan3 = tempDir.resolve("empty.can3");
        Files.writeString(emptyCan3, "EMPTY");
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, emptyCan3))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(0, host.sceneDoc.content.lastModifiedUpdates);

        // Multi-scene .can3 failing during deepCopy on scene 2 -> FAILED with zero scenes added
        FakeHost.FakeSceneDoc preExistingDoc = new FakeHost.FakeSceneDoc(List.of());
        host.sceneDoc.content.sceneDocs.add(preExistingDoc);
        Path failCopySecond = tempDir.resolve("fail-copy-second.can3");
        Files.writeString(failCopySecond, "TWO_SCENES_FAIL_COPY_SECOND");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, failCopySecond))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(List.of(preExistingDoc), host.sceneDoc.content.sceneDocs);
        assertEquals(0, host.sceneDoc.content.deletedScenes.size());

        // Multi-scene .can3 failing during addScene on scene 2 -> rolls back scene 1 via deleteScene
        Path twoScenes = tempDir.resolve("two-scenes.can3");
        Files.writeString(twoScenes, "TWO_SCENES");
        host.sceneDoc.content.failOnAddSceneCall = 2;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, twoScenes))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(List.of(preExistingDoc), host.sceneDoc.content.sceneDocs);
        assertEquals(1, host.sceneDoc.content.deletedScenes.size());
        assertEquals(0, host.sceneDoc.content.lastModifiedUpdates);
        assertFalse(host.sceneDoc.editMode.isEditing());
        assertEquals(2, host.sceneDoc.editMode.cancelCount);
        assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());
    }

    @Test
    void importSceneFromAnimationSupportsFilteringTagSuffixOpenFlagAndCompositeUndoRedo() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops = host.ops("5.3.05");

        Path threeScenes = tempDir.resolve("three-named.can3");
        Files.writeString(threeScenes, "THREE_NAMED_SCENES");

        // 1) Selective filtering by sceneNames + sceneGuids, tagSuffix, openImportedScenes=true
        var options = new EditorSceneImportOptions(List.of("Intro"), List.of("guid-idle"), Optional.of("v2"), true);
        var result = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                threeScenes,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(options)));
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(2, host.sceneDoc.content.addedScenes.size());
        assertEquals(List.of(true, true), host.sceneDoc.content.addedOpenFlags);
        assertEquals("Intro", host.sceneDoc.content.addedScenes.get(0).getSceneName());
        assertEquals("v2", host.sceneDoc.content.addedScenes.get(0).getTag());
        assertEquals("Idle", host.sceneDoc.content.addedScenes.get(1).getSceneName());
        assertEquals("BaseTag v2", host.sceneDoc.content.addedScenes.get(1).getTag());
        assertEquals(1, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
        assertEquals(1, host.sceneDoc.content.lastModifiedUpdates);
        assertFalse(host.sceneDoc.editMode.isEditing());
        assertEquals(1, host.sceneDoc.editMode.committedGroups.size());

        // Single Undo removes both scenes in reverse order and refreshes
        var firstDoc = host.sceneDoc.content.sceneDocs.get(0);
        var secondDoc = host.sceneDoc.content.sceneDocs.get(1);
        var group = host.sceneDoc.editMode.committedGroups.get(0);
        group.undo();
        assertTrue(host.sceneDoc.content.sceneDocs.isEmpty());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(List.of(secondDoc, firstDoc), host.sceneDoc.content.deletedScenes);
        assertEquals(2, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
        assertEquals(2, host.sceneDoc.content.lastModifiedUpdates);

        // Single Redo re-adds both copied scenes with openImportedScenes=true and refreshes
        group.redo();
        assertEquals(2, host.sceneDoc.content.sceneDocs.size());
        assertEquals(2, host.sceneDoc.content.addedScenes.size());
        assertEquals(List.of(true, true, true, true), host.sceneDoc.content.addedOpenFlags);
        assertEquals("v2", host.sceneDoc.content.addedScenes.get(0).getTag());
        assertEquals("BaseTag v2", host.sceneDoc.content.addedScenes.get(1).getTag());
        assertEquals(3, host.sceneDoc.content.completePack.updateManager.updatedContents.size());
        assertEquals(3, host.sceneDoc.content.lastModifiedUpdates);

        // Second Undo cleanly deletes the re-added scene docs
        group.undo();
        assertTrue(host.sceneDoc.content.sceneDocs.isEmpty());
        assertEquals(4, host.sceneDoc.content.deletedScenes.size());
    }

    @Test
    void importSceneFromAnimationRejectsUnmatchedFiltersAndRollsBackOnUndoFailures() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops = host.ops("5.3.05");

        Path threeScenes = tempDir.resolve("three-named-failures.can3");
        Files.writeString(threeScenes, "THREE_NAMED_SCENES");

        // Zero-match filter -> FAILED with zero side effects
        var zeroMatch = new EditorSceneImportOptions(List.of("MissingScene"), List.of(), Optional.empty(), false);
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                                threeScenes,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(zeroMatch)))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());

        // Partial-unmatched explicit filter -> FAILED with zero side effects
        var partialUnmatched =
                new EditorSceneImportOptions(List.of("Intro", "DoesNotExist"), List.of(), Optional.empty(), false);
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                                threeScenes,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(partialUnmatched)))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());

        // Already editing -> INVALID_STATE without mutation
        host.sceneDoc.editMode.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes))
                        .status());
        host.sceneDoc.editMode.editing = false;

        // beginEdit returns null -> FAILED with zero mutation
        host.sceneDoc.editMode.returnNullOnBegin = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        host.sceneDoc.editMode.returnNullOnBegin = false;

        // GroupUndo.addEdit returns false -> rolls back added scenes and cancels open edit
        host.sceneDoc.editMode.rejectAddOnNextGroup = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes))
                        .status());
        assertTrue(host.sceneDoc.content.sceneDocs.isEmpty());
        assertFalse(host.sceneDoc.editMode.isEditing());
        assertEquals(1, host.sceneDoc.editMode.cancelCount);
        host.sceneDoc.editMode.rejectAddOnNextGroup = false;

        // endEdit returns false -> rolls back added scenes and cancels open edit
        host.sceneDoc.editMode.endResult = false;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes))
                        .status());
        assertTrue(host.sceneDoc.content.sceneDocs.isEmpty());
        assertFalse(host.sceneDoc.editMode.isEditing());
        assertEquals(2, host.sceneDoc.editMode.cancelCount);
        assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());
        host.sceneDoc.editMode.endResult = true;

        // Blank tagSuffix normalizes to no-op and default openImportedScenes=false
        var blankSuffix = new EditorSceneImportOptions(List.of("Outro"), List.of(), Optional.of("   "), false);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                                threeScenes,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(blankSuffix)))
                        .status());
        assertEquals(1, host.sceneDoc.content.addedScenes.size());
        assertEquals("   ", host.sceneDoc.content.addedScenes.get(0).getTag());
        assertEquals(false, host.sceneDoc.content.addedOpenFlags.get(host.sceneDoc.content.addedOpenFlags.size() - 1));
    }

    @Test
    void importSceneFromAnimationParsesAndFiltersOffEdtAndCommitsOnEdtThroughAdapter() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(null, null, host.fileResolver("5.3.05"));

        Path threeScenes = tempDir.resolve("off-edt-scenes.can3");
        Files.writeString(threeScenes, "THREE_NAMED_SCENES");

        var edtResponsiveDuringParse = new java.util.concurrent.atomic.AtomicBoolean(false);
        FakeHost.FakeSerializer.INSTANCE.lastGetXmlOnEdt = null;
        FakeHost.FakeSerializer.INSTANCE.lastReadXmlOnEdt = null;
        FakeHost.FakeTimelineHelper.INSTANCE.lastRebindOnEdt = null;
        FakeHost.FakeSerializer.INSTANCE.onGetXmlFromFile = () -> {
            var probe = new java.util.concurrent.CountDownLatch(1);
            javax.swing.SwingUtilities.invokeLater(probe::countDown);
            try {
                edtResponsiveDuringParse.set(probe.await(2, java.util.concurrent.TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };

        try {
            Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
            var options = new EditorSceneImportOptions(List.of("Intro"), List.of("guid-idle"), Optional.of("v2"), true);
            EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                    threeScenes,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(options)));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals(
                    Boolean.FALSE,
                    FakeHost.FakeSerializer.INSTANCE.lastGetXmlOnEdt,
                    "getXmlFromSerializedFile must run off the Swing EDT");
            assertEquals(
                    Boolean.FALSE,
                    FakeHost.FakeSerializer.INSTANCE.lastReadXmlOnEdt,
                    "readXml must run off the Swing EDT");
            assertTrue(edtResponsiveDuringParse.get(), "Swing EDT must remain responsive during off-EDT .can3 parse");
            assertEquals(
                    Boolean.TRUE,
                    FakeHost.FakeTimelineHelper.INSTANCE.lastRebindOnEdt,
                    "rebindResources must run on the Swing EDT");
            assertEquals(Boolean.TRUE, host.sceneDoc.content.lastAddSceneOnEdt, "addScene must run on the Swing EDT");
            assertEquals(
                    Boolean.TRUE,
                    host.sceneDoc.content.lastRefreshOnEdt,
                    "updateLastModifiedTimeOfAllDocs must run on the Swing EDT");

            long[] precheckBefore = baseline.get(VerifiedSnapshotCommandExecutor.SCENE_IMPORT_PRECHECK_LABEL);
            long[] precheckAfter =
                    EdtDispatch.labelSnapshot().get(VerifiedSnapshotCommandExecutor.SCENE_IMPORT_PRECHECK_LABEL);
            assertEquals(
                    1L,
                    (precheckAfter == null ? 0L : precheckAfter[0]) - (precheckBefore == null ? 0L : precheckBefore[0]),
                    "Phase 1 pre-check must be dispatched once from the calling thread");

            long[] commitBefore = baseline.get(VerifiedSnapshotCommandExecutor.SCENE_IMPORT_COMMIT_LABEL);
            long[] commitAfter =
                    EdtDispatch.labelSnapshot().get(VerifiedSnapshotCommandExecutor.SCENE_IMPORT_COMMIT_LABEL);
            assertEquals(
                    1L,
                    (commitAfter == null ? 0L : commitAfter[0]) - (commitBefore == null ? 0L : commitBefore[0]),
                    "Phase 3 host commit must be dispatched once from the calling thread");

            assertEquals(2, host.sceneDoc.content.addedScenes.size());
            assertEquals("Intro", host.sceneDoc.content.addedScenes.get(0).getSceneName());
            assertEquals("Idle", host.sceneDoc.content.addedScenes.get(1).getSceneName());
            assertEquals(1, host.sceneDoc.editMode.committedGroups.size());
        } finally {
            FakeHost.FakeSerializer.INSTANCE.onGetXmlFromFile = null;
        }
    }

    @Test
    void importSceneFromAnimationAbortsWithInvalidStateWhenDocumentSwitchesClosesOrEditsDuringOffEdtParse()
            throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(null, null, host.fileResolver("5.3.05"));

        Path threeScenes = tempDir.resolve("stale-doc.can3");
        Files.writeString(threeScenes, "THREE_NAMED_SCENES");

        try {
            // Case 1: active document switches while off-EDT parse is running
            FakeHost.FakeSceneDoc replacementDoc = new FakeHost.FakeSceneDoc(List.of());
            int rebindsBeforeSwitch = FakeHost.FakeTimelineHelper.INSTANCE.rebindCount;
            FakeHost.FakeSerializer.INSTANCE.onGetXmlFromFile =
                    () -> host.app.viewContext = new FakeHost.FakeSceneViewContext(replacementDoc);
            EditorCommandResult switched =
                    adapter.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes));
            assertEquals(EditorCommandResult.Status.INVALID_STATE, switched.status());
            assertEquals(rebindsBeforeSwitch, FakeHost.FakeTimelineHelper.INSTANCE.rebindCount);
            assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
            assertTrue(replacementDoc.content.addedScenes.isEmpty());
            assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());
            assertEquals(0, host.sceneDoc.content.lastModifiedUpdates);

            // Case 2: active document closes while off-EDT parse is running
            host.app.viewContext = host.sceneView;
            int rebindsBeforeClose = FakeHost.FakeTimelineHelper.INSTANCE.rebindCount;
            FakeHost.FakeSerializer.INSTANCE.onGetXmlFromFile = () -> host.app.viewContext = null;
            EditorCommandResult closed =
                    adapter.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes));
            assertEquals(EditorCommandResult.Status.INVALID_STATE, closed.status());
            assertEquals(rebindsBeforeClose, FakeHost.FakeTimelineHelper.INSTANCE.rebindCount);
            assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
            assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());
            assertEquals(0, host.sceneDoc.content.lastModifiedUpdates);

            // Case 3: active document enters edit mode while off-EDT parse is running
            host.app.viewContext = host.sceneView;
            int rebindsBeforeEdit = FakeHost.FakeTimelineHelper.INSTANCE.rebindCount;
            FakeHost.FakeSerializer.INSTANCE.onGetXmlFromFile = () -> host.sceneDoc.editMode.editing = true;
            EditorCommandResult editing =
                    adapter.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, threeScenes));
            assertEquals(EditorCommandResult.Status.INVALID_STATE, editing.status());
            assertEquals(rebindsBeforeEdit, FakeHost.FakeTimelineHelper.INSTANCE.rebindCount);
            assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
            assertTrue(host.sceneDoc.editMode.committedGroups.isEmpty());
            assertEquals(0, host.sceneDoc.content.lastModifiedUpdates);
        } finally {
            FakeHost.FakeSerializer.INSTANCE.onGetXmlFromFile = null;
            host.sceneDoc.editMode.editing = false;
        }
    }

    @Test
    void importSceneFromAnimationPopulatesNonInteractiveFileResolverValidatesVersionAndRunsSetupAndVerify()
            throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops5305 = host.ops("5.3.05");
        var ops5203 = host.ops("5.2.03");

        // 1) All 6 linked resource types deserialize with non-interactive file resolver, setup(), and 5.3.00+
        // verify$default.
        FakeHost.FakeFileResolver.reset();
        FakeHost.FakeAnimation.resetCounters();
        FakeHost.FakeTimelineHelper.INSTANCE.reset();
        Path allSixCan3 = tempDir.resolve("all-six.can3");
        Files.writeString(allSixCan3, "WITH_ALL_SIX_RESOURCES");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, allSixCan3))
                        .status());
        assertNotNull(FakeHost.FakeFileResolver.lastCreated);
        assertTrue(FakeHost.FakeFileResolver.lastCreated.skipAll);
        assertFalse(FakeHost.FakeFileResolver.lastCreated.interactive);
        assertEquals(allSixCan3.toFile(), FakeHost.FakeFileResolver.lastCreated.savedFile);
        assertEquals(allSixCan3.toFile(), FakeHost.FakeFileResolver.lastCreated.currentFile);
        assertEquals(1, FakeHost.FakeAnimation.setupCalls);
        assertEquals(1, FakeHost.FakeAnimation.verifyDefaultCalls);
        assertTrue(
                FakeHost.FakeTimelineHelper.INSTANCE.reboundInsideEditMode,
                "importSceneRebindResources must execute inside sceneEditModeBeginEdit");
        assertEquals(6, host.sceneDoc.animation.resourceManager.rootGroup.children.size());

        // 2) On 5.2.03, verify$default is absent and must not be required; setup() still runs.
        FakeHost.FakeAnimation.resetCounters();
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops5203.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, allSixCan3))
                        .status());
        assertEquals(1, FakeHost.FakeAnimation.setupCalls);
        assertEquals(0, FakeHost.FakeAnimation.verifyDefaultCalls);

        // 3) Future fileFormatVersion is rejected before readXml with zero mutation.
        int scenesBefore = host.sceneDoc.content.addedScenes.size();
        int resourcesBefore = host.sceneDoc.animation.resourceManager.rootGroup.children.size();
        int committedBefore = host.sceneDoc.editMode.committedGroups.size();
        int cancelsBefore = host.sceneDoc.editMode.cancelCount;
        Path futureCan3 = tempDir.resolve("future.can3");
        Files.writeString(futureCan3, "FUTURE_VERSION");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, futureCan3))
                        .status());
        assertEquals(scenesBefore, host.sceneDoc.content.addedScenes.size());
        assertEquals(resourcesBefore, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertEquals(committedBefore, host.sceneDoc.editMode.committedGroups.size());
        assertEquals(cancelsBefore, host.sceneDoc.editMode.cancelCount);

        // 4) verify$default failure on 5.3.00+ fails closed with zero mutation.
        Path verifyFailCan3 = tempDir.resolve("verify-fail.can3");
        Files.writeString(verifyFailCan3, "VERIFY_FAIL");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops5305.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, verifyFailCan3))
                        .status());
        assertEquals(scenesBefore, host.sceneDoc.content.addedScenes.size());
        assertEquals(resourcesBefore, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertEquals(committedBefore, host.sceneDoc.editMode.committedGroups.size());
        assertEquals(cancelsBefore, host.sceneDoc.editMode.cancelCount);

        // 5) Missing file-resolver aliases fail closed with UNAVAILABLE.
        FakeHost missingResolverHost = new FakeHost();
        missingResolverHost.app.viewContext = missingResolverHost.sceneView;
        missingResolverHost.includeFileResolverSelectors = false;
        var opsMissingResolver = missingResolverHost.ops("5.3.05");
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                opsMissingResolver
                        .execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, allSixCan3))
                        .status());
        assertTrue(missingResolverHost.sceneDoc.content.addedScenes.isEmpty());
    }

    @Test
    void importSceneFromAnimationFailsOpenOnUnknownFileFormatVersion() throws Exception {
        assertEquals(
                -1L,
                AnimationDeserializeContextSupport.parseXmlRootBuildVersion(
                        "<root/>".getBytes(StandardCharsets.UTF_8), "buildVersion"));
        assertEquals(
                -1L,
                AnimationDeserializeContextSupport.parseXmlRootBuildVersion(
                        "<root buildVersion=\"   \"/>".getBytes(StandardCharsets.UTF_8), "buildVersion"));
        assertEquals(
                -1L,
                AnimationDeserializeContextSupport.parseXmlRootBuildVersion(
                        "<root buildVersion=\"not-a-number\"/>".getBytes(StandardCharsets.UTF_8), "buildVersion"));
        assertEquals(
                -1L,
                AnimationDeserializeContextSupport.parseXmlRootBuildVersion(
                        "<root buildVersion=\"-5\"/>".getBytes(StandardCharsets.UTF_8), "buildVersion"));
        assertEquals(
                -1L,
                AnimationDeserializeContextSupport.parseXmlRootBuildVersion(
                        "<root".getBytes(StandardCharsets.UTF_8), "buildVersion"));
        assertEquals(
                50305L,
                AnimationDeserializeContextSupport.parseXmlRootBuildVersion(
                        "<root buildVersion=\"50305\"/>".getBytes(StandardCharsets.UTF_8), "buildVersion"));

        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops = host.ops("5.3.05");

        // Missing fileFormatVersion attribute returns -1L and fails open into readXml.
        Path missingVersionCan3 = tempDir.resolve("missing-version.can3");
        Files.writeString(missingVersionCan3, "MISSING_VERSION");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, missingVersionCan3))
                        .status());
        assertEquals(1, host.sceneDoc.content.addedScenes.size());

        // Unparseable fileFormatVersion attribute returns -1L and fails open into readXml.
        Path unparseableVersionCan3 = tempDir.resolve("unparseable-version.can3");
        Files.writeString(unparseableVersionCan3, "UNPARSEABLE_VERSION");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, unparseableVersionCan3))
                        .status());
        assertEquals(2, host.sceneDoc.content.addedScenes.size());
    }

    @Test
    void importSceneFromAnimationRollsBackReboundResourcesAtomicallyAndSupportsCompositeUndoRedo() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        var ops = host.ops("5.3.05");

        FakeHost.FakeLinkedSound preExistingRes = new FakeHost.FakeLinkedSound(new File("pre-existing.wav"));
        host.sceneDoc.animation.resourceManager.rootGroup.add(preExistingRes, -1);
        FakeHost.FakeSceneDoc preExistingDoc = new FakeHost.FakeSceneDoc(List.of());
        host.sceneDoc.content.sceneDocs.add(preExistingDoc);

        // 1) deepCopy failure on scene 2 after scene 1 rebound resources -> rolls back rebound resources cleanly.
        Path failCopyWithRes = tempDir.resolve("two-res-fail-copy.can3");
        Files.writeString(failCopyWithRes, "TWO_SCENES_WITH_RESOURCES_FAIL_COPY_SECOND");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, failCopyWithRes))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(List.of(preExistingDoc), host.sceneDoc.content.sceneDocs);
        assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertSame(preExistingRes, host.sceneDoc.animation.resourceManager.rootGroup.children.get(0).resourceRef);
        assertFalse(host.sceneDoc.editMode.isEditing());
        assertEquals(1, host.sceneDoc.editMode.cancelCount);

        // 2) addScene failure on scene 2 -> rolls back both scene 1 and all rebound resources.
        Path twoScenesWithRes = tempDir.resolve("two-res.can3");
        Files.writeString(twoScenesWithRes, "TWO_SCENES_WITH_RESOURCES");
        host.sceneDoc.content.failOnAddSceneCall = 2;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, twoScenesWithRes))
                        .status());
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(List.of(preExistingDoc), host.sceneDoc.content.sceneDocs);
        assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertSame(preExistingRes, host.sceneDoc.animation.resourceManager.rootGroup.children.get(0).resourceRef);
        assertEquals(2, host.sceneDoc.editMode.cancelCount);

        // 3) Successful import + composite Undo + Redo removes and restores both scenes AND rebound resources.
        host.sceneDoc.content.failOnAddSceneCall = 0;
        host.sceneDoc.content.addSceneCalls = 0;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, twoScenesWithRes))
                        .status());
        assertEquals(2, host.sceneDoc.content.addedScenes.size());
        assertEquals(4, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertEquals(1, host.sceneDoc.editMode.committedGroups.size());

        FakeHost.FakeGroupUndo group = host.sceneDoc.editMode.committedGroups.get(0);
        group.undo();
        assertTrue(host.sceneDoc.content.addedScenes.isEmpty());
        assertEquals(List.of(preExistingDoc), host.sceneDoc.content.sceneDocs);
        assertEquals(
                1,
                host.sceneDoc.animation.resourceManager.rootGroup.children.size(),
                "Undo must remove newly rebound resources while preserving pre-existing resources");
        assertSame(preExistingRes, host.sceneDoc.animation.resourceManager.rootGroup.children.get(0).resourceRef);

        group.redo();
        assertEquals(2, host.sceneDoc.content.addedScenes.size());
        assertEquals(
                4,
                host.sceneDoc.animation.resourceManager.rootGroup.children.size(),
                "Redo must restore all rebound resources alongside imported scenes");
        assertSame(preExistingRes, host.sceneDoc.animation.resourceManager.rootGroup.children.get(0).resourceRef);
    }

    @Test
    void motionExportAndImportSupportMoc3AndMixedTracksWhileSourceModelCommandsRejectMoc3() throws Exception {
        FakeHost host = new FakeHost();
        FakeHost.FakeMoc3Track moc3Track = new FakeHost.FakeMoc3Track("moc3-guid-1", "Moc3Avatar");
        // 1) MOC3-only scene
        host.app.viewContext = new FakeHost.FakeSceneViewContext(new FakeHost.FakeSceneDoc(List.of(moc3Track)));
        var ops = host.ops("5.3.05");

        Path validMotion = tempDir.resolve("moc3-import.motion3.json");
        Files.writeString(validMotion, "{\"Version\":3,\"Meta\":{\"Duration\":1.0,\"Fps\":30.0},\"Curves\":[]}");

        // Export motion on MOC3-only scene (default, byIndex, byId GUID, byId name)
        for (EditorModelTrackTarget target : List.of(
                EditorModelTrackTarget.first(),
                EditorModelTrackTarget.byIndex(0),
                EditorModelTrackTarget.byId("moc3-guid-1"),
                EditorModelTrackTarget.byId("Moc3Avatar"))) {
            Path out = tempDir.resolve("moc3-out-" + target.hashCode() + ".motion3.json");
            var exportOpts = new EditorMotionExportOptions(
                    target,
                    false,
                    EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                    EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                    EditorMotionExportOptions.CurveExportMode.EXPORT,
                    EditorMotionExportOptions.CurveExportMode.EXPORT,
                    EditorMotionExportOptions.CurveExportMode.EXPORT,
                    true,
                    false,
                    false);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    ops.execute(new ResolvedEditorFileCommand(
                                    EditorFileCommand.EXPORT_MOTION,
                                    out,
                                    EditorOverwritePolicy.REPLACE_EXISTING,
                                    false,
                                    java.util.Optional.of(exportOpts)))
                            .status());
            assertEquals(moc3Track, FakeHost.FakeV53MotionExporter.lastTrack);
        }

        // Import motion on MOC3-only scene (default, byIndex, byId)
        for (EditorModelTrackTarget target : List.of(
                EditorModelTrackTarget.first(),
                EditorModelTrackTarget.byIndex(0),
                EditorModelTrackTarget.byId("moc3-guid-1"))) {
            var importOpts = new EditorMotionImportOptions(
                    target, true, 0.0, EditorMotionImportOptions.VersionMismatchPolicy.REJECT);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    ops.execute(new ResolvedEditorFileCommand(
                                    EditorFileCommand.IMPORT_MOTION,
                                    validMotion,
                                    EditorOverwritePolicy.REJECT_EXISTING,
                                    false,
                                    java.util.Optional.of(importOpts)))
                            .status());
            assertEquals(moc3Track, FakeHost.FakeV5304MotionImporter.INSTANCE.lastTrack);
        }

        // Source-model-only commands still reject MOC3-only tracks
        Path dummyCmo3 = tempDir.resolve("source.cmo3");
        writeValidCmo3(dummyCmo3);
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, dummyCmo3))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, dummyCmo3))
                        .status());
        Path dummyWav = tempDir.resolve("voice.wav");
        Files.writeString(dummyWav, "wav");
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.executeCreateSceneFromSounds(List.of(dummyWav.toFile()), java.util.Optional.empty())
                        .status());

        // 2) Mixed scene: [MOC3 at index 0, LIVE2D_MODEL at index 1]
        host.app.viewContext =
                new FakeHost.FakeSceneViewContext(new FakeHost.FakeSceneDoc(List.of(moc3Track, host.track)));
        Path mixedOut0 = tempDir.resolve("mixed-0.motion3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_MOTION,
                                mixedOut0,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                false,
                                java.util.Optional.of(new EditorMotionExportOptions(
                                        EditorModelTrackTarget.byIndex(0),
                                        false,
                                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                                        true,
                                        false,
                                        false))))
                        .status());
        assertEquals(moc3Track, FakeHost.FakeV53MotionExporter.lastTrack);

        Path mixedOut1 = tempDir.resolve("mixed-1.motion3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_MOTION,
                                mixedOut1,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                false,
                                java.util.Optional.of(new EditorMotionExportOptions(
                                        EditorModelTrackTarget.byIndex(1),
                                        false,
                                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                                        true,
                                        false,
                                        false))))
                        .status());
        assertEquals(host.track, FakeHost.FakeV53MotionExporter.lastTrack);

        // In mixed scene, REPLACE_MODEL byIndex(0) skips MOC3 and targets the first LIVE2D_MODEL track
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL,
                                dummyCmo3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                java.util.Optional.of(
                                        new EditorModelTrackSelectionOptions(EditorModelTrackTarget.byIndex(0)))))
                        .status());
        assertEquals(dummyCmo3.toFile(), ((FakeHost.FakeLinkedModel) host.track.lastResetRef).file);
        // And REPLACE_MODEL byId(moc3-guid-1) returns INVALID_STATE
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL,
                                dummyCmo3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                java.util.Optional.of(new EditorModelTrackSelectionOptions(
                                        EditorModelTrackTarget.byId("moc3-guid-1")))))
                        .status());
    }

    @Test
    void importMotionHandlesCallbackProxyVersionMismatchErrorsMtnNormalizationAndPreflight() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        VerifiedTypedEditorCommandOperations v5305Ops = host.ops("5.3.05");
        VerifiedTypedEditorCommandOperations v5302Ops = host.ops("5.3.02");

        // 5.3.04+ callback proxy rejects out-of-range Version when policy is REJECT
        Path badVersionJson = tempDir.resolve("bad-version.motion3.json");
        Files.writeString(badVersionJson, "{\"Version\": 99, \"Meta\": {\"Duration\": 1.0}, \"Curves\": []}");
        FakeHost.FakeV5304MotionImporter.INSTANCE.simulateVersionMismatch = true;
        FakeHost.FakeV5304MotionImporter.INSTANCE.simulateParseError = false;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                v5305Ops.execute(resolved(
                                EditorFileCommand.IMPORT_MOTION,
                                badVersionJson,
                                Optional.of(new EditorMotionImportOptions(
                                        EditorModelTrackTarget.first(),
                                        true,
                                        0.001d,
                                        EditorMotionImportOptions.VersionMismatchPolicy.REJECT))))
                        .status());
        assertFalse(FakeHost.FakeV5304MotionImporter.INSTANCE.lastVersionCallbackAllowed);

        // 5.3.04+ callback proxy allows out-of-range Version when policy is ALLOW
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5305Ops.execute(resolved(
                                EditorFileCommand.IMPORT_MOTION,
                                badVersionJson,
                                Optional.of(new EditorMotionImportOptions(
                                        EditorModelTrackTarget.first(),
                                        true,
                                        0.001d,
                                        EditorMotionImportOptions.VersionMismatchPolicy.ALLOW))))
                        .status());
        assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastVersionCallbackAllowed);
        FakeHost.FakeV5304MotionImporter.INSTANCE.simulateVersionMismatch = false;

        // 5.3.04+ callback proxy intercepts parse errors without dialogs
        FakeHost.FakeV5304MotionImporter.INSTANCE.simulateParseError = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                v5305Ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, badVersionJson))
                        .status());
        FakeHost.FakeV5304MotionImporter.INSTANCE.simulateParseError = false;

        // Pre-5.3.04 preflight rejects out-of-range Version when policy is REJECT
        FakeHost.FakeV5300MotionImporter.INSTANCE.lastFile = null;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                v5302Ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, badVersionJson))
                        .status());
        assertNull(FakeHost.FakeV5300MotionImporter.INSTANCE.lastFile);

        // Legacy .mtn normalization creates temp .motion3.json, passes valid JSON to host, and cleans up temp file
        Path mtnFile = tempDir.resolve("wave.mtn");
        Files.writeString(mtnFile, "$fps=30\n$fadein=500\nPARAM_ANGLE_X=0,10,20,30\n");
        FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5305Ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, mtnFile))
                        .status());
        assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent.contains("\"Version\": 3"));
        assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent.contains("\"PARAM_ANGLE_X\""));
        assertFalse(
                FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile.exists(),
                "normalized temp .motion3.json file must be deleted in finally block");

        // Malformed JSON and excessive nesting rejected before touching host
        Path brokenJson = tempDir.resolve("broken.motion3.json");
        Files.writeString(brokenJson, "{ invalid");
        FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile = null;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                v5305Ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, brokenJson))
                        .status());
        assertNull(FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile);

        Path deepJson = tempDir.resolve("deep.motion3.json");
        Files.writeString(deepJson, "{".repeat(70) + "}".repeat(70));
        assertEquals(
                EditorCommandResult.Status.FAILED,
                v5305Ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, deepJson))
                        .status());
        assertNull(FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile);

        // Unsupported extension rejected
        Path wrongExt = tempDir.resolve("motion.txt");
        Files.writeString(wrongExt, "hello");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                v5305Ops.execute(resolved(EditorFileCommand.IMPORT_MOTION, wrongExt))
                        .status());
    }

    @Test
    void importMotionStagesTheSourceOffTheEdtSoOneParseFeedsTheNativeImport() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        RecordingMotionImportIo motionIo = new RecordingMotionImportIo();
        VerifiedEditorFileCommandOperations ops = host.fileOps("5.3.05", motionIo);

        Path mtnFile = tempDir.resolve("wave.mtn");
        Files.writeString(mtnFile, "$fps=30\n$fadein=500\nPARAM_ANGLE_X=0,10,20,30\n");
        FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
        FakeHost.FakeV5304MotionImporter.INSTANCE.lastImportOnEdt = null;

        EditorCommandResult mtnResult = ops.importMotion(resolved(EditorFileCommand.IMPORT_MOTION, mtnFile));

        assertEquals(EditorCommandResult.Status.EXECUTED, mtnResult.status());
        assertFalse(motionIo.anyCallOnEdt, "the .mtn read, normalization, and cleanup must leave the EDT");
        assertTrue(motionIo.edtRanDuringRead, "the EDT must stay free to run queued work while the source is read");
        assertEquals(1, motionIo.opens, "one forward read of the source must feed the native import");
        assertEquals(1, motionIo.temporaryWrites);
        assertEquals(1, motionIo.discards);
        assertFalse(motionIo.lastTemporary.toFile().exists(), "the normalized temporary motion file must be removed");
        assertEquals(
                Boolean.TRUE,
                FakeHost.FakeV5304MotionImporter.INSTANCE.lastImportOnEdt,
                "the native import must stay on the EDT");
        assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent.contains("\"Version\": 3"));
        assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent.contains("\"PARAM_ANGLE_X\""));

        // A .json source is preflighted inside the same single forward pass and needs no temporary file.
        Path jsonFile = tempDir.resolve("wave.motion3.json");
        Files.writeString(jsonFile, "{\"Version\": 3, \"Meta\": {\"Duration\": 1.0}, \"Curves\": []}");
        motionIo.reset();
        EditorCommandResult jsonResult = ops.importMotion(resolved(EditorFileCommand.IMPORT_MOTION, jsonFile));

        assertEquals(EditorCommandResult.Status.EXECUTED, jsonResult.status());
        assertFalse(motionIo.anyCallOnEdt, "the .json preflight read must leave the EDT");
        assertTrue(motionIo.edtRanDuringRead);
        assertEquals(1, motionIo.opens, "the .json preflight must read the source exactly once");
        assertEquals(0, motionIo.temporaryWrites);
        assertEquals(jsonFile.toFile(), FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile);
    }

    @Test
    void importMotionDiscardsPreparedMotionWhenTheSceneChangesWhileStaging() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        RecordingMotionImportIo motionIo = new RecordingMotionImportIo();
        // The user closes the scene document while the worker is reading and normalizing the source.
        motionIo.onOpen = () -> host.app.viewContext = null;
        VerifiedEditorFileCommandOperations ops = host.fileOps("5.3.05", motionIo);

        Path mtnFile = tempDir.resolve("abandoned.mtn");
        Files.writeString(mtnFile, "$fps=30\nPARAM_ANGLE_X=0,10,20\n");
        FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile = null;

        EditorCommandResult result = ops.importMotion(resolved(EditorFileCommand.IMPORT_MOTION, mtnFile));

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertNull(FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile, "no native import without a live scene");
        assertEquals(1, motionIo.discards, "the prepared temporary motion file must be removed");
        assertFalse(motionIo.lastTemporary.toFile().exists());
    }

    @Test
    void importMotionAlwaysEnablesHostUndoAndSyncsBezierRestrictedAcrossAllImporterPaths() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        Path motionJson = tempDir.resolve("bezier-sync.motion3.json");
        Files.writeString(
                motionJson,
                "{\"Version\": 3, \"Meta\": {\"Duration\": 1.0, \"AreBeziersRestricted\": false}, \"Curves\": []}");

        try {
            // 3-arg legacy path (5.0.00-5.2.03): overwrite=true and overwrite=false both pass true & sync false
            FakeHost.FakeLegacyMotionImporter.INSTANCE.nextBezierRestricted = false;
            host.sceneDoc.animation.scene.movieInfo.bezierRestricted = true;
            host.sceneDoc.animation.scene.movieInfo.setBezierRestrictedCalls = 0;
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    host.ops("5.0.00")
                            .execute(resolved(
                                    EditorFileCommand.IMPORT_MOTION,
                                    motionJson,
                                    Optional.of(new EditorMotionImportOptions(
                                            EditorModelTrackTarget.first(),
                                            true,
                                            0.001d,
                                            EditorMotionImportOptions.VersionMismatchPolicy.REJECT))))
                            .status());
            assertTrue(FakeHost.FakeLegacyMotionImporter.INSTANCE.lastOverwrite);
            assertFalse(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);
            assertEquals(1, host.sceneDoc.animation.scene.movieInfo.setBezierRestrictedCalls);

            // 3-arg v5.3.00-5.3.03 path: overwrite=false still passes true & syncs true
            FakeHost.FakeV5300MotionImporter.INSTANCE.nextBezierRestricted = true;
            host.sceneDoc.animation.scene.movieInfo.bezierRestricted = false;
            host.sceneDoc.animation.scene.movieInfo.setBezierRestrictedCalls = 0;
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    host.ops("5.3.02")
                            .execute(resolved(
                                    EditorFileCommand.IMPORT_MOTION,
                                    motionJson,
                                    Optional.of(new EditorMotionImportOptions(
                                            EditorModelTrackTarget.first(),
                                            false,
                                            0.001d,
                                            EditorMotionImportOptions.VersionMismatchPolicy.REJECT))))
                            .status());
            assertTrue(FakeHost.FakeV5300MotionImporter.INSTANCE.lastOverwrite);
            assertTrue(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);
            assertEquals(1, host.sceneDoc.animation.scene.movieInfo.setBezierRestrictedCalls);

            // 4-arg callback path (5.3.04-5.3.05): overwrite=true and overwrite=false both pass true & sync false
            FakeHost.FakeV5304MotionImporter.INSTANCE.nextBezierRestricted = false;
            host.sceneDoc.animation.scene.movieInfo.bezierRestricted = true;
            host.sceneDoc.animation.scene.movieInfo.setBezierRestrictedCalls = 0;
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    host.ops("5.3.05")
                            .execute(resolved(
                                    EditorFileCommand.IMPORT_MOTION,
                                    motionJson,
                                    Optional.of(new EditorMotionImportOptions(
                                            EditorModelTrackTarget.first(),
                                            false,
                                            0.001d,
                                            EditorMotionImportOptions.VersionMismatchPolicy.REJECT))))
                            .status());
            assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastOverwrite);
            assertFalse(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);
            assertEquals(1, host.sceneDoc.animation.scene.movieInfo.setBezierRestrictedCalls);
        } finally {
            FakeHost.FakeLegacyMotionImporter.INSTANCE.nextBezierRestricted = true;
            FakeHost.FakeV5300MotionImporter.INSTANCE.nextBezierRestricted = true;
            FakeHost.FakeV5304MotionImporter.INSTANCE.nextBezierRestricted = true;
        }
    }

    @Test
    void importMotionOverlayMergesExistingCurvesOffEdtAndDegeneratesWhenEmpty() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        RecordingMotionImportIo motionIo = new RecordingMotionImportIo();
        VerifiedEditorFileCommandOperations ops = host.fileOps("5.3.05", motionIo);

        Path incomingJson = tempDir.resolve("overlay.motion3.json");
        Files.writeString(incomingJson, """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.5, "Fps": 30.0, "AreBeziersRestricted": false },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamMouthOpenY",
                      "Segments": [0.5, 0.9, 0, 1.5, 0.2]
                    }
                  ]
                }
                """);

        EditorMotionImportOptions overlayOptions = new EditorMotionImportOptions(
                EditorModelTrackTarget.first(), false, 0.001d, EditorMotionImportOptions.VersionMismatchPolicy.REJECT);

        try {
            // Track with existing curves -> exports in Phase 1, merges off-EDT in Phase 2, imports temp file in Phase 3
            FakeHost.FakeV53MotionExporter.nextExportJson = """
                    {
                      "Version": 3,
                      "Meta": { "Duration": 1.0, "Fps": 30.0, "AreBeziersRestricted": true },
                      "Curves": [
                        {
                          "Target": "Parameter",
                          "Id": "ParamAngleX",
                          "Segments": [0.0, 0.0, 1, 0.3, 0.0, 0.7, 25.0, 1.0, 25.0]
                        }
                      ]
                    }
                    """;
            FakeHost.FakeV5304MotionImporter.INSTANCE.nextBezierRestricted = false;
            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
            host.sceneDoc.animation.scene.movieInfo.bezierRestricted = true;

            EditorCommandResult overlayResult = ops.importMotion(
                    resolved(EditorFileCommand.IMPORT_MOTION, incomingJson, Optional.of(overlayOptions)));

            assertEquals(EditorCommandResult.Status.EXECUTED, overlayResult.status());
            assertFalse(FakeHost.FakeV53MotionExporter.lastOutputWorkArea);
            assertEquals(0, FakeHost.FakeV53MotionExporter.lastParameterExportMode);
            assertEquals(0, FakeHost.FakeV53MotionExporter.lastPartOpacityExportMode);
            assertEquals(0, FakeHost.FakeV53MotionExporter.lastModelOpacityExportMode);
            assertEquals(0, FakeHost.FakeV53MotionExporter.lastLipSyncExportMode);
            assertEquals(0, FakeHost.FakeV53MotionExporter.lastEyeBlinkExportMode);
            assertTrue(FakeHost.FakeV53MotionExporter.lastExportEvents);
            assertFalse(FakeHost.FakeV53MotionExporter.lastBakeLipSyncAndEyeBlink);
            assertFalse(
                    FakeHost.FakeV53MotionExporter.lastApplyFrameStepping,
                    "overlay baseline snapshot must not enable frame stepping");
            assertFalse(motionIo.anyCallOnEdt, "overlay read, merge, temp write, and cleanup must stay off the EDT");
            assertTrue(motionIo.edtRanDuringRead);
            assertEquals(1, motionIo.temporaryWrites, "overlay merge must write one temporary merged .motion3.json");
            assertEquals(1, motionIo.discards, "temporary merged .motion3.json must be cleaned up in finally");
            assertFalse(motionIo.lastTemporary.toFile().exists());
            assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastOverwrite);
            assertFalse(host.sceneDoc.animation.scene.movieInfo.bezierRestricted);
            assertNotNull(FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent);
            assertTrue(
                    FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent.contains("ParamAngleX"),
                    "uninvolved existing curve must be preserved in merged payload");
            assertTrue(
                    FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent.contains("ParamMouthOpenY"),
                    "incoming curve must be present in merged payload");

            // Track with no existing curves -> degenerates cleanly to standard import with no temp file
            FakeHost.FakeV53MotionExporter.nextExportJson =
                    "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"Fps\":30.0},\"Curves\":[]}";
            motionIo.reset();
            EditorCommandResult emptyOverlayResult = ops.importMotion(
                    resolved(EditorFileCommand.IMPORT_MOTION, incomingJson, Optional.of(overlayOptions)));

            assertEquals(EditorCommandResult.Status.EXECUTED, emptyOverlayResult.status());
            assertEquals(0, motionIo.temporaryWrites, "empty target track must degenerate to standard import");
            assertEquals(incomingJson.toFile(), FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile);
            assertTrue(FakeHost.FakeV5304MotionImporter.INSTANCE.lastOverwrite);
        } finally {
            FakeHost.FakeV53MotionExporter.nextExportJson = null;
            FakeHost.FakeV5304MotionImporter.INSTANCE.nextBezierRestricted = true;
        }
    }

    @Test
    void importMotionOverlayPreservesAndMergesSceneFadeTimesForMotion3JsonAndMtn() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        RecordingMotionImportIo motionIo = new RecordingMotionImportIo();
        VerifiedEditorFileCommandOperations ops = host.fileOps("5.3.05", motionIo);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

        Path singleSidedFadeInJson = tempDir.resolve("single-sided-fadein.motion3.json");
        Files.writeString(singleSidedFadeInJson, """
                {
                  "Version": 3,
                  "Meta": { "Duration": 1.2, "Fps": 30.0, "FadeInTime": 0.35 },
                  "Curves": [
                    {
                      "Target": "Parameter",
                      "Id": "ParamMouthOpenY",
                      "Segments": [0.0, 0.0, 0, 1.2, 0.8]
                    }
                  ]
                }
                """);

        Path mtnWithFade = tempDir.resolve("overlay-fade.mtn");
        Files.writeString(mtnWithFade, """
                # Live2D Animator Motion Data
                $fps=30
                $fadein=400
                $fadeout=750
                PARAM_ANGLE_Y=0,10,20
                """);

        EditorMotionImportOptions overlayOptions = new EditorMotionImportOptions(
                EditorModelTrackTarget.first(), false, 0.001d, EditorMotionImportOptions.VersionMismatchPolicy.REJECT);

        try {
            // 1. Non-empty track overlaying single-sided .motion3.json -> preserves existing FadeOutTime & applies
            // incoming FadeInTime
            FakeHost.FakeV53MotionExporter.nextExportJson = """
                    {
                      "Version": 3,
                      "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.1, "FadeOutTime": 0.85 },
                      "Curves": [
                        {
                          "Target": "Parameter",
                          "Id": "ParamAngleX",
                          "Segments": [0.0, 0.0, 0, 1.0, 15.0]
                        }
                      ]
                    }
                    """;
            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
            motionIo.reset();

            EditorCommandResult nonEmptyJsonResult = ops.importMotion(
                    resolved(EditorFileCommand.IMPORT_MOTION, singleSidedFadeInJson, Optional.of(overlayOptions)));
            assertEquals(EditorCommandResult.Status.EXECUTED, nonEmptyJsonResult.status());
            assertFalse(motionIo.anyCallOnEdt);
            assertEquals(1, motionIo.temporaryWrites);
            assertEquals(1, motionIo.discards);
            assertFalse(motionIo.lastTemporary.toFile().exists());
            com.fasterxml.jackson.databind.JsonNode nonEmptyJsonMeta = mapper.readTree(
                            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent)
                    .get("Meta");
            assertEquals(0.35d, nonEmptyJsonMeta.get("FadeInTime").asDouble(), 1e-9);
            assertEquals(0.85d, nonEmptyJsonMeta.get("FadeOutTime").asDouble(), 1e-9);

            // 2. Empty track WITH existing scene FadeOutTime overlaying single-sided .motion3.json -> must NOT
            // short-circuit, must emit both FadeInTime and FadeOutTime so native importer never writes -1
            FakeHost.FakeV53MotionExporter.nextExportJson = """
                    {
                      "Version": 3,
                      "Meta": { "Duration": 0.0, "Fps": 30.0, "FadeOutTime": 0.9 },
                      "Curves": []
                    }
                    """;
            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
            motionIo.reset();

            EditorCommandResult emptyFadeTrackResult = ops.importMotion(
                    resolved(EditorFileCommand.IMPORT_MOTION, singleSidedFadeInJson, Optional.of(overlayOptions)));
            assertEquals(EditorCommandResult.Status.EXECUTED, emptyFadeTrackResult.status());
            assertFalse(motionIo.anyCallOnEdt);
            assertEquals(
                    1,
                    motionIo.temporaryWrites,
                    "empty track with configured scene FadeOutTime must merge via temporary file");
            assertEquals(1, motionIo.discards);
            assertFalse(motionIo.lastTemporary.toFile().exists());
            com.fasterxml.jackson.databind.JsonNode emptyFadeMeta = mapper.readTree(
                            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent)
                    .get("Meta");
            assertEquals(0.35d, emptyFadeMeta.get("FadeInTime").asDouble(), 1e-9);
            assertEquals(0.9d, emptyFadeMeta.get("FadeOutTime").asDouble(), 1e-9);

            // 3. Non-empty track overlaying .mtn -> normalized MtnMotionNormalizer Meta.FadeInTime/FadeOutTime
            // preserved
            FakeHost.FakeV53MotionExporter.nextExportJson = """
                    {
                      "Version": 3,
                      "Meta": { "Duration": 1.0, "Fps": 30.0, "FadeInTime": 0.1, "FadeOutTime": 0.2 },
                      "Curves": [
                        {
                          "Target": "Parameter",
                          "Id": "ParamAngleX",
                          "Segments": [0.0, 0.0, 0, 1.0, 15.0]
                        }
                      ]
                    }
                    """;
            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
            motionIo.reset();

            EditorCommandResult mtnOverlayResult = ops.importMotion(
                    resolved(EditorFileCommand.IMPORT_MOTION, mtnWithFade, Optional.of(overlayOptions)));
            assertEquals(EditorCommandResult.Status.EXECUTED, mtnOverlayResult.status());
            assertFalse(motionIo.anyCallOnEdt);
            assertEquals(1, motionIo.temporaryWrites);
            assertEquals(1, motionIo.discards);
            assertFalse(motionIo.lastTemporary.toFile().exists());
            com.fasterxml.jackson.databind.JsonNode mtnMergedRoot =
                    mapper.readTree(FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent);
            com.fasterxml.jackson.databind.JsonNode mtnMeta = mtnMergedRoot.get("Meta");
            assertEquals(0.4d, mtnMeta.get("FadeInTime").asDouble(), 1e-9);
            assertEquals(0.75d, mtnMeta.get("FadeOutTime").asDouble(), 1e-9);
            assertEquals(2, mtnMeta.get("CurveCount").asInt());

            // 4. Default empty track (no curves, no user data, no scene fade times) -> zero temp file direct
            // pass-through
            FakeHost.FakeV53MotionExporter.nextExportJson =
                    "{\"Version\":3,\"Meta\":{\"Duration\":0.0,\"Fps\":30.0},\"Curves\":[]}";
            FakeHost.FakeV5304MotionImporter.INSTANCE.lastReadContent = null;
            motionIo.reset();

            EditorCommandResult defaultEmptyResult = ops.importMotion(
                    resolved(EditorFileCommand.IMPORT_MOTION, singleSidedFadeInJson, Optional.of(overlayOptions)));
            assertEquals(EditorCommandResult.Status.EXECUTED, defaultEmptyResult.status());
            assertEquals(0, motionIo.temporaryWrites, "default empty track must stay on zero-temp-file fast path");
            assertEquals(singleSidedFadeInJson.toFile(), FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile);
        } finally {
            FakeHost.FakeV53MotionExporter.nextExportJson = null;
        }
    }

    @Test
    void opensCan3FilesAndRejectsUnsupportedExtensions() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path can3 = tempDir.resolve("scene.can3");
        Files.writeString(can3, "can3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.OPEN, can3)).status());
        assertEquals(can3.toFile(), host.app.lastOpenedFile);

        Path unsupported = tempDir.resolve("notes.txt");
        Files.writeString(unsupported, "text");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolved(EditorFileCommand.OPEN, unsupported)).status());
    }

    @Test
    void appliesCustomEmbeddedModelMotionOptionsAndMultiTrackSelectors() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        // Custom CubismMocExportSettings: disable physics & displayInfo sidecars
        Path customMocDir = Files.createDirectory(tempDir.resolve("custom-moc"));
        Path customMoc = customMocDir.resolve("hero.moc3");
        var customMocSettings = new CubismMocExportSettings(
                0f,
                0f,
                1000f,
                false,
                false,
                false,
                false,
                true,
                false,
                java.util.Optional.of(CubismMocFormat.V5_00_00),
                true,
                false);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                customMoc,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                true,
                                java.util.Optional.of(new EditorEmbeddedModelExportOptions(customMocSettings))))
                        .status());
        assertTrue(Files.isRegularFile(customMoc));
        assertTrue(Files.isRegularFile(customMocDir.resolve("hero.model3.json")));
        assertFalse(Files.exists(customMocDir.resolve("hero.physics3.json")));
        assertFalse(Files.exists(customMocDir.resolve("hero.cdi3.json")));

        // Export veto via DocumentArchiveLifecycleEvent.BeforeVeto(Operation.EXPORT) returns REJECTED
        // and leaves neither primary .moc3 nor companion texture/JSON files on disk.
        final var vetoScheduler = dev.turboism.testkit.RuntimeTestKit.scheduler(
                java.time.Clock.systemUTC(), 1, 8, new java.util.concurrent.CopyOnWriteArrayList<>());
        final dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.Hook previousExportHook =
                dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active();
        try {
            final var broker = new dev.turboism.core.event.RuntimeEventBroker(vetoScheduler);
            final var owner = broker.admit("export-moc-veto-test");
            owner.activate();
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.BeforeVeto.class,
                    veto -> {
                        if (veto.descriptor().operation()
                                == dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Operation.EXPORT) {
                            veto.cancel("blocked by export policy");
                        }
                    });
            final var archiveService = new dev.turboism.adapter.cubism.archive.RuntimeDocumentArchiveService();
            archiveService.attachEventBroker(broker);
            final dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.Hook vetoHook =
                    new dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.Hook() {
                        @Override
                        public Path resolveTargetSavePath(final Path requestedPath) {
                            return archiveService.resolveTargetSavePath(requestedPath);
                        }

                        @Override
                        public Path exportRuntimeModel(
                                final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                                throws IOException {
                            return archiveService.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
                        }
                    };
            dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.set(vetoHook);
            try {
                final Path vetoDir = Files.createDirectory(tempDir.resolve("vetoed-moc"));
                final Path vetoMoc = vetoDir.resolve("hero.moc3");
                assertEquals(
                        EditorCommandResult.Status.REJECTED,
                        ops.execute(new ResolvedEditorFileCommand(
                                        EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                        vetoMoc,
                                        EditorOverwritePolicy.REPLACE_EXISTING,
                                        true,
                                        java.util.Optional.of(new EditorEmbeddedModelExportOptions(customMocSettings))))
                                .status());
                assertFalse(Files.exists(vetoMoc), "vetoed export must not write primary .moc3");
                assertFalse(
                        Files.exists(vetoDir.resolve("hero.model3.json")),
                        "vetoed export must not write companion .model3.json");
                assertFalse(
                        Files.exists(vetoDir.resolve("hero.2048")),
                        "vetoed export must not create companion texture directory");
            } finally {
                dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.clear(vetoHook);
            }
        } finally {
            dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.set(previousExportHook);
            vetoScheduler.shutdown();
        }

        // Switch to scene view context with two Live2D model tracks
        host.app.viewContext = host.sceneView;

        // Export motion with default options: verify exact (false, 0, 0, 0, 0, 0, true, false, false) native args
        Path defaultMotion = tempDir.resolve("default.motion3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_MOTION,
                                defaultMotion,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                false,
                                java.util.Optional.of(EditorMotionExportOptions.defaults())))
                        .status());
        assertEquals(host.track, FakeHost.FakeV53MotionExporter.lastTrack);
        assertEquals(false, FakeHost.FakeV53MotionExporter.lastOutputWorkArea);
        assertEquals(0, FakeHost.FakeV53MotionExporter.lastParameterExportMode);
        assertEquals(0, FakeHost.FakeV53MotionExporter.lastPartOpacityExportMode);
        assertEquals(0, FakeHost.FakeV53MotionExporter.lastModelOpacityExportMode);
        assertEquals(0, FakeHost.FakeV53MotionExporter.lastLipSyncExportMode);
        assertEquals(0, FakeHost.FakeV53MotionExporter.lastEyeBlinkExportMode);
        assertEquals(true, FakeHost.FakeV53MotionExporter.lastExportEvents);
        assertEquals(false, FakeHost.FakeV53MotionExporter.lastBakeLipSyncAndEyeBlink);
        assertEquals(false, FakeHost.FakeV53MotionExporter.lastApplyFrameStepping);

        // Export motion targeting second track by index with custom 9 native parameters
        Path customMotion = tempDir.resolve("track2.motion3.json");
        var motionOpts = new EditorMotionExportOptions(
                EditorModelTrackTarget.byIndex(1),
                true,
                EditorMotionExportOptions.ParameterExportMode.NON_FREEZE_PARAMETERS,
                EditorMotionExportOptions.PartOpacityExportMode.NON_SHY_PARTS,
                EditorMotionExportOptions.CurveExportMode.ONLY_WHEN_KEY_EXISTS,
                EditorMotionExportOptions.CurveExportMode.NOT_OUTPUT,
                EditorMotionExportOptions.CurveExportMode.ONLY_WHEN_KEY_EXISTS,
                false,
                true,
                true);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_MOTION,
                                customMotion,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                false,
                                java.util.Optional.of(motionOpts)))
                        .status());
        assertEquals(host.track2, FakeHost.FakeV53MotionExporter.lastTrack);
        assertEquals(true, FakeHost.FakeV53MotionExporter.lastOutputWorkArea);
        assertEquals(4, FakeHost.FakeV53MotionExporter.lastParameterExportMode);
        assertEquals(3, FakeHost.FakeV53MotionExporter.lastPartOpacityExportMode);
        assertEquals(1, FakeHost.FakeV53MotionExporter.lastModelOpacityExportMode);
        assertEquals(2, FakeHost.FakeV53MotionExporter.lastLipSyncExportMode);
        assertEquals(1, FakeHost.FakeV53MotionExporter.lastEyeBlinkExportMode);
        assertEquals(false, FakeHost.FakeV53MotionExporter.lastExportEvents);
        assertEquals(true, FakeHost.FakeV53MotionExporter.lastBakeLipSyncAndEyeBlink);
        assertEquals(true, FakeHost.FakeV53MotionExporter.lastApplyFrameStepping);

        // Replace model on second track by GUID
        Path repByGuid = tempDir.resolve("rep-guid.cmo3");
        writeValidCmo3(repByGuid);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL,
                                repByGuid,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                java.util.Optional.of(
                                        new EditorModelTrackSelectionOptions(EditorModelTrackTarget.byId("guid-2")))))
                        .status());
        assertEquals(repByGuid.toFile(), ((FakeHost.FakeLinkedModel) host.track2.lastResetRef).file);

        // Replace model resource on second track by name
        Path repResByName = tempDir.resolve("rep-name.cmo3");
        writeValidCmo3(repResByName);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL_RESOURCE,
                                repResByName,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                java.util.Optional.of(new EditorModelTrackSelectionOptions(
                                        EditorModelTrackTarget.byId("SecondModel")))))
                        .status());
        assertEquals(repResByName.toFile(), ((FakeHost.FakeFileResource) host.track2.resourceRef()).srcFile);
        assertTrue(((FakeHost.FakeFileResource) host.track2.resourceRef()).reloadWithContextCount >= 1);

        // Out-of-range index and unknown ID return INVALID_STATE
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL,
                                repByGuid,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                java.util.Optional.of(
                                        new EditorModelTrackSelectionOptions(EditorModelTrackTarget.byIndex(9)))))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL,
                                repByGuid,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                java.util.Optional.of(
                                        new EditorModelTrackSelectionOptions(EditorModelTrackTarget.byId("missing")))))
                        .status());
    }

    @Test
    void sceneFileCommandsRequireSceneViewContextAndRejectModelingOrRawSceneDoc() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Path can3File = tempDir.resolve("scene-reject.can3");
        Files.writeString(can3File, "can3");
        Path motionFile = tempDir.resolve("scene-reject.motion3.json");

        // Modeling view is active: scene commands must return INVALID_STATE
        host.app.viewContext = host.modelingView;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, can3File))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.EXPORT_MOTION, motionFile))
                        .status());

        // Raw CSceneDocument returned directly without CEViewContext_SceneView wrapper must also fail
        host.app.viewContext = host.sceneDoc;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, can3File))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                ops.execute(resolved(EditorFileCommand.EXPORT_MOTION, motionFile))
                        .status());
    }

    @Test
    void embeddedModelExportEnforcesBundleGrantOverwritePolicyAndSymlinkContainment() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path nonBundleDir = Files.createDirectory(tempDir.resolve("non-bundle"));
        Path nonBundleMoc = nonBundleDir.resolve("model.moc3");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_EMBEDDED_MODEL, nonBundleMoc))
                        .status());
        assertFalse(Files.exists(nonBundleMoc), "non-bundle grant must be rejected before writing any file");

        Path rejectDir = Files.createDirectory(tempDir.resolve("reject-existing"));
        Path existingSidecar = rejectDir.resolve("model.model3.json");
        Files.writeString(existingSidecar, "keep-me");
        Path rejectMoc = rejectDir.resolve("model.moc3");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                rejectMoc,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                true))
                        .status());
        assertFalse(Files.exists(rejectMoc), "existing sidecar conflict must reject before writing .moc3");
        assertEquals("keep-me", Files.readString(existingSidecar));

        Path symlinkDir = Files.createDirectory(tempDir.resolve("symlink-test"));
        Path outsideDir = Files.createDirectory(tempDir.resolve("outside"));
        Path textureDirLink = symlinkDir.resolve("model.1");
        try {
            Files.createSymbolicLink(textureDirLink, outsideDir);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assumptions.assumeTrue(false, "Filesystem does not support symlinks: " + e.getMessage());
        }
        Path symlinkMoc = symlinkDir.resolve("model.moc3");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolvedBundle(EditorFileCommand.EXPORT_EMBEDDED_MODEL, symlinkMoc))
                        .status());
        assertFalse(Files.exists(symlinkMoc), "symlinked bundle subdirectory must reject before writing .moc3");
        assertFalse(Files.exists(outsideDir.resolve("texture_00.png")));
    }

    @Test
    void exportsEmbeddedModelWithNon2048ScaledNizimaAndAllSixCompanionJsons() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        // 1. SDK mode across 512, 1024, 2048, 4096 widths
        for (int width : List.of(512, 1024, 2048, 4096)) {
            host.modelSource.exportImages = List.of(new FakeHost.FakeImage(width, 1), new FakeHost.FakeImage(width, 1));
            Path dir = Files.createDirectory(tempDir.resolve("sdk-" + width));
            Path mocFile = dir.resolve("avatar.moc3");
            var settings = new dev.turboism.sdk.cubism.model.CubismMocExportSettings(
                    0f,
                    0f,
                    100f,
                    false,
                    false,
                    false,
                    false,
                    true,
                    true,
                    Optional.empty(),
                    true,
                    true,
                    true,
                    true,
                    false,
                    1,
                    false,
                    true,
                    true,
                    Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.SDK));
            var cmd = resolvedBundle(
                    EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                    mocFile,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(new dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions(settings)));
            assertEquals(EditorCommandResult.Status.EXECUTED, ops.execute(cmd).status(), "width=" + width);

            Path modelJsonPath = dir.resolve("avatar.model3.json");
            Map<String, ?> fileRefs = assertModelJsonReferencesExist(dir, modelJsonPath);
            assertEquals("avatar.moc3", fileRefs.get("Moc"));
            assertEquals(
                    List.of("avatar." + width + "/texture_00.png", "avatar." + width + "/texture_01.png"),
                    fileRefs.get("Textures"));
            assertEquals("avatar.physics3.json", fileRefs.get("Physics"));
            assertEquals("avatar.cdi3.json", fileRefs.get("DisplayInfo"));
            assertEquals("avatar.userdata3.json", fileRefs.get("UserData"));
            assertEquals("avatar.motionsync3.json", fileRefs.get("MotionSync"));
            assertEquals("avatar.ctc3.json", fileRefs.get("TrackCursorInfo"));
        }

        // 2. SDK mode with textureScale = 2 (2048 -> 1024)
        host.modelSource.exportImages = List.of(new FakeHost.FakeImage(2048, 2));
        Path scaledDir = Files.createDirectory(tempDir.resolve("sdk-scaled"));
        Path scaledMoc = scaledDir.resolve("scaled.moc3");
        var scaledSettings = new dev.turboism.sdk.cubism.model.CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                2,
                false,
                true,
                true,
                Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.SDK));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolvedBundle(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                scaledMoc,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(new dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions(
                                        scaledSettings))))
                        .status());
        Map<String, ?> scaledRefs = assertModelJsonReferencesExist(scaledDir, scaledDir.resolve("scaled.model3.json"));
        assertEquals(List.of("scaled.1024/texture_00.png"), scaledRefs.get("Textures"));

        // 3. SDK mode with all 6 companion JSONs, REJECT_EXISTING guard, and symlinked texture directory rejection
        host.modelSource.exportImages = List.of(new FakeHost.FakeImage(1024, 1), new FakeHost.FakeImage(512, 1));
        Path sdkAllDir = Files.createDirectory(tempDir.resolve("sdk-all-companions"));
        Path sdkAllMoc = sdkAllDir.resolve("live.moc3");
        var sdkAllSettings = new dev.turboism.sdk.cubism.model.CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.SDK));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolvedBundle(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                sdkAllMoc,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(new dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions(
                                        sdkAllSettings))))
                        .status());
        Map<String, ?> sdkAllRefs = assertModelJsonReferencesExist(sdkAllDir, sdkAllDir.resolve("live.model3.json"));
        assertEquals("live.moc3", sdkAllRefs.get("Moc"));
        assertEquals(List.of("live.1024/texture_00.png", "live.1024/texture_01.png"), sdkAllRefs.get("Textures"));
        assertEquals("live.physics3.json", sdkAllRefs.get("Physics"));
        assertEquals("live.cdi3.json", sdkAllRefs.get("DisplayInfo"));
        assertEquals("live.userdata3.json", sdkAllRefs.get("UserData"));
        assertEquals("live.motionsync3.json", sdkAllRefs.get("MotionSync"));
        assertEquals("live.ctc3.json", sdkAllRefs.get("TrackCursorInfo"));
        assertTrue(Files.readString(sdkAllDir.resolve("live.userdata3.json")).contains("UserDataCount"));
        assertTrue(Files.readString(sdkAllDir.resolve("live.motionsync3.json")).contains("Default"));
        assertTrue(Files.readString(sdkAllDir.resolve("live.ctc3.json")).contains("ParamAngleX"));

        // 4. EditorFileUsePointGuard rejects pre-existing new companion JSONs under REJECT_EXISTING
        for (String existingName : List.of("guard.userdata3.json", "guard.motionsync3.json", "guard.ctc3.json")) {
            Path guardDir = Files.createDirectory(tempDir.resolve("guard-" + existingName));
            Path existing = guardDir.resolve(existingName);
            Files.writeString(existing, "keep-existing");
            Path guardMoc = guardDir.resolve("guard.moc3");
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    ops.execute(resolvedBundle(
                                    EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                    guardMoc,
                                    EditorOverwritePolicy.REJECT_EXISTING,
                                    Optional.of(new dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions(
                                            sdkAllSettings))))
                            .status(),
                    "must reject pre-existing " + existingName);
            assertFalse(Files.exists(guardMoc), "must not write .moc3 when " + existingName + " conflicts");
            assertEquals("keep-existing", Files.readString(existing));
        }

        // 5. EditorFileUsePointGuard rejects symlinked SDK textures directory
        Path sdkSymlinkDir = Files.createDirectory(tempDir.resolve("sdk-symlink"));
        Path outsideSdk = Files.createDirectory(tempDir.resolve("outside-sdk"));
        try {
            Files.createSymbolicLink(sdkSymlinkDir.resolve("live.1024"), outsideSdk);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assumptions.assumeTrue(false, "Filesystem does not support symlinks: " + e.getMessage());
        }
        Path sdkSymlinkMoc = sdkSymlinkDir.resolve("live.moc3");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolvedBundle(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                sdkSymlinkMoc,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(new dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions(
                                        sdkAllSettings))))
                        .status());
        assertFalse(Files.exists(sdkSymlinkMoc));
        assertFalse(Files.exists(outsideSdk.resolve("texture_00.png")));
    }

    @Test
    void exportsEmbeddedModelInNizimaModeAsThreeDeterministicZipBundles() throws Exception {
        FakeHost host = new FakeHost();
        Path nizimaSourceCmo3 = tempDir.resolve("character_source.cmo3");
        byte[] sourceCmo3Bytes = "fake-cmo3-payload-binary-0123456789".getBytes(StandardCharsets.UTF_8);
        Files.write(nizimaSourceCmo3, sourceCmo3Bytes);
        host.modelingDoc.sourceFile = nizimaSourceCmo3.toFile();
        host.modelSource.exportImages = List.of(new FakeHost.FakeImage(16, 8), new FakeHost.FakeImage(8, 4));
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path nizimaDir = Files.createDirectory(tempDir.resolve("nizima-three-bundle"));
        Path requestedMoc = nizimaDir.resolve("ignored-leaf.moc3");
        var nizimaSettings = new dev.turboism.sdk.cubism.model.CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.NIZIMA),
                "My Hero! Model",
                2);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolvedBundle(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                requestedMoc,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(new EditorEmbeddedModelExportOptions(nizimaSettings))))
                        .status());

        // Only the three canonical NIZIMA ZIP archives may exist in bundleRoot (no loose .moc3, textures/, or temps)
        Set<String> writtenNames;
        try (var stream = Files.list(nizimaDir)) {
            writtenNames = stream.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet());
        }
        assertEquals(Set.of("export.zip", "preview.zip", "original.zip"), writtenNames);

        // Verify export.zip (main resolution: 16x8 and 8x4, sanitized modelName = My_Hero__Model)
        Map<String, byte[]> exportEntries = readZipEntriesAndAssertDeterministic(nizimaDir.resolve("export.zip"));
        assertEquals(
                Set.of(
                        "My_Hero__Model.moc3",
                        "My_Hero__Model.model3.json",
                        "My_Hero__Model.physics3.json",
                        "My_Hero__Model.cdi3.json",
                        "My_Hero__Model.userdata3.json",
                        "My_Hero__Model.motionsync3.json",
                        "My_Hero__Model.ctc3.json",
                        "textures/texture_00.png",
                        "textures/texture_01.png"),
                exportEntries.keySet());
        BufferedImage mainTex0 = javax.imageio.ImageIO.read(
                new java.io.ByteArrayInputStream(exportEntries.get("textures/texture_00.png")));
        BufferedImage mainTex1 = javax.imageio.ImageIO.read(
                new java.io.ByteArrayInputStream(exportEntries.get("textures/texture_01.png")));
        assertEquals(16, mainTex0.getWidth());
        assertEquals(8, mainTex0.getHeight());
        assertEquals(8, mainTex1.getWidth());
        assertEquals(4, mainTex1.getHeight());
        Map<String, ?> mainModelRefs = assertZipModelJsonReferences(exportEntries, "My_Hero__Model.model3.json");
        assertEquals("My_Hero__Model.moc3", mainModelRefs.get("Moc"));
        assertEquals(List.of("textures/texture_00.png", "textures/texture_01.png"), mainModelRefs.get("Textures"));
        assertEquals("My_Hero__Model.physics3.json", mainModelRefs.get("Physics"));
        assertEquals("My_Hero__Model.cdi3.json", mainModelRefs.get("DisplayInfo"));
        assertEquals("My_Hero__Model.userdata3.json", mainModelRefs.get("UserData"));
        assertEquals("My_Hero__Model.motionsync3.json", mainModelRefs.get("MotionSync"));
        assertEquals("My_Hero__Model.ctc3.json", mainModelRefs.get("TrackCursorInfo"));
        assertTrue(new String(exportEntries.get("My_Hero__Model.userdata3.json"), StandardCharsets.UTF_8)
                .contains("UserDataCount"));
        assertTrue(new String(exportEntries.get("My_Hero__Model.motionsync3.json"), StandardCharsets.UTF_8)
                .contains("Default"));
        assertTrue(new String(exportEntries.get("My_Hero__Model.ctc3.json"), StandardCharsets.UTF_8)
                .contains("ParamAngleX"));

        // Verify preview.zip (preview resolution scale=2: 8x4 and 4x2, same sanitized modelName)
        Map<String, byte[]> previewEntries = readZipEntriesAndAssertDeterministic(nizimaDir.resolve("preview.zip"));
        assertEquals(exportEntries.keySet(), previewEntries.keySet());
        BufferedImage previewTex0 = javax.imageio.ImageIO.read(
                new java.io.ByteArrayInputStream(previewEntries.get("textures/texture_00.png")));
        BufferedImage previewTex1 = javax.imageio.ImageIO.read(
                new java.io.ByteArrayInputStream(previewEntries.get("textures/texture_01.png")));
        assertEquals(8, previewTex0.getWidth());
        assertEquals(4, previewTex0.getHeight());
        assertEquals(4, previewTex1.getWidth());
        assertEquals(2, previewTex1.getHeight());
        Map<String, ?> previewModelRefs = assertZipModelJsonReferences(previewEntries, "My_Hero__Model.model3.json");
        assertEquals("My_Hero__Model.moc3", previewModelRefs.get("Moc"));
        assertEquals(List.of("textures/texture_00.png", "textures/texture_01.png"), previewModelRefs.get("Textures"));
        assertEquals("My_Hero__Model.physics3.json", previewModelRefs.get("Physics"));
        assertEquals("My_Hero__Model.cdi3.json", previewModelRefs.get("DisplayInfo"));
        assertEquals("My_Hero__Model.userdata3.json", previewModelRefs.get("UserData"));
        assertEquals("My_Hero__Model.motionsync3.json", previewModelRefs.get("MotionSync"));
        assertEquals("My_Hero__Model.ctc3.json", previewModelRefs.get("TrackCursorInfo"));

        // Verify original.zip contains exact source .cmo3 bytes
        Map<String, byte[]> originalEntries = readZipEntriesAndAssertDeterministic(nizimaDir.resolve("original.zip"));
        assertEquals(Set.of("character_source.cmo3"), originalEntries.keySet());
        assertArrayEquals(sourceCmo3Bytes, originalEntries.get("character_source.cmo3"));
    }

    @Test
    void rejectsAndFailsClosedForNizimaThreeBundleEdgeCases() throws Exception {
        FakeHost host = new FakeHost();
        host.modelSource.exportImages = List.of(new FakeHost.FakeImage(16, 8));
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        var nizimaSettings = new dev.turboism.sdk.cubism.model.CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.NIZIMA),
                "avatar",
                2);

        // 1. Unsaved .cmo3 document -> non-EXECUTED (INVALID_STATE) with empty bundleRoot
        host.modelingDoc.sourceFile = null;
        Path unsavedDir = Files.createDirectory(tempDir.resolve("nizima-unsaved"));
        EditorCommandResult unsavedResult = ops.execute(resolvedBundle(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                unsavedDir.resolve("avatar.moc3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                Optional.of(new EditorEmbeddedModelExportOptions(nizimaSettings))));
        assertEquals(EditorCommandResult.Status.INVALID_STATE, unsavedResult.status());
        try (var stream = Files.list(unsavedDir)) {
            assertEquals(0L, stream.count(), "unsaved .cmo3 must not leave any files or temps in bundleRoot");
        }

        // Prepare a valid saved .cmo3 for subsequent guard tests
        Path sourceCmo3 = tempDir.resolve("guard_source.cmo3");
        Files.writeString(sourceCmo3, "saved-cmo3");
        host.modelingDoc.sourceFile = sourceCmo3.toFile();

        // 2. REJECT_EXISTING when ANY single target ZIP pre-exists -> whole batch REJECTED
        for (String existingZip : List.of("export.zip", "preview.zip", "original.zip")) {
            Path guardDir = Files.createDirectory(tempDir.resolve("nizima-reject-" + existingZip));
            Path existing = guardDir.resolve(existingZip);
            Files.writeString(existing, "keep-existing-zip");
            EditorCommandResult result = ops.execute(resolvedBundle(
                    EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                    guardDir.resolve("avatar.moc3"),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    Optional.of(new EditorEmbeddedModelExportOptions(nizimaSettings))));
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    result.status(),
                    "must reject whole NIZIMA batch when " + existingZip + " pre-exists");
            assertEquals("keep-existing-zip", Files.readString(existing));
            try (var stream = Files.list(guardDir)) {
                Set<String> remaining =
                        stream.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet());
                assertEquals(Set.of(existingZip), remaining, "must not write sibling ZIPs or leave temps");
            }
        }

        // 3. Write/move failure cleans up all temporary ZIP files in bundleRoot
        Path failDir = Files.createDirectory(tempDir.resolve("nizima-move-failure"));
        var failCmd = resolvedBundle(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                failDir.resolve("avatar.moc3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                Optional.of(new EditorEmbeddedModelExportOptions(nizimaSettings)));
        var failedOutcome =
                dev.turboism.adapter.cubism.command.export.NizimaThreeBundleZipExporter.writeThreeBundleZips(
                        failDir,
                        failDir.resolve("export.zip"),
                        failDir.resolve("preview.zip"),
                        failDir.resolve("original.zip"),
                        Map.of("avatar.moc3", new byte[] {1, 2, 3}),
                        Map.of("avatar.moc3", new byte[] {1, 2, 3}),
                        Map.of("guard_source.cmo3", new byte[] {4, 5, 6}),
                        path -> EditorFileUsePointGuard.admitBundleWrite(failDir, path, failCmd.overwritePolicy())
                                .allowed(),
                        (source, target) -> {
                            throw new IOException("simulated move failure");
                        });
        assertEquals(
                dev.turboism.adapter.cubism.command.export.NizimaThreeBundleZipExporter.Outcome.FAILED, failedOutcome);
        try (var stream = Files.list(failDir)) {
            assertEquals(0L, stream.count(), "all temporary ZIPs must be cleaned up on move failure");
        }

        // 4. Symlinked target ZIP rejected by EditorFileUsePointGuard
        Path symlinkDir = Files.createDirectory(tempDir.resolve("nizima-symlink-zip"));
        Path outsideTarget = tempDir.resolve("outside-preview.zip");
        Files.writeString(outsideTarget, "outside-untouched");
        try {
            Files.createSymbolicLink(symlinkDir.resolve("preview.zip"), outsideTarget);
        } catch (UnsupportedOperationException | IOException e) {
            Assumptions.assumeTrue(false, "Filesystem does not support symlinks: " + e.getMessage());
        }
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolvedBundle(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                symlinkDir.resolve("avatar.moc3"),
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(new EditorEmbeddedModelExportOptions(nizimaSettings))))
                        .status());
        assertEquals("outside-untouched", Files.readString(outsideTarget));
        assertFalse(Files.exists(symlinkDir.resolve("export.zip")));
        assertFalse(Files.exists(symlinkDir.resolve("original.zip")));
    }

    private static Map<String, byte[]> readZipEntriesAndAssertDeterministic(final Path zipPath) throws IOException {
        Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
        try (var zipIn = new java.util.zip.ZipInputStream(Files.newInputStream(zipPath), StandardCharsets.UTF_8)) {
            java.util.zip.ZipEntry entry;
            while ((entry = zipIn.getNextEntry()) != null) {
                assertFalse(entry.getName().contains("\\"), "ZIP entry must use '/' separators: " + entry.getName());
                assertEquals(
                        0L,
                        entry.getLastModifiedTime().toMillis(),
                        "ZIP entry must use deterministic epoch timestamp: " + entry.getName());
                entries.put(entry.getName(), zipIn.readAllBytes());
                zipIn.closeEntry();
            }
        }
        return entries;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> assertZipModelJsonReferences(
            final Map<String, byte[]> zipEntries, final String modelJsonEntryName) {
        byte[] raw = zipEntries.get(modelJsonEntryName);
        assertNotNull(raw, "Missing " + modelJsonEntryName + " in ZIP");
        Map<String, ?> parsed = dev.turboism.sdk.json.Json.parseObject(new String(raw, StandardCharsets.UTF_8));
        Map<String, Object> fileRefs = (Map<String, Object>) parsed.get("FileReferences");
        assertNotNull(fileRefs, "Missing FileReferences in " + modelJsonEntryName);
        String moc = (String) fileRefs.get("Moc");
        assertTrue(zipEntries.containsKey(moc), "Missing referenced Moc entry in ZIP: " + moc);
        List<String> textures = (List<String>) fileRefs.get("Textures");
        for (String tex : textures) {
            assertTrue(zipEntries.containsKey(tex), "Missing referenced texture entry in ZIP: " + tex);
        }
        for (String key : List.of("Physics", "DisplayInfo", "UserData", "MotionSync", "TrackCursorInfo")) {
            Object ref = fileRefs.get(key);
            if (ref instanceof String relPath) {
                assertTrue(zipEntries.containsKey(relPath), "Missing referenced " + key + " entry in ZIP: " + relPath);
            }
        }
        return fileRefs;
    }

    @Test
    void exportsEmbeddedModelWithSpacedUnicodeUppercaseAndSuffixlessTargetFilenames() throws Exception {
        FakeHost host = new FakeHost();
        host.modelSource.exportImages = List.of(new FakeHost.FakeImage(1024, 1));
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        var settings = new dev.turboism.sdk.cubism.model.CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.SDK));

        Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("My Model.moc3", "My_Model");
        cases.put("avatar.MOC3", "avatar");
        cases.put("foo", "foo");
        cases.put("模型.moc3", "__");

        int index = 0;
        for (Map.Entry<String, String> entry : cases.entrySet()) {
            String targetLeaf = entry.getKey();
            String expectedBaseName = entry.getValue();
            Path dir = Files.createDirectory(tempDir.resolve("non-canonical-" + (index++)));
            Path mocFile;
            try {
                mocFile = dir.resolve(targetLeaf);
            } catch (java.nio.file.InvalidPathException e) {
                Assumptions.assumeTrue(
                        !targetLeaf.equals("模型.moc3"),
                        "Filesystem locale does not support Unicode filenames: " + e.getMessage());
                throw e;
            }
            var cmd = resolvedBundle(
                    EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                    mocFile,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    Optional.of(new dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions(settings)));
            assertEquals(EditorCommandResult.Status.EXECUTED, ops.execute(cmd).status(), "target=" + targetLeaf);

            Path modelJsonPath = dir.resolve(expectedBaseName + ".model3.json");
            Map<String, ?> fileRefs = assertModelJsonReferencesExist(dir, modelJsonPath);
            assertEquals(targetLeaf, fileRefs.get("Moc"), "FileReferences.Moc must match actual disk leaf filename");
            assertTrue(Files.isRegularFile(dir.resolve(targetLeaf)), "target .moc3 file must exist on disk");
            assertEquals(List.of(expectedBaseName + ".1024/texture_00.png"), fileRefs.get("Textures"));
        }
    }

    private static Map<String, ?> assertModelJsonReferencesExist(final Path bundleRoot, final Path modelJsonPath)
            throws Exception {
        assertTrue(Files.isRegularFile(modelJsonPath), "missing .model3.json: " + modelJsonPath);
        Map<String, ?> root = dev.turboism.sdk.json.Json.parseObject(Files.readString(modelJsonPath));
        Object rawRefs = root.get("FileReferences");
        assertInstanceOf(Map.class, rawRefs, "FileReferences must be a JSON object");
        @SuppressWarnings("unchecked")
        Map<String, ?> fileRefs = (Map<String, ?>) rawRefs;
        for (Map.Entry<String, ?> entry : fileRefs.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String relativePath) {
                Path target = bundleRoot.resolve(relativePath).normalize();
                assertTrue(
                        Files.isRegularFile(target) && Files.size(target) > 0L,
                        "FileReferences." + key + " points to missing or empty file: " + relativePath);
            } else if (value instanceof List<?> list) {
                assertFalse(list.isEmpty(), "FileReferences." + key + " must not be empty");
                for (Object item : list) {
                    assertInstanceOf(String.class, item);
                    String relativePath = (String) item;
                    Path target = bundleRoot.resolve(relativePath).normalize();
                    assertTrue(
                            Files.isRegularFile(target) && Files.size(target) > 0L,
                            "FileReferences." + key + " entry points to missing or empty file: " + relativePath);
                }
            }
        }
        return fileRefs;
    }

    @Test
    void enforcesVersionBoundariesAndUserFileModeGuards() throws Exception {
        FakeHost host = new FakeHost();
        Path file = tempDir.resolve("sample.dat");
        Files.writeString(file, "data");

        // IMPORT_SCENE_FROM_ANIMATION requires 5.0.03+
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                host.ops("5.0.02")
                        .execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, file))
                        .status());
        assertTrue(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.supports("5.0.03"));

        // EXPORT_AS_TEMPLATE requires 5.1.00+
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                host.ops("5.0.06")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, file))
                        .status());
        assertTrue(EditorFileCommand.EXPORT_AS_TEMPLATE.supports("5.1.00"));

        // Mismatched UserFileMode must be REJECTED by EditorFileUsePointGuard for every command
        for (EditorFileCommand cmd : EditorFileCommand.values()) {
            UserFileMode wrongMode = cmd.mode() == UserFileMode.READ ? UserFileMode.WRITE : UserFileMode.READ;
            UserFileHandle wrongHandle = fileHandle(
                    "grant-" + cmd.name(), wrongMode, file.getFileName().toString());
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> new dev.turboism.sdk.cubism.command.EditorFileCommandRequest(
                            cmd, wrongHandle, EditorOverwritePolicy.REPLACE_EXISTING),
                    "Mismatched UserFileMode must be rejected for " + cmd);
        }
    }

    @Test
    void videoExportWithIncludeAudioCollectsActiveTracksAndFiltersMutedHiddenAndOutOfRange() throws Exception {
        final Path activeWav = createSyntheticWav(tempDir.resolve("voice.wav"), 1.0, 440.0);
        final Path mutedWav = createSyntheticWav(tempDir.resolve("muted.wav"), 1.0, 550.0);
        final Path hiddenWav = createSyntheticWav(tempDir.resolve("hidden.wav"), 1.0, 660.0);
        final Path nonSoloWav = createSyntheticWav(tempDir.resolve("nonsolo.wav"), 1.0, 770.0);
        final Path outOfRangeWav = createSyntheticWav(tempDir.resolve("late.wav"), 1.0, 880.0);

        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                90,
                List.of(
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, false, true, true, 15, 0, 6, 45, false, -2.0f, -4.0, activeWav.toFile()),
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, true, true, true, 0, 0, 0, 60, false, 0.0f, 0.0, mutedWav.toFile()),
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, false, false, true, 0, 0, 0, 60, false, 0.0f, 0.0, hiddenWav.toFile()),
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, false, true, false, 0, 0, 0, 60, false, 0.0f, 0.0, nonSoloWav.toFile()),
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, false, true, true, 65, 0, 0, 30, false, 0.0f, 0.0, outOfRangeWav.toFile()),
                        new Object()));

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 10, 59, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("out.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertEquals(30.0, staging.sceneFps());
            assertEquals(30.0, staging.outputFps());
            assertEquals(10, staging.startFrame());
            assertEquals(50, staging.sceneTotalFrames());
            assertEquals(1, staging.audioTracks().size());
            final VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot snapshot =
                    staging.audioTracks().get(0);
            assertEquals(activeWav.toAbsolutePath().normalize(), snapshot.sourceFile());
            assertEquals(15, snapshot.startFrame());
            assertEquals(6, snapshot.internalOffsetFrames());
            assertEquals(45, snapshot.durationFrames());
            assertFalse(snapshot.repeat());
            assertEquals(-4.0, snapshot.volumeDb(), 1e-6);
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void videoExportWithIncludeAudioFallsBackToVideoOnlyWhenNoActiveAudioTracks() throws Exception {
        final Path mutedWav = createSyntheticWav(tempDir.resolve("muted-only.wav"), 1.0, 440.0);
        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                30,
                List.of(new VideoExportFakeHost.FakeSoundTrack(
                        true, true, true, true, 0, 0, 0, 30, false, 0.0f, 0.0, mutedWav.toFile())));

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 29, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("video-only.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertTrue(staging.audioTracks().isEmpty());
            final List<String> cmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                    staging.tempDir(),
                    command.file(),
                    staging.outputFps(),
                    staging.sceneFps(),
                    staging.startFrame(),
                    staging.sceneTotalFrames(),
                    staging.options(),
                    staging.audioTracks());
            assertFalse(cmd.contains("-filter_complex"));
            assertFalse(cmd.contains("-map"));
            assertFalse(cmd.contains("-c:a"));
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void videoExportWithIncludeAudioFailsClosedOnMissingAudioFileAndMissingSelectors() throws Exception {
        final Path missingWav = tempDir.resolve("does-not-exist.wav");
        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                30,
                List.of(new VideoExportFakeHost.FakeSoundTrack(
                        true, false, true, true, 0, 0, 0, 30, false, 0.0f, 0.0, missingWav.toFile())));

        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 29, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("fail.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging missingFileStaging =
                host.ops("5.3.05", true).renderVideoFramesOnEdt(command);
        assertEquals(
                EditorCommandResult.Status.FAILED,
                missingFileStaging.immediateResult().status());
        assertNull(missingFileStaging.tempDir());

        final VerifiedEditorFileCommandOperations.VideoRenderStaging missingSelectorStaging =
                host.ops("5.3.05", false).renderVideoFramesOnEdt(command);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                missingSelectorStaging.immediateResult().status());
        assertNull(missingSelectorStaging.tempDir());
    }

    @Test
    void pngSequenceExportUsesHeadlessRenderPipelineWithNonZeroStartFrameAndTransparentBackground() throws Exception {
        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 20, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", false);
        final Path outDir = Files.createDirectories(tempDir.resolve("png-seq"));
        final EditorPngSequenceExportOptions options =
                new EditorPngSequenceExportOptions(128, 96, 30.0, 5, 7, true, 90, 4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                outDir.resolve("frame.png"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(options));

        final EditorCommandResult result = ops.execute(command);
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx);
        assertEquals(128, ctx.width);
        assertEquals(96, ctx.height);
        assertFalse(ctx.applyPhysicsAndMotionSync);
        assertFalse(ctx.showCanvasBackground, "transparentBackground=true must pass showCanvasBackground=false");
        assertFalse(ctx.showWatermark);
        assertTrue(ctx.usedSixArgConstructor);
        assertTrue(ctx.disposed);
        assertEquals(List.of(5, 6, 7), ctx.renderedFrames);
        assertEquals(3, VideoExportFakeHost.FakeImageUnpremultiply.INSTANCE.unpremultipliedCount);
        assertTrue(Files.isRegularFile(outDir.resolve("frame_0005.png")));
        assertTrue(Files.isRegularFile(outDir.resolve("frame_0006.png")));
        assertTrue(Files.isRegularFile(outDir.resolve("frame_0007.png")));
    }

    @Test
    void pngSequenceAndVideoExportEnforceRenderContextPolarityPhysicsAndFailClosedOnCubism51() throws Exception {
        // 1. Cubism 5.1.03 (5-arg renderContext): opaque -> showCanvasBackground=true, transparent -> false,
        // applyPhysicsAndMotionSync=true -> UNAVAILABLE
        final VideoExportFakeHost host51 = new VideoExportFakeHost(30.0, 4, List.of());
        VideoExportFakeHost.resetMediaRecorders();
        final VerifiedTypedEditorCommandOperations ops51 = host51.ops("5.1.03", false);
        final Path out51 = Files.createDirectories(tempDir.resolve("png-51-opaque"));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops51.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                out51.resolve("frame.png"),
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                true,
                                Optional.of(new EditorPngSequenceExportOptions(32, 32, 30.0, 0, 1, false, 90, 4))))
                        .status());
        final VideoExportFakeHost.FakeRenderCtx ctx51Opaque = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx51Opaque);
        assertFalse(ctx51Opaque.usedSixArgConstructor);
        assertTrue(ctx51Opaque.showCanvasBackground, "5.1 opaque PNG export must pass showCanvasBackground=true");
        assertFalse(ctx51Opaque.showWatermark);

        final Path out51Trans = Files.createDirectories(tempDir.resolve("png-51-trans"));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops51.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                out51Trans.resolve("frame.png"),
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                true,
                                Optional.of(new EditorPngSequenceExportOptions(32, 32, 30.0, 0, 1, true, 90, 4))))
                        .status());
        final VideoExportFakeHost.FakeRenderCtx ctx51Trans = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx51Trans);
        assertFalse(ctx51Trans.usedSixArgConstructor);
        assertFalse(ctx51Trans.showCanvasBackground, "5.1 transparent PNG export must pass showCanvasBackground=false");
        assertFalse(ctx51Trans.showWatermark);

        VideoExportFakeHost.resetMediaRecorders();
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                ops51.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                out51.resolve("physics.png"),
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                true,
                                Optional.of(new EditorPngSequenceExportOptions(32, 32, 30.0, 0, 1, true, 90, 4, true))))
                        .status());
        assertNull(VideoExportFakeHost.FakeRenderCtx.lastCreated, "5.1 physics PNG export must fail closed");

        final VerifiedEditorFileCommandOperations.VideoRenderStaging video51Unavailable =
                ops51.renderVideoFramesOnEdt(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_VIDEO,
                        tempDir.resolve("video-51-physics.mp4"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        false,
                        Optional.of(new EditorVideoExportOptions(
                                32,
                                32,
                                30.0,
                                0,
                                1,
                                false,
                                90,
                                false,
                                EditorVideoExportOptions.VideoFormat.MP4,
                                true))));
        assertNotNull(video51Unavailable.immediateResult());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                video51Unavailable.immediateResult().status());
        assertNull(VideoExportFakeHost.FakeRenderCtx.lastCreated, "5.1 physics video export must fail closed");

        final VerifiedEditorFileCommandOperations.VideoRenderStaging video51Opaque =
                ops51.renderVideoFramesOnEdt(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_VIDEO,
                        tempDir.resolve("video-51-opaque.mp4"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        false,
                        Optional.of(new EditorVideoExportOptions(
                                32, 32, 30.0, 0, 1, false, 90, false, EditorVideoExportOptions.VideoFormat.MP4))));
        try {
            assertNull(video51Opaque.immediateResult());
            final VideoExportFakeHost.FakeRenderCtx ctx51Video = VideoExportFakeHost.FakeRenderCtx.lastCreated;
            assertNotNull(ctx51Video);
            assertFalse(ctx51Video.usedSixArgConstructor);
            assertTrue(ctx51Video.showCanvasBackground, "5.1 opaque video export must pass showCanvasBackground=true");
            assertFalse(ctx51Video.showWatermark);
        } finally {
            if (video51Opaque.tempDir() != null) {
                deleteRecursively(video51Opaque.tempDir());
            }
        }

        // 2. Cubism 5.3.05 (6-arg renderContext): physics slot + inverted background slot + watermark=false
        final VideoExportFakeHost host53 = new VideoExportFakeHost(30.0, 4, List.of());
        VideoExportFakeHost.resetMediaRecorders();
        final VerifiedTypedEditorCommandOperations ops53 = host53.ops("5.3.05", true);
        final Path out53 = Files.createDirectories(tempDir.resolve("png-53-physics"));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops53.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                out53.resolve("frame.png"),
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                true,
                                Optional.of(
                                        new EditorPngSequenceExportOptions(32, 32, 30.0, 0, 1, false, 90, 4, true))))
                        .status());
        final VideoExportFakeHost.FakeRenderCtx ctx53Png = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx53Png);
        assertTrue(ctx53Png.usedSixArgConstructor);
        assertTrue(ctx53Png.applyPhysicsAndMotionSync);
        assertTrue(ctx53Png.showCanvasBackground, "5.3 opaque PNG export must pass showCanvasBackground=true");
        assertFalse(ctx53Png.showWatermark);

        final VerifiedEditorFileCommandOperations.VideoRenderStaging video53Physics =
                ops53.renderVideoFramesOnEdt(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_VIDEO,
                        tempDir.resolve("video-53-physics.mp4"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        false,
                        Optional.of(new EditorVideoExportOptions(
                                32, 32, 30.0, 0, 1, true, 90, false, EditorVideoExportOptions.VideoFormat.MOV, true))));
        try {
            assertNull(video53Physics.immediateResult());
            final VideoExportFakeHost.FakeRenderCtx ctx53Video = VideoExportFakeHost.FakeRenderCtx.lastCreated;
            assertNotNull(ctx53Video);
            assertTrue(ctx53Video.usedSixArgConstructor);
            assertTrue(ctx53Video.applyPhysicsAndMotionSync);
            assertFalse(
                    ctx53Video.showCanvasBackground,
                    "5.3 transparent video export must pass showCanvasBackground=false");
            assertFalse(ctx53Video.showWatermark);
        } finally {
            if (video53Physics.tempDir() != null) {
                deleteRecursively(video53Physics.tempDir());
            }
        }
    }

    @Test
    void pngSequenceExportReturnsFailedAndDisposesRenderContextWhenWriteFails() throws Exception {
        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 10, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.1.03", false);
        final Path outDir = Files.createDirectories(tempDir.resolve("png-fail"));
        // Pre-create the first output frame path as a directory to trigger an ImageIO write failure.
        Files.createDirectories(outDir.resolve("frame_0000.png"));
        final EditorPngSequenceExportOptions options =
                new EditorPngSequenceExportOptions(64, 64, 30.0, 0, 2, false, 90, 4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                outDir.resolve("frame.png"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(options));

        final EditorCommandResult result = ops.execute(command);
        assertEquals(EditorCommandResult.Status.FAILED, result.status());
        final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx);
        assertFalse(ctx.usedSixArgConstructor);
        assertTrue(ctx.disposed, "Render context must be disposed in finally on write failure");
    }

    @Test
    void videoExportResamplesFramesAt15And30And60FpsAndSeparatesOutputAndSceneFpsInFfmpeg() throws Exception {
        final Path voiceWav = createSyntheticWav(tempDir.resolve("voice-fps.wav"), 1.0, 440.0);
        for (final double targetFps : new double[] {15.0, 30.0, 60.0}) {
            final VideoExportFakeHost host = new VideoExportFakeHost(
                    30.0,
                    30,
                    List.of(new VideoExportFakeHost.FakeSoundTrack(
                            true, false, true, true, 15, 0, 0, 15, false, 0.0f, -3.0, voiceWav.toFile())));
            VideoExportFakeHost.resetMediaRecorders();
            final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
            final EditorVideoExportOptions options = new EditorVideoExportOptions(
                    64, 64, targetFps, 0, 29, false, 85, true, EditorVideoExportOptions.VideoFormat.MP4);
            final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_VIDEO,
                    tempDir.resolve("out-" + (int) targetFps + ".mp4"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(options));

            final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
            try {
                assertNull(staging.immediateResult());
                assertEquals(30.0, staging.sceneFps());
                assertEquals(targetFps, staging.outputFps());
                assertEquals(30, staging.sceneTotalFrames());

                final int expectedOutputFrames = (int) Math.round(targetFps);
                final long writtenFrames;
                try (var stream = Files.list(staging.tempDir())) {
                    writtenFrames = stream.filter(
                                    p -> p.getFileName().toString().startsWith("frame_"))
                            .count();
                }
                assertEquals(expectedOutputFrames, writtenFrames, "output frame count for targetFps=" + targetFps);

                final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
                assertNotNull(ctx);
                final int expectedUniqueRenders = targetFps == 15.0 ? 15 : 30;
                assertEquals(
                        expectedUniqueRenders,
                        ctx.renderedFrames.size(),
                        "unique scene renders for targetFps=" + targetFps);

                final List<String> cmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                        staging.tempDir(),
                        command.file(),
                        staging.outputFps(),
                        staging.sceneFps(),
                        staging.startFrame(),
                        staging.sceneTotalFrames(),
                        staging.options(),
                        staging.audioTracks());
                assertEquals(String.format(Locale.ROOT, "%.3f", targetFps), cmd.get(cmd.indexOf("-framerate") + 1));
                final String filterGraph = cmd.get(cmd.indexOf("-filter_complex") + 1);
                assertTrue(
                        filterGraph.contains("atrim=start=0.000000:duration=0.500000"),
                        "audio clip duration must use sceneFps (30.0): " + filterGraph);
                assertTrue(
                        filterGraph.contains("adelay=500:all=1"),
                        "audio delay must use sceneFps (15/30 = 500ms): " + filterGraph);
                assertTrue(
                        filterGraph.contains("apad=whole_dur=1.000000,atrim=duration=1.000000"),
                        "audio total duration must use sceneFps (30/30 = 1.0s): " + filterGraph);
            } finally {
                deleteRecursively(staging.tempDir());
            }
        }
    }

    @Test
    void pngSequenceExportResamplesCustomFpsReusesFramesAndAppliesQualityCompression() throws Exception {
        // 30fps scene with 10 frames (0..9) exported at 60fps -> 20 output files, only 10 unique renders.
        final VideoExportFakeHost host60 = new VideoExportFakeHost(30.0, 10, List.of());
        VideoExportFakeHost.resetMediaRecorders();
        final Path outDir60 = Files.createDirectories(tempDir.resolve("png-60fps"));
        final EditorCommandResult res60 = host60.ops("5.3.05", false)
                .execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_PNG_SEQUENCE,
                        outDir60.resolve("seq.png"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(new EditorPngSequenceExportOptions(64, 64, 60.0, 0, 9, true, 10, 4))));
        assertEquals(EditorCommandResult.Status.EXECUTED, res60.status());
        final VideoExportFakeHost.FakeRenderCtx ctx60 = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx60);
        assertEquals(10, ctx60.renderedFrames.size(), "60fps upsampling must reuse adjacent identical scene frames");
        assertEquals(10, VideoExportFakeHost.FakeImageUnpremultiply.INSTANCE.unpremultipliedCount);
        for (int i = 0; i < 20; i++) {
            assertTrue(
                    Files.isRegularFile(outDir60.resolve(String.format(Locale.ROOT, "seq_%04d.png", i))),
                    "Missing resampled frame " + i);
        }
        assertFalse(Files.exists(outDir60.resolve("seq_0020.png")));

        // 30fps scene with 10 frames (0..9) exported at 15fps -> 5 output files, 5 unique renders.
        final VideoExportFakeHost host15 = new VideoExportFakeHost(30.0, 10, List.of());
        VideoExportFakeHost.resetMediaRecorders();
        final Path outDir15 = Files.createDirectories(tempDir.resolve("png-15fps"));
        final EditorCommandResult res15 = host15.ops("5.3.05", false)
                .execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_PNG_SEQUENCE,
                        outDir15.resolve("seq.png"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(new EditorPngSequenceExportOptions(64, 64, 15.0, 0, 9, true, 100, 4))));
        assertEquals(EditorCommandResult.Status.EXECUTED, res15.status());
        final VideoExportFakeHost.FakeRenderCtx ctx15 = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx15);
        assertEquals(List.of(0, 2, 4, 6, 8), ctx15.renderedFrames);
        for (int i = 0; i < 5; i++) {
            assertTrue(Files.isRegularFile(outDir15.resolve(String.format(Locale.ROOT, "seq_%04d.png", i))));
        }
        assertFalse(Files.exists(outDir15.resolve("seq_0005.png")));

        // Verify quality=10 vs quality=100 both produce readable alpha PNGs and distinct compression sizes.
        final BufferedImage lowQualityImg =
                ImageIO.read(outDir60.resolve("seq_0000.png").toFile());
        final BufferedImage highQualityImg =
                ImageIO.read(outDir15.resolve("seq_0000.png").toFile());
        assertNotNull(lowQualityImg);
        assertNotNull(highQualityImg);
        assertTrue(lowQualityImg.getColorModel().hasAlpha(), "Alpha channel must be preserved");
        assertTrue(highQualityImg.getColorModel().hasAlpha(), "Alpha channel must be preserved");
        final long sizeQuality10 = Files.size(outDir60.resolve("seq_0000.png"));
        final long sizeQuality100 = Files.size(outDir15.resolve("seq_0000.png"));
        assertTrue(
                sizeQuality100 < sizeQuality10,
                "quality=100 (maximum deflate compression) should be smaller than quality=10 (" + sizeQuality100
                        + " vs " + sizeQuality10 + ")");
    }

    @Test
    void pngSequenceExportPreservesNonZeroStartFrameWhenResamplingFps() throws Exception {
        // 30fps scene, frames 5..14 (10 frames) exported at 60fps -> 20 files numbered seq_0005.png..seq_0024.png.
        final VideoExportFakeHost host60 = new VideoExportFakeHost(30.0, 20, List.of());
        VideoExportFakeHost.resetMediaRecorders();
        final Path outDir60 = Files.createDirectories(tempDir.resolve("png-offset-60fps"));
        final EditorCommandResult res60 = host60.ops("5.3.05", false)
                .execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_PNG_SEQUENCE,
                        outDir60.resolve("seq.png"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(new EditorPngSequenceExportOptions(64, 64, 60.0, 5, 14, true, 100, 4))));
        assertEquals(EditorCommandResult.Status.EXECUTED, res60.status());
        assertFalse(Files.exists(outDir60.resolve("seq_0000.png")), "Must not drop startFrame=5 when resampling");
        assertFalse(Files.exists(outDir60.resolve("seq_0004.png")));
        for (int fileNumber = 5; fileNumber < 25; fileNumber++) {
            assertTrue(
                    Files.isRegularFile(outDir60.resolve(String.format(Locale.ROOT, "seq_%04d.png", fileNumber))),
                    "Missing resampled frame " + fileNumber);
        }
        assertFalse(Files.exists(outDir60.resolve("seq_0025.png")));

        // 30fps scene, frames 5..14 (10 frames) exported at 15fps -> 5 files numbered seq_0005.png..seq_0009.png.
        final VideoExportFakeHost host15 = new VideoExportFakeHost(30.0, 20, List.of());
        VideoExportFakeHost.resetMediaRecorders();
        final Path outDir15 = Files.createDirectories(tempDir.resolve("png-offset-15fps"));
        final EditorCommandResult res15 = host15.ops("5.3.05", false)
                .execute(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_PNG_SEQUENCE,
                        outDir15.resolve("seq.png"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(new EditorPngSequenceExportOptions(64, 64, 15.0, 5, 14, true, 100, 4))));
        assertEquals(EditorCommandResult.Status.EXECUTED, res15.status());
        final VideoExportFakeHost.FakeRenderCtx ctx15 = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx15);
        assertEquals(List.of(5, 7, 9, 11, 13), ctx15.renderedFrames);
        assertFalse(Files.exists(outDir15.resolve("seq_0004.png")));
        for (int fileNumber = 5; fileNumber < 10; fileNumber++) {
            assertTrue(Files.isRegularFile(outDir15.resolve(String.format(Locale.ROOT, "seq_%04d.png", fileNumber))));
        }
        assertFalse(Files.exists(outDir15.resolve("seq_0010.png")));
    }

    @Test
    void videoExportNonIntegralFpsRatio30To24RendersAllSceneFramesAndAlignsAudioDuration() throws Exception {
        final Path wav = createSyntheticWav(tempDir.resolve("short-30to24.wav"), 0.5, 440.0);
        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                3,
                List.of(new VideoExportFakeHost.FakeSoundTrack(
                        true, false, true, true, 0, 0, 0, 3, false, 0.0f, 0.0, wav.toFile())));
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 24.0, 0, 2, false, 85, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("out-30to24.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertEquals(3, VerifiedEditorFileCommandOperations.computeOutputFrameCount(3, 30.0, 24.0));
            final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
            assertNotNull(ctx);
            assertEquals(List.of(0, 1, 2), ctx.renderedFrames, "All 3 scene frames must be rendered for 30->24fps");

            final List<String> cmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                    staging.tempDir(),
                    command.file(),
                    staging.outputFps(),
                    staging.sceneFps(),
                    staging.startFrame(),
                    staging.sceneTotalFrames(),
                    staging.options(),
                    staging.audioTracks());
            assertEquals("24.000", cmd.get(cmd.indexOf("-framerate") + 1));
            final String filterGraph = cmd.get(cmd.indexOf("-filter_complex") + 1);
            assertTrue(
                    filterGraph.contains("atrim=start=0.000000:duration=0.100000"),
                    "Audio clip trim must still use sceneFps (3/30 = 0.1s): " + filterGraph);
            assertTrue(
                    filterGraph.contains("apad=whole_dur=0.125000,atrim=duration=0.125000"),
                    "Output audio duration must match video stream duration (3/24 = 0.125s): " + filterGraph);
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void videoExportCollectsNestedSceneSoundTracksRespectsParentMuteAndUsesEffectiveStartFrame() throws Exception {
        final Path topWav = createSyntheticWav(tempDir.resolve("top.wav"), 1.0, 440.0);
        final Path nestedActiveWav = createSyntheticWav(tempDir.resolve("nested-active.wav"), 1.0, 550.0);
        final Path nestedMutedParentWav = createSyntheticWav(tempDir.resolve("nested-muted.wav"), 1.0, 660.0);
        final Path nestedHiddenParentWav = createSyntheticWav(tempDir.resolve("nested-hidden.wav"), 1.0, 770.0);

        final var topTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 5, 0, 0, 30, false, 0.0f, -2.0, topWav.toFile());
        final var nestedActiveTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 10, 0, 3, 25, false, -1.0f, -3.0, nestedActiveWav.toFile());
        final var nestedMutedParentTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 0, 0, 0, 30, false, 0.0f, 0.0, nestedMutedParentWav.toFile());
        final var nestedHiddenParentTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 0, 0, 0, 30, false, 0.0f, 0.0, nestedHiddenParentWav.toFile());

        final var activeParentScene = new VideoExportFakeHost.FakeSceneTrack(false, true, true);
        final var mutedParentScene = new VideoExportFakeHost.FakeSceneTrack(true, true, true);
        final var hiddenParentScene = new VideoExportFakeHost.FakeSceneTrack(false, false, true);

        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                90,
                List.of(
                        new VideoExportFakeHost.FakeSoundTrackEntry(topTrack, null, 5),
                        // Effective outer start frame 42 already accounts for parent scene start + workArea offset.
                        new VideoExportFakeHost.FakeSoundTrackEntry(nestedActiveTrack, activeParentScene, 42),
                        new VideoExportFakeHost.FakeSoundTrackEntry(nestedMutedParentTrack, mutedParentScene, 10),
                        new VideoExportFakeHost.FakeSoundTrackEntry(nestedHiddenParentTrack, hiddenParentScene, 10)));

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 89, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("nested.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertEquals(2, staging.audioTracks().size());
            assertEquals(
                    topWav.toAbsolutePath().normalize(),
                    staging.audioTracks().get(0).sourceFile());
            assertEquals(5, staging.audioTracks().get(0).startFrame());

            final var nestedSnapshot = staging.audioTracks().get(1);
            assertEquals(nestedActiveWav.toAbsolutePath().normalize(), nestedSnapshot.sourceFile());
            assertEquals(42, nestedSnapshot.startFrame());
            assertEquals(3, nestedSnapshot.internalOffsetFrames());
            assertEquals(25, nestedSnapshot.durationFrames());
            assertEquals(-3.0, nestedSnapshot.volumeDb(), 1e-6);
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void videoExportClipsNestedAudioWindowsForHeadTailRepeatAndSkipsEmptyOrDisjointWindows() throws Exception {
        final Path headTailWav = createSyntheticWav(tempDir.resolve("nested-head-tail.wav"), 3.0, 440.0);
        final Path repeatWav = createSyntheticWav(tempDir.resolve("nested-repeat.wav"), 1.0, 550.0);
        final Path singleFrameWav = createSyntheticWav(tempDir.resolve("nested-single-frame.wav"), 1.0, 600.0);
        final Path emptyWindowWav = createSyntheticWav(tempDir.resolve("nested-empty.wav"), 1.0, 660.0);
        final Path disjointWav = createSyntheticWav(tempDir.resolve("nested-disjoint.wav"), 1.0, 770.0);

        final var parentScene = new VideoExportFakeHost.FakeSceneTrack(false, true, true);
        // Unclipped start d()=10, internalOffset=5, duration=60 (10..69), clipped by parent to [25, 54] (30 frames).
        final var headTailTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 10, 0, 5, 60, false, -6.0f, -2.5, headTailWav.toFile());
        // Unclipped start d()=10, duration=30, repeat=true, clipped by parent to [25, 84] (60 frames).
        final var repeatTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 10, 0, 0, 30, true, -3.0f, -4.0, repeatWav.toFile());
        // Single-frame track (repeat=false, duration=1) has inclusive clipped window [15, 15] and must be retained.
        final var singleFrameTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 15, 0, 0, 1, false, 0.0f, -1.0, singleFrameWav.toFile());
        // Empty clipped window (i() < h()) must be skipped.
        final var emptyTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 10, 0, 0, 30, false, 0.0f, 0.0, emptyWindowWav.toFile());
        // Clipped window [95, 110] is disjoint from export range [0, 89] and must be skipped.
        final var disjointTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 90, 0, 0, 30, false, 0.0f, 0.0, disjointWav.toFile());

        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                120,
                List.of(
                        new VideoExportFakeHost.FakeSoundTrackEntry(headTailTrack, parentScene, 10, 25, 54),
                        new VideoExportFakeHost.FakeSoundTrackEntry(repeatTrack, parentScene, 10, 25, 84),
                        new VideoExportFakeHost.FakeSoundTrackEntry(singleFrameTrack, null, 15, 15, 15),
                        new VideoExportFakeHost.FakeSoundTrackEntry(emptyTrack, parentScene, 10, 30, 29),
                        new VideoExportFakeHost.FakeSoundTrackEntry(disjointTrack, parentScene, 90, 95, 110)));

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 89, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("nested-clipped.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertEquals(3, staging.audioTracks().size());

            final var headTailSnapshot = staging.audioTracks().get(0);
            assertEquals(10, headTailSnapshot.startFrame());
            assertEquals(25, headTailSnapshot.clippedStartFrame());
            assertEquals(54, headTailSnapshot.clippedEndFrame());
            assertEquals(-2.5, headTailSnapshot.volumeDb(), 1e-6);

            final var repeatSnapshot = staging.audioTracks().get(1);
            assertEquals(10, repeatSnapshot.startFrame());
            assertEquals(25, repeatSnapshot.clippedStartFrame());
            assertEquals(84, repeatSnapshot.clippedEndFrame());
            assertTrue(repeatSnapshot.repeat());
            assertEquals(-4.0, repeatSnapshot.volumeDb(), 1e-6);

            final var singleFrameSnapshot = staging.audioTracks().get(2);
            assertEquals(15, singleFrameSnapshot.startFrame());
            assertEquals(15, singleFrameSnapshot.clippedStartFrame());
            assertEquals(15, singleFrameSnapshot.clippedEndFrame());
            assertEquals(1, singleFrameSnapshot.durationFrames());
            assertFalse(singleFrameSnapshot.repeat());
            assertEquals(-1.0, singleFrameSnapshot.volumeDb(), 1e-6);

            final String filterGraph = VerifiedEditorFileCommandOperations.buildAudioFilterComplex(
                    staging.audioTracks(), staging.sceneFps(), staging.startFrame(), staging.sceneTotalFrames());
            // Head+tail clipped: preRoll = 25 - 10 = 15, trimStart = (5 + 15)/30 = 0.666667s, dur = 30/30 = 1.000000s,
            // delay = 25/30 = 833ms.
            assertTrue(
                    filterGraph.contains(
                            "[1:a]atrim=start=0.666667:duration=1.000000,asetpts=PTS-STARTPTS,volume=-2.500dB,adelay=833:all=1[a0];"),
                    "Unexpected head/tail clipped filter: " + filterGraph);
            // Repeat clipped: loopPreRoll = (25 - 10) % 30 = 15 (0.500000s), dur = 60/30 = 2.000000s, delay = 833ms.
            assertTrue(
                    filterGraph.contains(
                            "[2:a]atrim=start=0.000000:duration=1.000000,asetpts=PTS-STARTPTS,aloop=loop=-1:size=2147483647,atrim=start=0.500000:duration=2.000000,asetpts=PTS-STARTPTS,volume=-4.000dB,adelay=833:all=1[a1];"),
                    "Unexpected repeat clipped filter: " + filterGraph);
            // Single-frame track: trimStart = 0.000000s, dur = 1/30 = 0.033333s, delay = 15/30 = 500ms.
            assertTrue(
                    filterGraph.contains(
                            "[3:a]atrim=start=0.000000:duration=0.033333,asetpts=PTS-STARTPTS,volume=-1.000dB,adelay=500:all=1[a2];"),
                    "Unexpected single-frame filter: " + filterGraph);
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void videoExportIgnoresDefaultVolumeForConstantKeyframedAndFallbackTracks() throws Exception {
        final Path constWav = createSyntheticWav(tempDir.resolve("const-vol.wav"), 2.0, 440.0);
        final Path rampWav = createSyntheticWav(tempDir.resolve("ramp-vol.wav"), 2.0, 550.0);
        final Path nullEffectWav = createSyntheticWav(tempDir.resolve("null-effect.wav"), 2.0, 660.0);

        final var rampAttr = new VideoExportFakeHost.FakeVolumeAttr(
                new int[] {0, 30, 59}, frame -> frame <= 30 ? (-12.0 + (12.0 * frame / 30.0)) : 0.0);

        final var constTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 0, 0, 0, 60, false, -10.0f, -3.5, constWav.toFile());
        final var rampTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 0, 0, 0, 60, false, -10.0f, rampAttr, rampWav.toFile());
        final var nullEffectTrack = new VideoExportFakeHost.FakeSoundTrack(
                true,
                false,
                true,
                true,
                0,
                0,
                0,
                60,
                false,
                -10.0f,
                (VideoExportFakeHost.FakeVolumeAttr) null,
                nullEffectWav.toFile());

        final VideoExportFakeHost host =
                new VideoExportFakeHost(30.0, 60, List.of(constTrack, rampTrack, nullEffectTrack));
        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 59, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("volume-parity.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertEquals(3, staging.audioTracks().size());

            // Constant attrVolume must not add defaultVolume (-10.0f).
            assertEquals(-3.5, staging.audioTracks().get(0).volumeDb(), 1e-6);

            // Keyframed attrVolume envelope must not add defaultVolume (-10.0f).
            final var rampSnapshot = staging.audioTracks().get(1);
            assertEquals(3, rampSnapshot.volumeEnvelope().size());
            assertEquals(-12.0, rampSnapshot.volumeEnvelope().get(0).volumeDb(), 1e-3);
            assertEquals(0.0, rampSnapshot.volumeEnvelope().get(1).volumeDb(), 1e-3);
            assertEquals(0.0, rampSnapshot.volumeEnvelope().get(2).volumeDb(), 1e-3);

            // Missing attrVolume must fall back to 0.0 dB instead of defaultVolume (-10.0f).
            assertEquals(0.0, staging.audioTracks().get(2).volumeDb(), 1e-6);
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void videoExportBuildsDynamicVolumeEnvelopeAndSpillsLongFilterGraphToScriptFile() throws Exception {
        final Path fadeWav = createSyntheticWav(tempDir.resolve("fade.wav"), 2.0, 440.0);
        final Path flatWav = createSyntheticWav(tempDir.resolve("flat.wav"), 2.0, 550.0);

        // Linear fade from -24 dB (frame 0) to 0 dB (frame 30), then constant 0 dB (frames 30..59).
        final var fadeAttr = new VideoExportFakeHost.FakeVolumeAttr(
                new int[] {0, 30, 59}, frame -> frame <= 30 ? (-24.0 + (24.0 * frame / 30.0)) : 0.0);
        // Keyframes exist, but values are constant (-6 dB) -> must emit constant volume=-6.000dB.
        final var flatAttr = new VideoExportFakeHost.FakeVolumeAttr(new int[] {0, 59}, frame -> -6.0);

        final var fadeTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 0, 0, 0, 60, false, 0.0f, fadeAttr, fadeWav.toFile());
        final var flatTrack = new VideoExportFakeHost.FakeSoundTrack(
                true, false, true, true, 0, 0, 0, 60, false, 0.0f, flatAttr, flatWav.toFile());

        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 60, List.of(fadeTrack, flatTrack));
        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 59, false, 90, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("envelope.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        try {
            assertNull(staging.immediateResult());
            assertEquals(2, staging.audioTracks().size());
            final var fadeSnapshot = staging.audioTracks().get(0);
            final var flatSnapshot = staging.audioTracks().get(1);

            // Collinear points on the ramp and plateau must compress to 3 breakpoints: 0s, 1.0s, 59/30s.
            assertEquals(3, fadeSnapshot.volumeEnvelope().size(), "envelope=" + fadeSnapshot.volumeEnvelope());
            assertEquals(0.0, fadeSnapshot.volumeEnvelope().get(0).timeSec(), 1e-6);
            assertEquals(-24.0, fadeSnapshot.volumeEnvelope().get(0).volumeDb(), 1e-3);
            assertEquals(1.0, fadeSnapshot.volumeEnvelope().get(1).timeSec(), 1e-6);
            assertEquals(0.0, fadeSnapshot.volumeEnvelope().get(1).volumeDb(), 1e-3);
            assertEquals(59.0 / 30.0, fadeSnapshot.volumeEnvelope().get(2).timeSec(), 1e-6);
            assertEquals(0.0, fadeSnapshot.volumeEnvelope().get(2).volumeDb(), 1e-3);

            assertTrue(flatSnapshot.volumeEnvelope().isEmpty());
            assertEquals(-6.0, flatSnapshot.volumeDb(), 1e-6);

            final String filterGraph = VerifiedEditorFileCommandOperations.buildAudioFilterComplex(
                    staging.audioTracks(), staging.sceneFps(), staging.startFrame(), staging.sceneTotalFrames());
            assertTrue(
                    filterGraph.contains(",volume=eval=frame:volume='pow(10,("),
                    "Dynamic volume track must emit eval=frame expression: " + filterGraph);
            assertTrue(
                    filterGraph.contains(",volume=-6.000dB"),
                    "Constant volume track must keep concise single-value filter: " + filterGraph);
        } finally {
            deleteRecursively(staging.tempDir());
        }

        // Verify long filter graph spills to -filter_complex_script in tempDir.
        final List<VerifiedEditorFileCommandOperations.VolumeEnvelopePoint> manyPoints = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            manyPoints.add(
                    new VerifiedEditorFileCommandOperations.VolumeEnvelopePoint(i / 30.0, (i % 2 == 0) ? -12.0 : -2.0));
        }
        final var longTrack = new VideoExportFakeHost.VideoAudioTrackSnapshotForTest(fadeWav, manyPoints).toSnapshot();
        final Path scriptStagingDir = tempDir.resolve("long-filter-staging");
        final List<String> cmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                scriptStagingDir, tempDir.resolve("long.mp4"), 30.0, 30.0, 0, 200, options, List.of(longTrack));
        assertFalse(cmd.contains("-filter_complex"), "Long filter graph should use -filter_complex_script");
        assertTrue(cmd.contains("-filter_complex_script"));
        final Path scriptPath = Path.of(cmd.get(cmd.indexOf("-filter_complex_script") + 1));
        assertTrue(Files.isRegularFile(scriptPath));
        final String scriptContent = Files.readString(scriptPath);
        assertTrue(scriptContent.length() > VerifiedEditorFileCommandOperations.FILTER_COMPLEX_SCRIPT_THRESHOLD);
        assertTrue(scriptContent.contains("volume=eval=frame:volume='pow(10,("));
    }

    @Test
    void videoFrameRenderingReturnsFailedDisposesContextAndCleansTempDirWhenWriteFails() {
        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 10, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedMediaExportCommandExecutor mediaExecutor = host.mediaExecutor("5.3.05", false);
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 2, 5, true, 90, false, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("write-fail.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final var capturedTempDir = new java.util.concurrent.atomic.AtomicReference<Path>();
        final var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = mediaExecutor.renderVideoFramesOnEdt(
                    command,
                    (width, height, expectedFrameCount) -> MediaFrameExportPipeline.create(
                            executor,
                            (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                                capturedTempDir.compareAndSet(null, targetFile.getParent());
                                throw new IOException("Simulated off-EDT PNG write failure");
                            },
                            2,
                            expectedFrameCount <= 1));
            assertNotNull(staging.immediateResult());
            assertEquals(
                    EditorCommandResult.Status.FAILED, staging.immediateResult().status());
            assertNull(staging.tempDir());
            assertNotNull(capturedTempDir.get(), "Expected off-EDT encoder to receive a temp frame path");
            assertFalse(
                    Files.exists(capturedTempDir.get()),
                    "Temporary staging directory must be cleaned up on off-EDT write failure");
            final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
            assertNotNull(ctx);
            assertFalse(ctx.applyPhysicsAndMotionSync);
            assertFalse(ctx.showCanvasBackground);
            assertFalse(ctx.showWatermark);
            assertTrue(ctx.disposed, "Render context must be disposed in finally on video write failure");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void pngSequenceAndVideoExportsRenderOnEdtAndEncodeOffEdtWithoutHostWriteImage() throws Exception {
        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 6, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", false);
        final Path pngOutDir = Files.createDirectories(tempDir.resolve("edt-boundary-png"));
        final Path pngAnchor = pngOutDir.resolve("clip.png");
        final EditorPngSequenceExportOptions pngOptions =
                new EditorPngSequenceExportOptions(64, 64, 60.0, 0, 5, true, 100, 4);
        final ResolvedEditorFileCommand pngCommand = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                pngAnchor,
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(pngOptions));

        final EditorCommandResult pngResult = ops.execute(pngCommand);
        assertEquals(EditorCommandResult.Status.EXECUTED, pngResult.status());
        assertEquals(
                0,
                VideoExportFakeHost.FakeWritableImage.writeImageCalls.get(),
                "EXPORT_PNG_SEQUENCE must not invoke host CWritableImage.writeImage for BufferedImage frames");
        assertTrue(
                VideoExportFakeHost.FakeRenderCtx.lastCreated.allCallsOnEdt.get(),
                "Host renderFrame and dispose must execute on the Swing EDT");
        assertTrue(
                VideoExportFakeHost.FakeImageUnpremultiply.INSTANCE.allCallsOnEdt.get(),
                "Host unpremultiply must execute on the Swing EDT");
        assertTrue(Files.isRegularFile(pngAnchor), "Anchor file must be copied off-EDT after sequence completion");
        assertArrayEquals(
                Files.readAllBytes(pngOutDir.resolve("clip_0000.png")),
                Files.readAllBytes(pngAnchor),
                "Anchor file must match first sequence frame byte-for-byte");
        assertArrayEquals(
                Files.readAllBytes(pngOutDir.resolve("clip_0000.png")),
                Files.readAllBytes(pngOutDir.resolve("clip_0001.png")),
                "60fps duplicate frame must match source frame byte-for-byte");

        VideoExportFakeHost.resetMediaRecorders();
        final EditorVideoExportOptions videoOptions = new EditorVideoExportOptions(
                64, 64, 60.0, 0, 5, true, 90, false, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand videoCommand = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                tempDir.resolve("edt-boundary.mp4"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(videoOptions));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(videoCommand);
        try {
            assertNull(staging.immediateResult());
            assertEquals(
                    0,
                    VideoExportFakeHost.FakeWritableImage.writeImageCalls.get(),
                    "EXPORT_VIDEO must encode temporary frames off-EDT via FastPngEncoder instead of CWritableImage.writeImage");
            assertTrue(
                    VideoExportFakeHost.FakeRenderCtx.lastCreated.allCallsOnEdt.get(),
                    "Video renderFrame and dispose must execute on the Swing EDT");
            assertTrue(
                    VideoExportFakeHost.FakeImageUnpremultiply.INSTANCE.allCallsOnEdt.get(),
                    "Video unpremultiply must execute on the Swing EDT");
            assertArrayEquals(
                    Files.readAllBytes(staging.tempDir().resolve("frame_000000.png")),
                    Files.readAllBytes(staging.tempDir().resolve("frame_000001.png")),
                    "Video duplicate frame must match source frame byte-for-byte");
        } finally {
            deleteRecursively(staging.tempDir());
        }
    }

    @Test
    void animatedGifExportMapsParametersTransparentSlotAndNonNullProgressOn19ArgVersion() throws Exception {
        final VideoExportFakeHost host = new VideoExportFakeHost(24.0, 40, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.1.03", false);
        final Path gifFile = tempDir.resolve("out-19.gif");
        final EditorAnimatedGifExportOptions legacyOptions =
                new EditorAnimatedGifExportOptions(32, 24, 24.0, 4, 8, true, true, 85);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                gifFile,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(legacyOptions));

        final EditorCommandResult result = ops.execute(command);
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertNull(VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall);
        final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx);
        assertFalse(ctx.usedSixArgConstructor);
        assertEquals(32, ctx.width);
        assertEquals(24, ctx.height);
        assertFalse(ctx.showCanvasBackground, "transparentBackground=true must invert showCanvasBackground to false");
        assertFalse(ctx.showWatermark);
        assertTrue(ctx.disposed);
        assertTrue(ctx.allCallsOnEdt.get());
        assertTrue(Files.isRegularFile(gifFile));
        assertEquals("GIF89a", new String(Files.readAllBytes(gifFile), 0, 6, StandardCharsets.US_ASCII));

        // Explicit 13-arg options on 5.1 host (with supersampling=true and applyPhysicsAndMotionSync=false)
        VideoExportFakeHost.resetMediaRecorders();
        final EditorAnimatedGifExportOptions explicit19 =
                new EditorAnimatedGifExportOptions(32, 24, 24.0, 4, 8, false, false, 80, 64, true, true, true, false);
        final EditorCommandResult explicitResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                gifFile,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(explicit19)));
        assertEquals(EditorCommandResult.Status.EXECUTED, explicitResult.status());
        assertNull(VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall);
        final VideoExportFakeHost.FakeRenderCtx explicitCtx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(explicitCtx);
        assertEquals(64, explicitCtx.width, "supersampling=true must render at 2x width");
        assertEquals(48, explicitCtx.height, "supersampling=true must render at 2x height");
        assertTrue(explicitCtx.showCanvasBackground);
        assertTrue(explicitCtx.disposed);
        final BufferedImage decoded = ImageIO.read(gifFile.toFile());
        assertNotNull(decoded);
        assertEquals(32, decoded.getWidth(), "supersampled GIF must downsample back to target width");
        assertEquals(24, decoded.getHeight(), "supersampled GIF must downsample back to target height");

        // Enabling applyPhysicsAndMotionSync on 5.0-5.1 host must fail closed with UNAVAILABLE
        VideoExportFakeHost.resetMediaRecorders();
        final EditorAnimatedGifExportOptions unsupportedPhysics =
                new EditorAnimatedGifExportOptions(32, 24, 24.0, 4, 8, false, true, 80, 256, false, false, false, true);
        final EditorCommandResult physicsResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                gifFile,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(unsupportedPhysics)));
        assertEquals(EditorCommandResult.Status.UNAVAILABLE, physicsResult.status());
        assertNull(VideoExportFakeHost.FakeRenderCtx.lastCreated);
        assertNull(VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall);
    }

    @Test
    void animatedGifExportMapsParametersTransparentSlotAndNonNullProgressOn20ArgVersion() throws Exception {
        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 50, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", false);
        final Path gifFile = tempDir.resolve("out-20.gif");
        final EditorAnimatedGifExportOptions options =
                new EditorAnimatedGifExportOptions(64, 48, 30.0, 10, 14, true, false, 75, 192, true, true, true, true);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                gifFile,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final EditorCommandResult result = ops.execute(command);
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertNull(VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall);
        final VideoExportFakeHost.FakeRenderCtx ctx = VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx);
        assertTrue(ctx.usedSixArgConstructor);
        assertEquals(128, ctx.width, "supersampling=true must render at 2x width");
        assertEquals(96, ctx.height, "supersampling=true must render at 2x height");
        assertTrue(ctx.applyPhysicsAndMotionSync);
        assertFalse(ctx.showCanvasBackground, "transparentBackground=true must invert showCanvasBackground to false");
        assertFalse(ctx.showWatermark);
        assertTrue(ctx.disposed);
        assertTrue(ctx.allCallsOnEdt.get());
        final BufferedImage decoded = ImageIO.read(gifFile.toFile());
        assertNotNull(decoded);
        assertEquals(64, decoded.getWidth());
        assertEquals(48, decoded.getHeight());
    }

    @Test
    void animatedGifExportGuardsRejectBadExtensionAndMissingParentWithoutInvokingHost() {
        final VideoExportFakeHost host = new VideoExportFakeHost(30.0, 20, List.of());
        VideoExportFakeHost.resetMediaRecorders();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", false);
        final EditorAnimatedGifExportOptions options =
                new EditorAnimatedGifExportOptions(128, 128, 30.0, 0, 5, false, true, 80);

        final EditorCommandResult badExt = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                tempDir.resolve("wrong.png"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options)));
        assertEquals(EditorCommandResult.Status.FAILED, badExt.status());
        assertNull(VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall);

        final EditorCommandResult missingParent = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                tempDir.resolve("missing-dir").resolve("anim.gif"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options)));
        assertEquals(EditorCommandResult.Status.REJECTED, missingParent.status());
        assertNull(VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall);
    }

    @Test
    void videoExportBuildsFfmpegCommandForSingleMultipleDelayOffsetRepeatAndContainers() {
        final Path framesDir = tempDir.resolve("frames");
        final Path voiceWav = tempDir.resolve("voice.wav").toAbsolutePath().normalize();
        final Path bgmWav = tempDir.resolve("bgm.wav").toAbsolutePath().normalize();

        final var delayedWithOffset = new VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot(
                voiceWav, 30, 30, 74, 15, 45, false, -3.5, List.of());
        final var repeatingBgm = new VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot(
                bgmWav, 0, 0, Integer.MAX_VALUE, 0, 30, true, -6.0, List.of());

        final EditorVideoExportOptions mp4Options = new EditorVideoExportOptions(
                128, 128, 30.0, 15, 74, false, 85, true, EditorVideoExportOptions.VideoFormat.MP4);
        final List<String> mp4Cmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                framesDir,
                tempDir.resolve("out.mp4"),
                30.0,
                15,
                60,
                mp4Options,
                List.of(delayedWithOffset, repeatingBgm));
        assertTrue(mp4Cmd.contains(voiceWav.toString()));
        assertTrue(mp4Cmd.contains(bgmWav.toString()));
        assertTrue(mp4Cmd.contains("-map"));
        assertTrue(mp4Cmd.contains("0:v"));
        assertTrue(mp4Cmd.contains("[aout]"));
        assertEquals("aac", mp4Cmd.get(mp4Cmd.indexOf("-c:a") + 1));

        final String filterGraph = mp4Cmd.get(mp4Cmd.indexOf("-filter_complex") + 1);
        assertTrue(
                filterGraph.contains(
                        "[1:a]atrim=start=0.500000:duration=1.500000,asetpts=PTS-STARTPTS,volume=-3.500dB,adelay=500:all=1[a0];"));
        assertTrue(
                filterGraph.contains(
                        "[2:a]atrim=start=0.000000:duration=1.000000,asetpts=PTS-STARTPTS,aloop=loop=-1:size=2147483647,atrim=start=0.500000:duration=2.000000,asetpts=PTS-STARTPTS,volume=-6.000dB[a1];"));
        assertTrue(
                filterGraph.contains(
                        "[a0][a1]amix=inputs=2:duration=longest:dropout_transition=0:normalize=0,apad=whole_dur=2.000000,atrim=duration=2.000000,asetpts=PTS-STARTPTS[aout]"));

        final EditorVideoExportOptions movOptions = new EditorVideoExportOptions(
                128, 128, 30.0, 0, 59, true, 85, true, EditorVideoExportOptions.VideoFormat.MOV);
        final List<String> movCmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                framesDir, tempDir.resolve("out.mov"), 30.0, 0, 60, movOptions, List.of(delayedWithOffset));
        assertEquals("aac", movCmd.get(movCmd.indexOf("-c:a") + 1));

        final EditorVideoExportOptions webmOptions = new EditorVideoExportOptions(
                128, 128, 30.0, 0, 59, false, 85, true, EditorVideoExportOptions.VideoFormat.WEBM);
        final List<String> webmCmd = VerifiedEditorFileCommandOperations.buildVideoEncodeCommand(
                framesDir, tempDir.resolve("out.webm"), 30.0, 0, 60, webmOptions, List.of(delayedWithOffset));
        assertEquals("libopus", webmCmd.get(webmCmd.indexOf("-c:a") + 1));
    }

    @Test
    void videoExportWithRealFfmpegMuxesVideoAndAudioWithinOneFrameDuration() throws Exception {
        Assumptions.assumeTrue(isToolAvailable("ffmpeg") && isToolAvailable("ffprobe"), "ffmpeg/ffprobe required");

        final Path voiceWav = createSyntheticWav(tempDir.resolve("voice-live.wav"), 0.5, 440.0);
        final Path bgmWav = createSyntheticWav(tempDir.resolve("bgm-live.wav"), 0.5, 880.0);
        final VideoExportFakeHost host = new VideoExportFakeHost(
                30.0,
                30,
                List.of(
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, false, true, true, 6, 0, 0, 15, false, 0.0f, -3.0, voiceWav.toFile()),
                        new VideoExportFakeHost.FakeSoundTrack(
                                true, false, true, true, 0, 0, 0, 15, true, 0.0f, -6.0, bgmWav.toFile())));

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);
        final Path outMp4 = tempDir.resolve("mixed.mp4");
        final EditorVideoExportOptions options = new EditorVideoExportOptions(
                64, 64, 30.0, 0, 29, false, 85, true, EditorVideoExportOptions.VideoFormat.MP4);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_VIDEO,
                outMp4,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(options));

        final VerifiedEditorFileCommandOperations.VideoRenderStaging staging = ops.renderVideoFramesOnEdt(command);
        assertNull(staging.immediateResult());
        final Path stagingDir = staging.tempDir();
        final EditorCommandResult result = ops.encodeRenderedVideoOffEdt(command, staging);
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertFalse(Files.exists(stagingDir), "staging directory must be cleaned up after encoding");
        assertTrue(Files.isRegularFile(outMp4));

        final String probeOutput = runProcess(
                "ffprobe",
                "-v",
                "error",
                "-show_entries",
                "stream=codec_type,duration",
                "-of",
                "default=noprint_wrappers=1",
                outMp4.toString());
        assertTrue(probeOutput.contains("codec_type=video"), "expected video stream: " + probeOutput);
        assertTrue(probeOutput.contains("codec_type=audio"), "expected audio stream: " + probeOutput);

        final double expectedSec = 30.0 / 30.0;
        final double frameToleranceSec = 1.0 / 30.0;
        double audioDuration = Double.NaN;
        boolean inAudio = false;
        for (String line : probeOutput.split("\\R")) {
            if (line.equals("codec_type=audio")) {
                inAudio = true;
            } else if (line.startsWith("codec_type=")) {
                inAudio = false;
            } else if (inAudio && line.startsWith("duration=")) {
                audioDuration =
                        Double.parseDouble(line.substring("duration=".length()).trim());
            }
        }
        assertTrue(
                Double.isFinite(audioDuration) && Math.abs(audioDuration - expectedSec) <= frameToleranceSec,
                "expected audio duration within 1 frame of " + expectedSec + "s, got " + audioDuration + "s");
    }

    private static boolean isToolAvailable(final String binary) {
        try {
            final Process p = new ProcessBuilder(binary, "-version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String runProcess(final String... args) throws Exception {
        final Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.getInputStream().transferTo(out);
        assertTrue(p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(0, p.exitValue(), out.toString(StandardCharsets.UTF_8));
        return out.toString(StandardCharsets.UTF_8);
    }

    private static Path createSyntheticWav(final Path path, final double seconds, final double freqHz)
            throws IOException {
        final int sampleRate = 44100;
        final int numSamples = Math.max(1, (int) Math.round(sampleRate * seconds));
        final int dataSize = numSamples * 2;
        final ByteBuffer buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(36 + dataSize);
        buf.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buf.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) 1);
        buf.putInt(sampleRate);
        buf.putInt(sampleRate * 2);
        buf.putShort((short) 2);
        buf.putShort((short) 16);
        buf.put("data".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(dataSize);
        for (int i = 0; i < numSamples; i++) {
            final double sample = Math.sin(2.0 * Math.PI * freqHz * i / sampleRate);
            buf.putShort((short) (sample * 16000));
        }
        Files.write(path, buf.array());
        return path;
    }

    private static void deleteRecursively(final Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // test cleanup
                }
            });
        } catch (IOException ignored) {
            // test cleanup
        }
    }

    static final class VideoExportFakeHost {
        final FakeVideoSceneDoc sceneDoc;
        final FakeVideoSceneViewContext sceneView;
        final FakeVideoApp app;

        VideoExportFakeHost(final double fps, final int duration, final List<Object> tracks) {
            this.sceneDoc = new FakeVideoSceneDoc(fps, duration, tracks);
            this.sceneView = new FakeVideoSceneViewContext(sceneDoc);
            this.app = new FakeVideoApp(sceneView);
            FakeVideoApp.INSTANCE = app;
        }

        VerifiedTypedEditorCommandOperations ops(final String version, final boolean includeAudioSelectors) {
            return new VerifiedTypedEditorCommandOperations(
                    resolver(version, includeAudioSelectors),
                    null,
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    null,
                    null,
                    null);
        }

        VerifiedMediaExportCommandExecutor mediaExecutor(final String version, final boolean includeAudioSelectors) {
            return new VerifiedMediaExportCommandExecutor(new VerifiedEditorFileCommandOperations(
                    resolver(version, includeAudioSelectors),
                    null,
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE));
        }

        VerifiedMemberResolver resolver(final String version, final boolean includeAudioSelectors) {
            final List<StaticSelector> s = new ArrayList<>();
            s.add(StaticSelector.staticMethod(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    EditorTestFixtures.internal(FakeVideoApp.class),
                    "instance",
                    "()" + EditorTestFixtures.type(FakeVideoApp.class),
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    FakeVideoApp.class,
                    "currentViewContext",
                    "()Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_VIEW,
                    EditorTestFixtures.internal(FakeVideoSceneViewContext.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_DOC,
                    FakeVideoSceneViewContext.class,
                    "getDoc",
                    "()" + EditorTestFixtures.type(FakeVideoSceneDoc.class)));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                    EditorTestFixtures.internal(FakeVideoSceneDoc.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_MOVIE_INFO,
                    FakeVideoSceneDoc.class,
                    "movieInfo",
                    "()" + EditorTestFixtures.type(FakeVideoMovieInfo.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOVIE_INFO_FPS, FakeVideoMovieInfo.class, "fps", "()D"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOVIE_INFO_DURATION,
                    FakeVideoMovieInfo.class,
                    "duration",
                    "()I"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.MEDIA_APP_CTRL_INSTANCE,
                    EditorTestFixtures.internal(FakeMediaAppCtrl.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeMediaAppCtrl.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_SCENE_WIDTH, FakeVideoSceneDoc.class, "width", "()I"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_SCENE_HEIGHT, FakeVideoSceneDoc.class, "height", "()I"));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.MEDIA_FRAME_TIME_CREATE,
                    EditorTestFixtures.internal(FakeFrameTime.class),
                    "(I)V",
                    1));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_FRAME_TIME_SET, FakeFrameTime.class, "setFrame", "(I)V"));
            final boolean isV52OrNewer = version.compareTo("5.2.00") >= 0;
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.MEDIA_RENDER_CTX_CREATE,
                    EditorTestFixtures.internal(FakeRenderCtx.class),
                    "(" + EditorTestFixtures.type(FakeVideoSceneDoc.class) + (isV52OrNewer ? "IIZZZ)V" : "IIZZ)V"),
                    1));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_RENDER_CTX_DISPOSE,
                    FakeRenderCtx.class,
                    "dispose",
                    "()V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_RENDER_CTX_RENDER_FRAME,
                    FakeRenderCtx.class,
                    "renderFrame",
                    "(" + EditorTestFixtures.type(FakeFrameTime.class) + ")"
                            + EditorTestFixtures.type(FakeWritableImage.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE,
                    FakeWritableImage.class,
                    "getJBufferedImage",
                    "()Ljava/awt/image/BufferedImage;"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE,
                    EditorTestFixtures.internal(FakeImageUnpremultiply.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeImageUnpremultiply.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_IMAGE_UNPREMULTIPLY_APPLY,
                    FakeImageUnpremultiply.class,
                    "apply",
                    "(Ljava/awt/image/BufferedImage;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_WRITABLE_IMAGE_WRITE_IMAGE,
                    FakeWritableImage.class,
                    "writeImage",
                    "(Ljava/io/File;)V"));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.MEDIA_CANVAS_CREATE,
                    EditorTestFixtures.internal(FakeCanvas.class),
                    "(II)V",
                    1));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.MEDIA_ARRAY_LIST_CREATE,
                    EditorTestFixtures.internal(FakeArrayList.class),
                    "()V",
                    1));
            s.add(StaticSelector.staticMethod(
                    VerifiedEditorFileCommandOperations.MEDIA_PROGRESS_MONITOR_DEFAULT,
                    EditorTestFixtures.internal(FakeProgressMonitor.class),
                    "defaultMonitor",
                    "()" + EditorTestFixtures.type(FakeProgressMonitor.class),
                    9));
            s.add(StaticSelector.staticMethod(
                    VerifiedEditorFileCommandOperations.MEDIA_EXPORT_GIF,
                    EditorTestFixtures.internal(FakeMediaAppCtrl.class),
                    isV52OrNewer ? "exportGif20" : "exportGif19",
                    "("
                            + EditorTestFixtures.type(FakeMediaAppCtrl.class)
                            + EditorTestFixtures.type(FakeVideoSceneDoc.class)
                            + "II"
                            + EditorTestFixtures.type(FakeCanvas.class)
                            + "IIILjava/io/File;IZIZZZ"
                            + (isV52OrNewer ? "ZD" : "D")
                            + EditorTestFixtures.type(FakeProgressMonitor.class)
                            + EditorTestFixtures.type(FakeArrayList.class)
                            + EditorTestFixtures.type(FakeArrayList.class)
                            + ")Z",
                    9));

            if (includeAudioSelectors) {
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                        FakeVideoSceneDoc.class,
                        "animation",
                        "()" + EditorTestFixtures.type(FakeVideoAnimation.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.ANIMATION_CURRENT_SCENE,
                        FakeVideoAnimation.class,
                        "currentScene",
                        "()" + EditorTestFixtures.type(FakeVideoSceneSource.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.SCENE_ALL_TRACKS,
                        FakeVideoSceneSource.class,
                        "allTracks",
                        "()Ljava/util/List;"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.SCENE_ALL_SOUND_TRACKS,
                        FakeVideoSceneSource.class,
                        "allSoundTracks",
                        "()Ljava/util/List;"));
                s.add(StaticSelector.classSelector(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK,
                        EditorTestFixtures.internal(FakeSoundTrack.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_ENTRY_TRACK,
                        FakeSoundTrackEntry.class,
                        "a",
                        "()" + EditorTestFixtures.type(FakeSoundTrack.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK,
                        FakeSoundTrackEntry.class,
                        "b",
                        "()" + EditorTestFixtures.type(FakeSceneTrack.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME,
                        FakeSoundTrackEntry.class,
                        "d",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_ENTRY_CLIPPED_START_FRAME,
                        FakeSoundTrackEntry.class,
                        "h",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_ENTRY_CLIPPED_END_FRAME,
                        FakeSoundTrackEntry.class,
                        "i",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_START_FRAME,
                        FakeSoundTrack.class,
                        "getStartFrame",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_IS_SOUND_TRACK,
                        FakeSoundTrack.class,
                        "isSoundTrack",
                        "()Z"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_MUTE, FakeTrackBase.class, "getMute", "()Z"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_VISIBLE_IN_HIERARCHY,
                        FakeTrackBase.class,
                        "getVisibleInHierarchy",
                        "()Z"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_SOLO_OR_VISIBLE,
                        FakeTrackBase.class,
                        "getSoloOrVisible",
                        "()Z"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_START,
                        FakeSoundTrack.class,
                        "getStart",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_INTERNAL_OFFSET,
                        FakeSoundTrack.class,
                        "getInternalOffset",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_DURATION,
                        FakeSoundTrack.class,
                        "getDuration",
                        "()I"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_IS_REPEAT,
                        FakeSoundTrack.class,
                        "isRepeat",
                        "()Z"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_TRACK_SOUND_EFFECT,
                        FakeSoundTrack.class,
                        "getSoundEffect",
                        "()" + EditorTestFixtures.type(FakeSoundEffect.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_LINKED_TRACK_RESOURCE_REF,
                        FakeSoundTrack.class,
                        "getResourceRef",
                        "()" + EditorTestFixtures.type(FakeSoundResourceRef.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_RESOURCE_REF_SRC_FILE,
                        FakeSoundResourceRef.class,
                        "getSrcFile",
                        "()Ljava/io/File;"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_SOUND_EFFECT_ATTR_VOLUME,
                        FakeSoundEffect.class,
                        "getAttrVolume",
                        "()" + EditorTestFixtures.type(FakeVolumeAttr.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_ATTR_VOLUME_DOUBLE_VALUE,
                        FakeVolumeAttr.class,
                        "getDoubleValue",
                        "(I)D"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MEDIA_ATTR_VOLUME_KEY_FRAMES,
                        FakeVolumeAttr.class,
                        "getKeyFrames",
                        "()[I"));
            }

            return TestVerifiedResolvers.create(
                    version,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    s,
                    VideoExportFakeHost.class.getClassLoader());
        }

        public static final class FakeVideoApp {
            static FakeVideoApp INSTANCE;
            final Object viewContext;

            FakeVideoApp(final Object viewContext) {
                this.viewContext = viewContext;
            }

            public static FakeVideoApp instance() {
                return INSTANCE;
            }

            public Object currentViewContext() {
                return viewContext;
            }
        }

        public static final class FakeVideoSceneViewContext {
            final FakeVideoSceneDoc doc;

            FakeVideoSceneViewContext(final FakeVideoSceneDoc doc) {
                this.doc = doc;
            }

            public FakeVideoSceneDoc getDoc() {
                return doc;
            }
        }

        public static final class FakeVideoSceneDoc {
            final FakeVideoMovieInfo movieInfo;
            final FakeVideoAnimation animation;

            FakeVideoSceneDoc(final double fps, final int duration, final List<Object> tracks) {
                this.movieInfo = new FakeVideoMovieInfo(fps, duration);
                this.animation = new FakeVideoAnimation(new FakeVideoSceneSource(tracks));
            }

            public int width() {
                return 64;
            }

            public int height() {
                return 64;
            }

            public FakeVideoMovieInfo movieInfo() {
                return movieInfo;
            }

            public FakeVideoAnimation animation() {
                return animation;
            }
        }

        public static final class FakeVideoMovieInfo {
            final double fps;
            final int duration;

            FakeVideoMovieInfo(final double fps, final int duration) {
                this.fps = fps;
                this.duration = duration;
            }

            public double fps() {
                return fps;
            }

            public int duration() {
                return duration;
            }
        }

        public static final class FakeVideoAnimation {
            final FakeVideoSceneSource scene;

            FakeVideoAnimation(final FakeVideoSceneSource scene) {
                this.scene = scene;
            }

            public FakeVideoSceneSource currentScene() {
                return scene;
            }
        }

        public static final class FakeVideoSceneSource {
            final List<Object> tracks;
            final List<FakeSoundTrackEntry> soundTrackEntries;

            FakeVideoSceneSource(final List<Object> tracks) {
                this.tracks = List.copyOf(tracks);
                final List<FakeSoundTrackEntry> entries = new ArrayList<>();
                for (final Object item : tracks) {
                    if (item instanceof FakeSoundTrackEntry entry) {
                        entries.add(entry);
                    } else if (item instanceof FakeSoundTrack soundTrack) {
                        final int effectiveStart = soundTrack.start != 0 ? soundTrack.start : soundTrack.startFrame;
                        entries.add(new FakeSoundTrackEntry(soundTrack, null, effectiveStart));
                    }
                }
                this.soundTrackEntries = List.copyOf(entries);
            }

            public List<Object> allTracks() {
                return tracks;
            }

            public List<FakeSoundTrackEntry> allSoundTracks() {
                return soundTrackEntries;
            }
        }

        public static final class FakeFrameTime {
            int frame;

            public FakeFrameTime(final int frame) {
                this.frame = frame;
            }

            public void setFrame(final int frame) {
                this.frame = frame;
            }
        }

        static void resetMediaRecorders() {
            FakeRenderCtx.lastCreated = null;
            FakeWritableImage.failNextWrite = false;
            FakeWritableImage.writeImageCalls.set(0);
            FakeImageUnpremultiply.INSTANCE.allCallsOnEdt.set(true);
            FakeImageUnpremultiply.INSTANCE.unpremultipliedCount = 0;
            FakeMediaAppCtrl.INSTANCE.lastGifCall = null;
        }

        public static final class FakeRenderCtx {
            static FakeRenderCtx lastCreated;
            final int width;
            final int height;
            final boolean applyPhysicsAndMotionSync;
            final boolean showCanvasBackground;
            final boolean showWatermark;
            final boolean usedSixArgConstructor;
            final List<Integer> renderedFrames = new ArrayList<>();
            boolean disposed;

            public FakeRenderCtx(
                    final FakeVideoSceneDoc doc,
                    final int width,
                    final int height,
                    final boolean showCanvasBackground,
                    final boolean showWatermark) {
                this.width = width;
                this.height = height;
                this.applyPhysicsAndMotionSync = false;
                this.showCanvasBackground = showCanvasBackground;
                this.showWatermark = showWatermark;
                this.usedSixArgConstructor = false;
                lastCreated = this;
            }

            public FakeRenderCtx(
                    final FakeVideoSceneDoc doc,
                    final int width,
                    final int height,
                    final boolean applyPhysicsAndMotionSync,
                    final boolean showCanvasBackground,
                    final boolean showWatermark) {
                this.width = width;
                this.height = height;
                this.applyPhysicsAndMotionSync = applyPhysicsAndMotionSync;
                this.showCanvasBackground = showCanvasBackground;
                this.showWatermark = showWatermark;
                this.usedSixArgConstructor = true;
                lastCreated = this;
            }

            final java.util.concurrent.atomic.AtomicBoolean allCallsOnEdt =
                    new java.util.concurrent.atomic.AtomicBoolean(true);

            public FakeWritableImage renderFrame(final FakeFrameTime frameTime) {
                Objects.requireNonNull(frameTime, "frameTime");
                if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
                    allCallsOnEdt.set(false);
                }
                renderedFrames.add(frameTime.frame);
                final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        final int a = ((x * 4 + y * 2) & 0xFF);
                        final int r = ((x * 5 + frameTime.frame * 7) & 0xFF);
                        final int g = ((y * 5) & 0xFF);
                        final int b = ((x ^ y) & 0xFF);
                        img.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                    }
                }
                return new FakeWritableImage(img);
            }

            public void dispose() {
                if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
                    allCallsOnEdt.set(false);
                }
                disposed = true;
            }
        }

        public static final class FakeWritableImage {
            static boolean failNextWrite;
            static final java.util.concurrent.atomic.AtomicInteger writeImageCalls =
                    new java.util.concurrent.atomic.AtomicInteger();
            final BufferedImage image;

            FakeWritableImage(final BufferedImage image) {
                this.image = image;
            }

            public BufferedImage getJBufferedImage() {
                return image;
            }

            public void writeImage(final File output) {
                Objects.requireNonNull(output, "output");
                writeImageCalls.incrementAndGet();
                if (failNextWrite) {
                    failNextWrite = false;
                    throw new RuntimeException("Simulated PNG write failure");
                }
                try {
                    ImageIO.write(image, "png", output);
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }

        public static final class FakeImageUnpremultiply {
            public static final FakeImageUnpremultiply INSTANCE = new FakeImageUnpremultiply();
            final java.util.concurrent.atomic.AtomicBoolean allCallsOnEdt =
                    new java.util.concurrent.atomic.AtomicBoolean(true);
            int unpremultipliedCount;

            public void apply(final BufferedImage image) {
                Objects.requireNonNull(image, "image");
                if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
                    allCallsOnEdt.set(false);
                }
                unpremultipliedCount++;
            }
        }

        public static final class FakeCanvas {
            final int width;
            final int height;

            public FakeCanvas(final int width, final int height) {
                this.width = width;
                this.height = height;
            }
        }

        public static final class FakeArrayList {}

        public static final class FakeProgressMonitor {
            public static FakeProgressMonitor defaultMonitor() {
                return new FakeProgressMonitor();
            }
        }

        static final class GifInvocation {
            final int arity;
            final int startFrame;
            final int endFrame;
            final int width;
            final int height;
            final File outputFile;
            final int colorCount;
            final boolean dither;
            final int loopCount;
            final boolean supersampling;
            final boolean frameOptimization;
            final boolean applyPhysicsAndMotionSync;
            final boolean transparentBackground;
            final double fps;
            final FakeProgressMonitor progressMonitor;

            GifInvocation(
                    final int arity,
                    final int startFrame,
                    final int endFrame,
                    final int width,
                    final int height,
                    final File outputFile,
                    final int colorCount,
                    final boolean dither,
                    final int loopCount,
                    final boolean supersampling,
                    final boolean frameOptimization,
                    final boolean applyPhysicsAndMotionSync,
                    final boolean transparentBackground,
                    final double fps,
                    final FakeProgressMonitor progressMonitor) {
                this.arity = arity;
                this.startFrame = startFrame;
                this.endFrame = endFrame;
                this.width = width;
                this.height = height;
                this.outputFile = outputFile;
                this.colorCount = colorCount;
                this.dither = dither;
                this.loopCount = loopCount;
                this.supersampling = supersampling;
                this.frameOptimization = frameOptimization;
                this.applyPhysicsAndMotionSync = applyPhysicsAndMotionSync;
                this.transparentBackground = transparentBackground;
                this.fps = fps;
                this.progressMonitor = progressMonitor;
            }
        }

        public static final class FakeMediaAppCtrl {
            public static final FakeMediaAppCtrl INSTANCE = new FakeMediaAppCtrl();
            GifInvocation lastGifCall;

            public static boolean exportGif19(
                    final FakeMediaAppCtrl appCtrl,
                    final FakeVideoSceneDoc sceneDoc,
                    final int startFrame,
                    final int endFrame,
                    final FakeCanvas canvas,
                    final int width,
                    final int height,
                    final int fpsInt,
                    final File output,
                    final int colorCount,
                    final boolean dither,
                    final int loopCount,
                    final boolean supersampling,
                    final boolean frameOptimization,
                    final boolean transparentBackground,
                    final double fps,
                    final FakeProgressMonitor progressMonitor,
                    final FakeArrayList list1,
                    final FakeArrayList list2) {
                Objects.requireNonNull(progressMonitor, "progressMonitor must not be null");
                INSTANCE.lastGifCall = new GifInvocation(
                        19,
                        startFrame,
                        endFrame,
                        width,
                        height,
                        output,
                        colorCount,
                        dither,
                        loopCount,
                        supersampling,
                        frameOptimization,
                        false,
                        transparentBackground,
                        fps,
                        progressMonitor);
                return true;
            }

            public static boolean exportGif20(
                    final FakeMediaAppCtrl appCtrl,
                    final FakeVideoSceneDoc sceneDoc,
                    final int startFrame,
                    final int endFrame,
                    final FakeCanvas canvas,
                    final int width,
                    final int height,
                    final int fpsInt,
                    final File output,
                    final int colorCount,
                    final boolean dither,
                    final int loopCount,
                    final boolean supersampling,
                    final boolean frameOptimization,
                    final boolean applyPhysicsAndMotionSync,
                    final boolean transparentBackground,
                    final double fps,
                    final FakeProgressMonitor progressMonitor,
                    final FakeArrayList list1,
                    final FakeArrayList list2) {
                Objects.requireNonNull(progressMonitor, "progressMonitor must not be null");
                INSTANCE.lastGifCall = new GifInvocation(
                        20,
                        startFrame,
                        endFrame,
                        width,
                        height,
                        output,
                        colorCount,
                        dither,
                        loopCount,
                        supersampling,
                        frameOptimization,
                        applyPhysicsAndMotionSync,
                        transparentBackground,
                        fps,
                        progressMonitor);
                return true;
            }
        }

        public abstract static class FakeTrackBase {
            final boolean mute;
            final boolean visibleInHierarchy;
            final boolean soloOrVisible;

            FakeTrackBase(final boolean mute, final boolean visibleInHierarchy, final boolean soloOrVisible) {
                this.mute = mute;
                this.visibleInHierarchy = visibleInHierarchy;
                this.soloOrVisible = soloOrVisible;
            }

            public boolean getMute() {
                return mute;
            }

            public boolean getVisibleInHierarchy() {
                return visibleInHierarchy;
            }

            public boolean getSoloOrVisible() {
                return soloOrVisible;
            }
        }

        public static final class FakeSceneTrack extends FakeTrackBase {
            FakeSceneTrack(final boolean mute, final boolean visibleInHierarchy, final boolean soloOrVisible) {
                super(mute, visibleInHierarchy, soloOrVisible);
            }
        }

        public static final class FakeSoundTrackEntry {
            final FakeSoundTrack track;
            final FakeSceneTrack parentSceneTrack;
            final int effectiveStartFrame;
            final int clippedStartFrame;
            final int clippedEndFrame;

            FakeSoundTrackEntry(
                    final FakeSoundTrack track, final FakeSceneTrack parentSceneTrack, final int effectiveStartFrame) {
                this(
                        track,
                        parentSceneTrack,
                        effectiveStartFrame,
                        effectiveStartFrame,
                        track.repeat ? Integer.MAX_VALUE : effectiveStartFrame + Math.max(1, track.duration) - 1);
            }

            FakeSoundTrackEntry(
                    final FakeSoundTrack track,
                    final FakeSceneTrack parentSceneTrack,
                    final int effectiveStartFrame,
                    final int clippedStartFrame,
                    final int clippedEndFrame) {
                this.track = track;
                this.parentSceneTrack = parentSceneTrack;
                this.effectiveStartFrame = effectiveStartFrame;
                this.clippedStartFrame = clippedStartFrame;
                this.clippedEndFrame = clippedEndFrame;
            }

            public FakeSoundTrack a() {
                return track;
            }

            public FakeSceneTrack b() {
                return parentSceneTrack;
            }

            public int d() {
                return effectiveStartFrame;
            }

            public int h() {
                return clippedStartFrame;
            }

            public int i() {
                return clippedEndFrame;
            }
        }

        record VideoAudioTrackSnapshotForTest(
                Path sourceFile, List<VerifiedEditorFileCommandOperations.VolumeEnvelopePoint> points) {
            VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot toSnapshot() {
                return new VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot(
                        sourceFile, 0, 0, 199, 0, 200, false, 0.0, points);
            }
        }

        public static final class FakeSoundTrack extends FakeTrackBase {
            final boolean soundTrack;
            final int start;
            final int startFrame;
            final int internalOffset;
            final int duration;
            final boolean repeat;
            final float defaultVolume;
            final FakeSoundEffect soundEffect;
            final FakeSoundResourceRef resourceRef;

            FakeSoundTrack(
                    final boolean soundTrack,
                    final boolean mute,
                    final boolean visibleInHierarchy,
                    final boolean soloOrVisible,
                    final int start,
                    final int startFrame,
                    final int internalOffset,
                    final int duration,
                    final boolean repeat,
                    final float defaultVolume,
                    final double attrVolumeDb,
                    final File srcFile) {
                this(
                        soundTrack,
                        mute,
                        visibleInHierarchy,
                        soloOrVisible,
                        start,
                        startFrame,
                        internalOffset,
                        duration,
                        repeat,
                        defaultVolume,
                        new FakeVolumeAttr(attrVolumeDb),
                        srcFile);
            }

            FakeSoundTrack(
                    final boolean soundTrack,
                    final boolean mute,
                    final boolean visibleInHierarchy,
                    final boolean soloOrVisible,
                    final int start,
                    final int startFrame,
                    final int internalOffset,
                    final int duration,
                    final boolean repeat,
                    final float defaultVolume,
                    final FakeVolumeAttr volumeAttr,
                    final File srcFile) {
                super(mute, visibleInHierarchy, soloOrVisible);
                this.soundTrack = soundTrack;
                this.start = start;
                this.startFrame = startFrame;
                this.internalOffset = internalOffset;
                this.duration = duration;
                this.repeat = repeat;
                this.defaultVolume = defaultVolume;
                this.soundEffect = new FakeSoundEffect(volumeAttr);
                this.resourceRef = new FakeSoundResourceRef(srcFile);
            }

            public boolean isSoundTrack() {
                return soundTrack;
            }

            public int getStart() {
                return start;
            }

            public int getStartFrame() {
                return startFrame;
            }

            public int getInternalOffset() {
                return internalOffset;
            }

            public int getDuration() {
                return duration;
            }

            public boolean isRepeat() {
                return repeat;
            }

            public float getDefaultVolume() {
                return defaultVolume;
            }

            public FakeSoundEffect getSoundEffect() {
                return soundEffect;
            }

            public FakeSoundResourceRef getResourceRef() {
                return resourceRef;
            }
        }

        public static final class FakeSoundEffect {
            final FakeVolumeAttr attrVolume;

            FakeSoundEffect(final FakeVolumeAttr attrVolume) {
                this.attrVolume = attrVolume;
            }

            public FakeVolumeAttr getAttrVolume() {
                return attrVolume;
            }
        }

        public static final class FakeVolumeAttr {
            final int[] keyFrames;
            final java.util.function.IntToDoubleFunction evaluator;

            FakeVolumeAttr(final double volumeDb) {
                this(new int[0], frame -> volumeDb);
            }

            FakeVolumeAttr(final int[] keyFrames, final java.util.function.IntToDoubleFunction evaluator) {
                this.keyFrames = keyFrames;
                this.evaluator = evaluator;
            }

            public int[] getKeyFrames() {
                return keyFrames;
            }

            public double getDoubleValue(final int frame) {
                return evaluator.applyAsDouble(frame);
            }
        }

        public static final class FakeSoundResourceRef {
            final File srcFile;

            FakeSoundResourceRef(final File srcFile) {
                this.srcFile = srcFile;
            }

            public File getSrcFile() {
                return srcFile;
            }
        }
    }

    @Test
    void exportAsTemplateSupportsBundleModeAndEnforcesOverwriteAndSymlinkGuards() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path bundleDir = Files.createDirectories(tempDir.resolve("tpl-bundle"));
        Path bundleModel = bundleDir.resolve("head_rig.cmo3");
        EditorCommandResult bundleResult =
                ops.execute(resolvedBundle(EditorFileCommand.EXPORT_AS_TEMPLATE, bundleModel));
        assertEquals(EditorCommandResult.Status.EXECUTED, bundleResult.status());
        assertTrue(Files.isRegularFile(bundleModel));
        assertTrue(Files.size(bundleModel) > 0L);
        assertTrue(Files.isRegularFile(bundleDir.resolve("thumbnail.png")));
        assertTrue(Files.isRegularFile(bundleDir.resolve("head_rig.json")));
        assertEquals(1, host.exportedTemplates.size());
        assertTrue(host.exportedTemplates.get(0).bundleScoped());
        assertEquals("head_rig", host.exportedTemplates.get(0).templateName());

        // Single-file REJECT_EXISTING refuses existing .cmo3
        Path existingSingle = tempDir.resolve("existing.cmo3");
        Files.writeString(existingSingle, "existing");
        EditorCommandResult singleRejected = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_AS_TEMPLATE, existingSingle, EditorOverwritePolicy.REJECT_EXISTING, false));
        assertEquals(EditorCommandResult.Status.REJECTED, singleRejected.status());

        // Bundle REJECT_EXISTING refuses when companion thumbnail.png already exists
        Path collisionDir = Files.createDirectories(tempDir.resolve("tpl-collision"));
        Files.writeString(collisionDir.resolve("thumbnail.png"), "existing-thumb");
        EditorCommandResult thumbRejected = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_AS_TEMPLATE,
                collisionDir.resolve("fresh.cmo3"),
                EditorOverwritePolicy.REJECT_EXISTING,
                true));
        assertEquals(EditorCommandResult.Status.REJECTED, thumbRejected.status());
        assertFalse(Files.exists(collisionDir.resolve("fresh.cmo3")));

        // Bundle REJECT_EXISTING refuses when companion <name>.json already exists
        Path jsonCollisionDir = Files.createDirectories(tempDir.resolve("tpl-json-collision"));
        Files.writeString(jsonCollisionDir.resolve("fresh.json"), "{}");
        EditorCommandResult jsonRejected = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_AS_TEMPLATE,
                jsonCollisionDir.resolve("fresh.cmo3"),
                EditorOverwritePolicy.REJECT_EXISTING,
                true));
        assertEquals(EditorCommandResult.Status.REJECTED, jsonRejected.status());
        assertFalse(Files.exists(jsonCollisionDir.resolve("fresh.cmo3")));

        // Bundle rejects symlinked companion file
        Path symlinkDir = Files.createDirectories(tempDir.resolve("tpl-symlink"));
        Path outside = tempDir.resolve("outside.png");
        Files.writeString(outside, "outside");
        try {
            Files.createSymbolicLink(symlinkDir.resolve("thumbnail.png"), outside);
        } catch (UnsupportedOperationException | IOException ignored) {
            return;
        }
        EditorCommandResult symlinkRejected =
                ops.execute(resolvedBundle(EditorFileCommand.EXPORT_AS_TEMPLATE, symlinkDir.resolve("linked.cmo3")));
        assertEquals(EditorCommandResult.Status.REJECTED, symlinkRejected.status());
        assertFalse(Files.exists(symlinkDir.resolve("linked.cmo3")));
    }

    @Test
    void exportAsTemplateMapsBridgeFailuresInvalidStateUnavailableAndVersionGating() throws Exception {
        FakeHost host = new FakeHost();

        // 5.0.06 is below ReviewedVersions.since("5.1.00")
        Path v50Target = tempDir.resolve("v50.cmo3");
        EditorCommandResult unsupported =
                host.ops("5.0.06").execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, v50Target));
        assertEquals(EditorCommandResult.Status.UNSUPPORTED_VERSION, unsupported.status());
        assertFalse(Files.exists(v50Target));

        // 5.1.00 is supported
        Path v51Target = tempDir.resolve("v51.cmo3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                host.ops("5.1.00")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, v51Target))
                        .status());
        assertTrue(Files.isRegularFile(v51Target));

        // UncheckedIOException (e.g., saveModel false / I/O failure) -> FAILED
        host.templateExporter = target -> {
            throw new UncheckedIOException(new IOException("CModelSource.saveModel returned false"));
        };
        assertEquals(
                EditorCommandResult.Status.FAILED,
                host.ops("5.3.05")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tempDir.resolve("io-fail.cmo3")))
                        .status());

        // Missing or zero-byte output file -> FAILED
        host.templateExporter = target -> {};
        assertEquals(
                EditorCommandResult.Status.FAILED,
                host.ops("5.3.05")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tempDir.resolve("missing.cmo3")))
                        .status());
        host.templateExporter = target -> {
            try {
                Files.write(target.modelFile(), new byte[0]);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        };
        assertEquals(
                EditorCommandResult.Status.FAILED,
                host.ops("5.3.05")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tempDir.resolve("empty.cmo3")))
                        .status());

        // IllegalStateException (no active modeling doc / busy Undo) -> INVALID_STATE
        host.templateExporter = target -> {
            throw new IllegalStateException("No active modeling document is available");
        };
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                host.ops("5.3.05")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tempDir.resolve("no-doc.cmo3")))
                        .status());

        // Unavailable / null templateExporter -> UNAVAILABLE
        host.templateExporter = null;
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                host.ops("5.3.05")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tempDir.resolve("unavail.cmo3")))
                        .status());
    }

    private static ResolvedEditorFileCommand resolved(final EditorFileCommand cmd, final Path file) {
        return new ResolvedEditorFileCommand(cmd, file, EditorOverwritePolicy.REPLACE_EXISTING);
    }

    private static ResolvedEditorFileCommand resolved(
            final EditorFileCommand cmd,
            final Path file,
            final java.util.Optional<dev.turboism.sdk.cubism.command.EditorFileCommandOptions> options) {
        return new ResolvedEditorFileCommand(cmd, file, EditorOverwritePolicy.REPLACE_EXISTING, false, options);
    }

    private static ResolvedEditorFileCommand resolvedBundle(final EditorFileCommand cmd, final Path file) {
        return new ResolvedEditorFileCommand(cmd, file, EditorOverwritePolicy.REPLACE_EXISTING, true);
    }

    private static ResolvedEditorFileCommand resolvedBundle(
            final EditorFileCommand cmd,
            final Path file,
            final EditorOverwritePolicy overwritePolicy,
            final java.util.Optional<dev.turboism.sdk.cubism.command.EditorFileCommandOptions> options) {
        return new ResolvedEditorFileCommand(cmd, file, overwritePolicy, true, options);
    }

    private static UserFileHandle fileHandle(final String id, final UserFileMode mode, final String displayName) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return displayName;
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    static final class TestAuthoringWriter implements EditorAuthoringWriter {
        int calls;
        int undoCount;
        int rolledBack;
        Set<EditorRefreshRequirement> lastRefreshRequirements = Set.of();
        EditorAuthoringTransactionCoordinator coordinator;

        @Override
        public EditorAuthoringTransactionCoordinator coordinator() {
            return coordinator;
        }

        @Override
        public void apply(final EditorAuthoringWrite write) {
            calls++;
            final EditorUndoContribution contribution = write.contribution(() -> true);
            contribution.undoAdmission().admit(new Object(), contribution.standaloneLabel());
            try {
                contribution.mutation().run();
                if (!contribution.applied().getAsBoolean()) {
                    rollback(contribution, new IllegalStateException("postcondition failed"));
                }
            } catch (RuntimeException failure) {
                rollback(contribution, failure);
            }
            undoCount++;
            lastRefreshRequirements = contribution.refreshRequirements();
        }

        private void rollback(final EditorUndoContribution contribution, final RuntimeException cause) {
            rolledBack++;
            contribution.compensation().run();
            if (!contribution.restored().getAsBoolean()) {
                throw new IllegalStateException("rollback verification failed", cause);
            }
            throw cause;
        }
    }

    /**
     * Motion-import I/O port that records the thread of every file-system touch. The read path also
     * round-trips the EDT, so a source read that regressed onto the dispatch thread fails loudly
     * instead of silently freezing the editor.
     */
    static final class RecordingMotionImportIo implements VerifiedEditorFileCommandOperations.MotionImportIo {
        int opens;
        int temporaryWrites;
        int discards;
        boolean anyCallOnEdt;
        boolean edtRanDuringRead;
        Path lastTemporary;
        Runnable onOpen = () -> {};

        @Override
        public Reader openSource(final Path sourcePath) throws IOException {
            opens++;
            noteThread();
            final AtomicBoolean ran = new AtomicBoolean();
            try {
                SwingUtilities.invokeAndWait(() -> ran.set(true));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while probing the EDT during motion import", interrupted);
            } catch (InvocationTargetException failure) {
                throw new IOException("EDT probe failed during motion import", failure);
            }
            edtRanDuringRead = edtRanDuringRead || ran.get();
            onOpen.run();
            return Files.newBufferedReader(sourcePath, StandardCharsets.UTF_8);
        }

        @Override
        public Path writeTemporaryMotion(final String motion3Json) throws IOException {
            temporaryWrites++;
            noteThread();
            lastTemporary = Files.createTempFile("turboism-motion-import-test-", ".motion3.json");
            Files.writeString(lastTemporary, motion3Json, StandardCharsets.UTF_8);
            return lastTemporary;
        }

        @Override
        public void discardTemporaryMotion(final Path temporary) {
            discards++;
            noteThread();
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // Mirrors the production port's best-effort cleanup.
            }
        }

        void reset() {
            opens = 0;
            temporaryWrites = 0;
            discards = 0;
            anyCallOnEdt = false;
            edtRanDuringRead = false;
            lastTemporary = null;
        }

        private void noteThread() {
            if (SwingUtilities.isEventDispatchThread()) anyCallOnEdt = true;
        }
    }

    @Test
    void replaceModelResourceUsesReloadContextWithSymmetricUndoRedoAndVersionAwareViewRefresh() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        Path initialCmo3 = tempDir.resolve("initial.cmo3");
        Path replacementCmo3 = tempDir.resolve("replacement.cmo3");
        writeValidCmo3(initialCmo3);
        writeValidCmo3(replacementCmo3);
        host.fileResource.setSrcFile(initialCmo3.toFile());

        // 5.3.05 invokes reload(d), updateMap(), resetAllViewContext(), and updateModified()
        VerifiedTypedEditorCommandOperations ops53 = host.ops("5.3.05");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops53.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, replacementCmo3))
                        .status());
        assertEquals(replacementCmo3.toFile(), host.fileResource.srcFile);
        assertEquals(1, host.fileResource.reloadWithContextCount);
        assertEquals(0, host.fileResource.fireReloadCount);
        assertEquals(1, host.sceneDoc.animation.resourceManager.updateMapCount);
        assertEquals(1, host.sceneDoc.resetAllViewContextCount);
        assertTrue(host.sceneDoc.updateModifiedCount >= 1);

        // Undo restores initial file and invokes reload(d) + view refresh symmetrically
        host.undoLast();
        assertEquals(initialCmo3.toFile(), host.fileResource.srcFile);
        assertEquals(2, host.fileResource.reloadWithContextCount);
        assertEquals(0, host.fileResource.fireReloadCount);
        assertEquals(2, host.sceneDoc.resetAllViewContextCount);

        // Redo re-applies replacement file and invokes reload(d) + view refresh symmetrically
        host.redoLast();
        assertEquals(replacementCmo3.toFile(), host.fileResource.srcFile);
        assertEquals(3, host.fileResource.reloadWithContextCount);
        assertEquals(0, host.fileResource.fireReloadCount);
        assertEquals(3, host.sceneDoc.resetAllViewContextCount);

        // 5.1.03 omits resetAllViewContext() without failing or degrading to UNAVAILABLE
        FakeHost host51 = new FakeHost();
        host51.app.viewContext = host51.sceneView;
        host51.fileResource.setSrcFile(initialCmo3.toFile());
        VerifiedTypedEditorCommandOperations ops51 = host51.ops("5.1.03");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops51.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, replacementCmo3))
                        .status());
        assertEquals(replacementCmo3.toFile(), host51.fileResource.srcFile);
        assertEquals(1, host51.fileResource.reloadWithContextCount);
        assertEquals(0, host51.sceneDoc.resetAllViewContextCount);
        assertTrue(host51.sceneDoc.updateModifiedCount >= 1);
    }

    @Test
    void replaceModelReusesOrRegistersResourceTreeEntryWithUndoRedoAndRollback() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Object originalRef = host.track.resourceRef();

        // 1. Unregistered .cmo3: constructs CResource_Linked_Model, adds to rootGroup, calls updateMap + reload(d)
        Path freshCmo3 = tempDir.resolve("fresh.cmo3");
        writeValidCmo3(freshCmo3);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, freshCmo3))
                        .status());
        FakeHost.FakeLinkedModel createdRef = (FakeHost.FakeLinkedModel) host.track.resourceRef();
        assertEquals(freshCmo3.toFile(), createdRef.file);
        assertEquals(1, createdRef.reloadWithContextCount);
        assertEquals(0, createdRef.fireReloadCount);
        assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
        assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertTrue(host.sceneDoc.animation.resourceManager.updateMapCount >= 1);
        assertEquals(1, host.sceneDoc.resetAllViewContextCount);

        // Undo restores previous track ref and removes newly registered resource tree entry
        host.undoLast();
        assertSame(originalRef, host.track.resourceRef());
        assertEquals(0, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
        assertEquals(0, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertEquals(2, host.sceneDoc.resetAllViewContextCount);

        // Redo re-registers the entry, re-binds track, and reloads
        host.redoLast();
        assertSame(createdRef, host.track.resourceRef());
        assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
        assertEquals(1, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
        assertEquals(2, createdRef.reloadWithContextCount);
        assertEquals(3, host.sceneDoc.resetAllViewContextCount);

        // 2. Already-registered .cmo3: reuses existing CResource_Linked_Model without duplicating rootGroup
        Path existingCmo3 = tempDir.resolve("existing.cmo3");
        writeValidCmo3(existingCmo3);
        FakeHost.FakeLinkedModel preRegistered = new FakeHost.FakeLinkedModel(existingCmo3.toFile());
        host.sceneDoc.animation.resourceManager.rootGroup.add(preRegistered, -1);
        int entriesBeforeReuse = host.sceneDoc.animation.resourceManager.rootGroup.entries.size();

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, existingCmo3))
                        .status());
        assertSame(preRegistered, host.track.resourceRef());
        assertEquals(1, preRegistered.reloadWithContextCount);
        assertEquals(entriesBeforeReuse, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());

        // Undo restores previous track ref without removing the pre-existing resource entry
        host.undoLast();
        assertSame(createdRef, host.track.resourceRef());
        assertEquals(entriesBeforeReuse, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
    }

    @Test
    void replaceModelAndResourceRejectInvalidCmo3AndRollBackHostResetFailure() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Path initialCmo3 = tempDir.resolve("initial-ok.cmo3");
        writeValidCmo3(initialCmo3);
        host.fileResource.setSrcFile(initialCmo3.toFile());
        Object originalRef = host.track.resourceRef();

        // Empty, truncated, and non-CAFF .cmo3 files fail preflight without mutating host state
        Path emptyCmo3 = tempDir.resolve("empty.cmo3");
        Files.write(emptyCmo3, new byte[0]);
        Path truncatedCmo3 = tempDir.resolve("truncated.cmo3");
        Files.write(truncatedCmo3, new byte[] {'C', 'A', 'F', 'F', 0, 1});
        Path wrongMagicCmo3 = tempDir.resolve("corrupt.cmo3");
        Files.write(wrongMagicCmo3, new byte[64]);

        for (Path invalid : List.of(emptyCmo3, truncatedCmo3, wrongMagicCmo3)) {
            assertEquals(
                    EditorCommandResult.Status.FAILED,
                    ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, invalid))
                            .status(),
                    invalid.getFileName().toString());
            assertEquals(
                    EditorCommandResult.Status.FAILED,
                    ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, invalid))
                            .status(),
                    invalid.getFileName().toString());
        }
        assertSame(originalRef, host.track.resourceRef());
        assertEquals(initialCmo3.toFile(), host.fileResource.srcFile);
        assertEquals(0, host.fileResource.reloadWithContextCount);
        assertEquals(0, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());

        // Host resetModel failure returns FAILED (no leaked exception) and rolls back newly added rootGroup entry
        Path validCmo3 = tempDir.resolve("boom.cmo3");
        writeValidCmo3(validCmo3);
        host.track.failNextResetModel = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, validCmo3))
                        .status());
        assertSame(originalRef, host.track.resourceRef());
        assertEquals(0, host.sceneDoc.animation.resourceManager.rootGroup.entries.size());
        assertEquals(0, host.sceneDoc.animation.resourceManager.rootGroup.children.size());
    }

    @Test
    void replaceModelAndResourceReturnUnavailableWhenVerifiedMemberResolutionFails() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        Path validCmo3 = tempDir.resolve("resolution-fail.cmo3");
        writeValidCmo3(validCmo3);

        List<StaticSelector> brokenSelectors = new ArrayList<>();
        for (StaticSelector selector : FakeHost.mocSelectors("5.3.05")) {
            if ("cubism.editor-model.resource-reload-context.create".equals(selector.alias())) {
                brokenSelectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.resource-reload-context.create",
                        FakeHost.FakeReloadContextCompanion.class,
                        "nonexistentCreateMethod",
                        "()" + EditorTestFixtures.type(FakeHost.FakeReloadContext.class)));
            } else {
                brokenSelectors.add(selector);
            }
        }
        VerifiedMemberResolver brokenModelResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                brokenSelectors,
                FakeHost.class.getClassLoader());
        VerifiedTypedEditorCommandOperations ops = new VerifiedTypedEditorCommandOperations(
                host.fileResolver("5.3.05"),
                brokenModelResolver,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                null,
                host.authoringWriter,
                host.templateApplier,
                host.templateExporter);

        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, validCmo3))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, validCmo3))
                        .status());
    }

    @Test
    void replaceModelAndResourceRejectNestedAmbientAuthoringTransactionAsInvalidState() throws Exception {
        FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        Path validCmo3 = tempDir.resolve("ambient-tx.cmo3");
        writeValidCmo3(validCmo3);

        EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new EditorAuthoringTransactionCoordinator.Host() {
                    @Override
                    public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
                        return true;
                    }

                    @Override
                    public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
                        return new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 1L, 0L, 0, List.of(), false, false);
                    }

                    @Override
                    public Object beginEdit(
                            final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
                        return new Object();
                    }

                    @Override
                    public void endEdit(
                            final EditorAuthoringTransactionCoordinator.Binding binding,
                            final Object edit,
                            final boolean abort) {}

                    @Override
                    public void undoEditGroup(
                            final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {}

                    @Override
                    public void refresh(
                            final EditorAuthoringTransactionCoordinator.Binding binding,
                            final Set<EditorRefreshRequirement> requirements) {}

                    @Override
                    public Optional<String> committedHistoryEntryId(
                            final EditorAuthoringTransactionCoordinator.Binding binding,
                            final HistorySnapshot before,
                            final HistorySnapshot after,
                            final String transactionId,
                            final String label) {
                        return Optional.empty();
                    }

                    @Override
                    public String diagnosticId(final String code, final Throwable failure) {
                        return code;
                    }
                });
        host.authoringWriter.coordinator = coordinator;
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Object originalRef = host.track.resourceRef();

        SwingUtilities.invokeAndWait(() -> {
            EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                    "test.plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
            AuthoringTransactionResult<Void> txResult =
                    coordinator.execute(binding, new AuthoringTransactionOptions("outer"), () -> {
                        assertEquals(
                                EditorCommandResult.Status.INVALID_STATE,
                                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, validCmo3))
                                        .status());
                        assertEquals(
                                EditorCommandResult.Status.INVALID_STATE,
                                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, validCmo3))
                                        .status());
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, txResult.outcome());
        });

        assertSame(originalRef, host.track.resourceRef());
        assertEquals(0, host.undoStack.size());
        assertEquals(0, host.fileResource.reloadWithContextCount);
    }

    @Test
    void replaceModelCommandsPublishFourPhaseLifecycleAndMapVetoToRejected(@TempDir final Path tempDir)
            throws Exception {
        final Path validCmo3 = tempDir.resolve("replacement.cmo3");
        writeValidCmo3(validCmo3);
        final FakeHost host = new FakeHost();
        host.app.viewContext = host.sceneView;
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final AnimationResourceLifecycleEvents lifecycleEvents = new AnimationResourceLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("replace.model.lifecycle.test");
        final java.util.concurrent.atomic.AtomicBoolean shouldVeto =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), AnimationResourceLifecycleEvent.BeforeVeto.class, event -> {
            phases.add(
                    "BeforeVeto:" + event.operation() + ":" + event.targetName().orElse(""));
            if (shouldVeto.get()) {
                event.cancel("model replacement blocked");
            }
        });
        broker.subscribe(
                owner.key(),
                AnimationResourceLifecycleEvent.Before.class,
                event -> phases.add("Before:" + event.operation()));
        broker.subscribe(
                owner.key(), AnimationResourceLifecycleEvent.On.class, event -> phases.add("On:" + event.operation()));
        broker.subscribe(
                owner.key(),
                AnimationResourceLifecycleEvent.After.class,
                event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
        owner.activate();

        final VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", lifecycleEvents);

        // 1. Admitted REPLACE_MODEL
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, validCmo3))
                        .status());
        assertEquals(
                List.of(
                        "BeforeVeto:REPLACE_MODEL:replacement.cmo3",
                        "Before:REPLACE_MODEL",
                        "On:REPLACE_MODEL",
                        "After:REPLACE_MODEL:true"),
                phases);

        // 2. Admitted REPLACE_MODEL_RESOURCE
        phases.clear();
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, validCmo3))
                        .status());
        assertEquals(
                List.of(
                        "BeforeVeto:REPLACE_MODEL_RESOURCE:replacement.cmo3",
                        "Before:REPLACE_MODEL_RESOURCE",
                        "On:REPLACE_MODEL_RESOURCE",
                        "After:REPLACE_MODEL_RESOURCE:true"),
                phases);

        // 3. Vetoed REPLACE_MODEL -> REJECTED with zero host mutations / Undo entries
        shouldVeto.set(true);
        final int undoBeforeVeto = host.undoStack.size();
        final Object refBeforeVeto = host.track.resourceRef();
        phases.clear();
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, validCmo3))
                        .status());
        assertEquals(List.of("BeforeVeto:REPLACE_MODEL:replacement.cmo3"), phases);
        assertSame(refBeforeVeto, host.track.resourceRef());
        assertEquals(undoBeforeVeto, host.undoStack.size());

        // 4. Vetoed REPLACE_MODEL_RESOURCE -> REJECTED with zero host mutations / Undo entries
        phases.clear();
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, validCmo3))
                        .status());
        assertEquals(List.of("BeforeVeto:REPLACE_MODEL_RESOURCE:replacement.cmo3"), phases);
        assertEquals(undoBeforeVeto, host.undoStack.size());
    }

    private static void writeValidCmo3(final Path path) throws IOException {
        final byte[] caff = new byte[64];
        caff[0] = 'C';
        caff[1] = 'A';
        caff[2] = 'F';
        caff[3] = 'F';
        Files.write(path, caff);
    }

    static final class FakeHost {
        final FakeObject object = new FakeObject("ArtMesh1", "Face");
        final FakeObject object2 = new FakeObject("ArtMesh2", "Body");
        final FakeParam param = new FakeParam("ParamAngleX", "Angle X", -30f, 0f, 30f, false, "Head X");
        final FakeParam param2 = new FakeParam("ParamAngleY", "Angle Y", -30f, 0f, 30f, false, "Head Y");
        final FakeModelSource modelSource = new FakeModelSource(List.of(object, object2), List.of(param, param2));
        final FakeModelingDoc modelingDoc = new FakeModelingDoc(modelSource);
        final FakeModelingView modelingView = new FakeModelingView(modelingDoc);
        final FakeFileResource fileResource = new FakeFileResource();
        final FakeFileResource fileResource2 = new FakeFileResource();
        final FakeModelTrack track = new FakeModelTrack(fileResource, "guid-1", "FirstModel");
        final FakeModelTrack track2 = new FakeModelTrack(fileResource2, "guid-2", "SecondModel");
        final FakeSceneDoc sceneDoc = new FakeSceneDoc(List.of(track, track2));
        final FakeSceneViewContext sceneView = new FakeSceneViewContext(sceneDoc);
        final FakeApp app = new FakeApp(modelingView);
        final TestAuthoringWriter authoringWriter = new TestAuthoringWriter();
        final List<FakeLambdaUndo> undoStack = new ArrayList<>();
        final List<File> appliedTemplates = new ArrayList<>();
        Consumer<File> templateApplier = appliedTemplates::add;
        final List<NativeModelTemplateBridge.ExportTarget> exportedTemplates = new ArrayList<>();
        Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter = target -> {
            exportedTemplates.add(target);
            try {
                Files.writeString(target.modelFile(), "cmo3-template-payload");
                if (target.bundleScoped()) {
                    Files.writeString(target.thumbnailFile(), "png-thumbnail");
                    Files.writeString(
                            target.metadataFile(),
                            "{\"Name\":\"" + target.templateName() + "\",\"BaseModel\":\""
                                    + target.modelFile().getFileName() + "\"}");
                }
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        };

        boolean includeFileResolverSelectors = true;

        VerifiedTypedEditorCommandOperations ops(final String version) {
            return ops(version, null);
        }

        VerifiedTypedEditorCommandOperations ops(
                final String version, final AnimationResourceLifecycleEvents lifecycleEvents) {
            return new VerifiedTypedEditorCommandOperations(
                    fileResolver(version),
                    fileModelResolver(version),
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    null,
                    null,
                    null,
                    null,
                    null,
                    authoringWriter,
                    templateApplier,
                    templateExporter,
                    null,
                    null,
                    null,
                    null,
                    lifecycleEvents == null ? null : () -> lifecycleEvents);
        }

        VerifiedMemberResolver fileResolver(final String version) {
            FakeApp.INSTANCE = app;
            FakeTimelineHelper.INSTANCE.activeSceneDoc = sceneDoc;
            return TestVerifiedResolvers.create(
                    version,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    fileSelectors(version, includeFileResolverSelectors),
                    FakeHost.class.getClassLoader());
        }

        VerifiedMemberResolver fileModelResolver(final String version) {
            FakeGroupUndo.sink = undoStack;
            return TestVerifiedResolvers.create(
                    version,
                    EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorMocExportSelectorContract.CAPABILITY_ID,
                            EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                    mocSelectors(version),
                    FakeHost.class.getClassLoader());
        }

        void undoLast() {
            undoStack.get(undoStack.size() - 1).undo();
        }

        void redoLast() {
            undoStack.get(undoStack.size() - 1).redo();
        }

        VerifiedEditorFileCommandOperations fileOps(
                final String version, final VerifiedEditorFileCommandOperations.MotionImportIo motionImportIo) {
            return new VerifiedEditorFileCommandOperations(
                    fileResolver(version),
                    fileModelResolver(version),
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    authoringWriter,
                    templateApplier,
                    templateExporter,
                    motionImportIo);
        }

        private static List<StaticSelector> fileSelectors(
                final String version, final boolean includeFileResolverSelectors) {
            List<StaticSelector> s = new ArrayList<>();
            s.add(StaticSelector.staticMethod(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    EditorTestFixtures.internal(FakeApp.class),
                    "instance",
                    "()" + EditorTestFixtures.type(FakeApp.class),
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    FakeApp.class,
                    "currentViewContext",
                    "()Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                    EditorTestFixtures.internal(FakeModelingView.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                    FakeModelingView.class,
                    "doc",
                    "()" + EditorTestFixtures.type(FakeModelingDoc.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                    FakeModelingDoc.class,
                    "modelSource",
                    "()" + EditorTestFixtures.type(FakeModelSource.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_OPEN_MODEL,
                    FakeApp.class,
                    "openModel",
                    "(Ljava/io/File;Z)V"));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_VIEW,
                    EditorTestFixtures.internal(FakeSceneViewContext.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_DOC,
                    FakeSceneViewContext.class,
                    "getDoc",
                    "()" + EditorTestFixtures.type(FakeSceneDoc.class)));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                    EditorTestFixtures.internal(FakeSceneDoc.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT,
                    FakeSceneDoc.class,
                    "content",
                    "()Ljava/lang/Object;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_OBJECTS,
                    FakeModelSource.class,
                    "allObjects",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_PARAMETERS,
                    FakeModelSource.class,
                    "allParameters",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_UPDATE_PARAM_INSTANCE,
                    FakeModelSource.class,
                    "updateParamInstance",
                    "(Z)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_ID,
                    FakeObject.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_NAME,
                    FakeObject.class,
                    "getLocalName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_SET_NAME,
                    FakeObject.class,
                    "setLocalName",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_ID,
                    FakeParam.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_NAME,
                    FakeParam.class,
                    "getName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_NAME,
                    FakeParam.class,
                    "setName",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_MIN, FakeParam.class, "getMinValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_MIN, FakeParam.class, "setMinValue", "(F)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_DEFAULT, FakeParam.class, "getDefaultValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_DEFAULT, FakeParam.class, "setDefaultValue", "(F)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_MAX, FakeParam.class, "getMaxValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_MAX, FakeParam.class, "setMaxValue", "(F)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_IS_REPEAT, FakeParam.class, "isRepeat", "()Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_REPEAT, FakeParam.class, "setRepeat", "(Z)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_DESCRIPTION,
                    FakeParam.class,
                    "getDescription",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_DESCRIPTION,
                    FakeParam.class,
                    "setDescription",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PHYSICS_SETTINGS_SET,
                    FakeModelSource.class,
                    "physicsSet",
                    "()" + EditorTestFixtures.type(FakePhysicsSet.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PHYSICS_VERIFIED_SET,
                    FakePhysicsSet.class,
                    "verified",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Z)Ljava/lang/Object;"));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.PHYSICS_EXPORTER_CREATE,
                    EditorTestFixtures.internal(FakePhysicsExporter.class),
                    "()V",
                    1));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PHYSICS_EXPORT_JSON,
                    FakePhysicsExporter.class,
                    "export",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Ljava/lang/Object;)Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                    FakeSceneDoc.class,
                    "animation",
                    "()" + EditorTestFixtures.type(FakeAnimation.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CURRENT_SCENE,
                    FakeAnimation.class,
                    "currentScene",
                    "()" + EditorTestFixtures.type(FakeSceneSource.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_ALL_TRACKS,
                    FakeSceneSource.class,
                    "allTracks",
                    "()Ljava/util/List;"));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.TRACK_LIVE2D_MODEL,
                    EditorTestFixtures.internal(FakeModelTrack.class)));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.TRACK_MOTION_EXPORTABLE,
                    EditorTestFixtures.internal(FakeMotionExportableTrack.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.TRACK_RESET_MODEL,
                    FakeModelTrack.class,
                    "resetModel",
                    "(Ljava/lang/Object;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.TRACK_RESOURCE_REF,
                    FakeModelTrack.class,
                    "resourceRef",
                    "()Ljava/lang/Object;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_RESOURCE_MANAGER,
                    FakeAnimation.class,
                    "resourceManager",
                    "()" + EditorTestFixtures.type(FakeResourceManager.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_MANAGER_GET_RESOURCE_FOR,
                    FakeResourceManager.class,
                    "getResourceFor",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_MANAGER_ROOT_GROUP,
                    FakeResourceManager.class,
                    "rootGroup",
                    "()" + EditorTestFixtures.type(FakeResourceGroup.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .RESOURCE_MANAGER_REF_LIST,
                    FakeResourceManager.class,
                    "getResourceRefList",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.RESOURCE_DATA_REF,
                    FakeResourceData.class,
                    "getResourceRef",
                    "()Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.RESOURCE_LINKED_SOUND,
                    EditorTestFixtures.internal(FakeLinkedSound.class)));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.RESOURCE_LINKED_SOUND_CREATE,
                    EditorTestFixtures.internal(FakeLinkedSound.class),
                    "(Ljava/io/File;)V",
                    1));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_GROUP_ADD,
                    FakeResourceGroup.class,
                    "add",
                    "(Ljava/lang/Object;I)V"));
            s.add(EditorTestFixtures.method(
                    AnimationDeserializeContextSupport.RESOURCE_GROUP_ADD_ENTRY,
                    FakeResourceGroup.class,
                    "addEntry",
                    "(" + EditorTestFixtures.type(FakeResourceData.class) + "I)V"));
            s.add(EditorTestFixtures.method(
                    AnimationDeserializeContextSupport.RESOURCE_GROUP_CHILDREN,
                    FakeResourceGroup.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .RESOURCE_GROUP_REMOVE,
                    FakeResourceGroup.class,
                    "removeEntry",
                    "(" + EditorTestFixtures.type(FakeResourceData.class) + ")V"));
            if (includeFileResolverSelectors) {
                s.add(StaticSelector.constructor(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_CREATE,
                        EditorTestFixtures.internal(FakeFileResolver.class),
                        "()V",
                        1));
                s.add(StaticSelector.field(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_COMPANION,
                        EditorTestFixtures.internal(FakeFileResolver.class),
                        "COMPANION",
                        EditorTestFixtures.type(FakeFileResolver.Companion.class),
                        25));
                s.add(EditorTestFixtures.method(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_KEY,
                        FakeFileResolver.Companion.class,
                        "key",
                        "()Ljava/lang/String;"));
                s.add(EditorTestFixtures.method(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_SAVED_FILE,
                        FakeFileResolver.class,
                        "setSavedFile",
                        "(Ljava/io/File;)V"));
                s.add(EditorTestFixtures.method(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_CURRENT_FILE,
                        FakeFileResolver.class,
                        "setCurrentFile",
                        "(Ljava/io/File;)V"));
                s.add(EditorTestFixtures.method(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_SKIP_ALL,
                        FakeFileResolver.class,
                        "setSkipAll",
                        "(Z)V"));
                s.add(EditorTestFixtures.method(
                        AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_INTERACTIVE,
                        FakeFileResolver.class,
                        "setInteractive",
                        "(Z)V"));
                s.add(EditorTestFixtures.method(
                        AnimationDeserializeContextSupport.ANIMATION_SETUP, FakeAnimation.class, "setup", "()V"));
            }
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_CONSTANTS_INSTANCE,
                    EditorTestFixtures.internal(FakeConstants.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeConstants.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_FORMAT_VERSION,
                    FakeConstants.class,
                    "formatVersion",
                    "()I"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                    EditorTestFixtures.internal(FakeSerializeDef.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeSerializeDef.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY,
                    FakeSerializeDef.class,
                    "versionKey",
                    "()Ljava/lang/String;"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                    EditorTestFixtures.internal(FakeArchiveFormat.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeArchiveFormat.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                    FakeArchiveFormat.class,
                    "tagMainXml",
                    "()Ljava/lang/String;"));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_READER_CREATE,
                    EditorTestFixtures.internal(FakeArchiveReader.class),
                    "(Ljava/io/File;)V",
                    1));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                    FakeArchiveReader.class,
                    "firstByTag",
                    "(Ljava/lang/String;)[B"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_READER_CLOSE,
                    FakeArchiveReader.class,
                    "close",
                    "()V"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.SERIALIZE_INSTANCE,
                    EditorTestFixtures.internal(FakeSerializer.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeSerializer.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SERIALIZE_READ_XML,
                    FakeSerializer.class,
                    "readXml",
                    "(" + EditorTestFixtures.type(FakeXmlDoc.class) + "Ljava/util/HashMap;)Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.RESOURCE_LINKED_MODEL,
                    EditorTestFixtures.internal(FakeLinkedModel.class)));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.RESOURCE_LINKED_MODEL_CREATE,
                    EditorTestFixtures.internal(FakeLinkedModel.class),
                    "(Ljava/io/File;)V",
                    1));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.RESOURCE_FILE_BASE,
                    EditorTestFixtures.internal(FakeFileResource.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .RESOURCE_GET_SRC_FILE,
                    FakeFileResource.class,
                    "getSrcFile",
                    "()Ljava/io/File;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_SET_SRC_FILE,
                    FakeFileResource.class,
                    "setSrcFile",
                    "(Ljava/io/File;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_FIRE_RELOAD,
                    FakeFileResource.class,
                    "fireReloadEvent",
                    "()V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_REF_RELOAD,
                    FakeFileResource.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_LINKED_MODEL_RELOAD,
                    FakeLinkedModel.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.RESOURCE_RELOAD_CONTEXT_COMPANION,
                    EditorTestFixtures.internal(FakeReloadContextCompanion.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeReloadContextCompanion.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_RELOAD_CONTEXT_CREATE,
                    FakeReloadContextCompanion.class,
                    "create",
                    "()" + EditorTestFixtures.type(FakeReloadContext.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_MANAGER_UPDATE_MAP,
                    FakeResourceManager.class,
                    "updateMap",
                    "()V"));
            if (version.compareTo("5.2.00") >= 0) {
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.SCENE_RESET_ALL_VIEW_CONTEXT,
                        FakeSceneDoc.class,
                        "resetAllViewContext",
                        "()V"));
            }
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_SOURCE_SCENE_NAME,
                    FakeSceneSource.class,
                    "getSceneName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_SOURCE_GUID,
                    FakeSceneSource.class,
                    "getGuid",
                    "()" + EditorTestFixtures.type(FakeGuid.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_SOURCE_TAG,
                    FakeSceneSource.class,
                    "getTag",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_SOURCE_SET_TAG,
                    FakeSceneSource.class,
                    "setTag",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_GUID_VALUE,
                    FakeGuid.class,
                    "value",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_DOC_EDIT_MODE,
                    FakeSceneDoc.class,
                    "editMode",
                    "()" + EditorTestFixtures.type(FakeEditMode.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_EDIT_MODE_IS_EDITING,
                    FakeEditMode.class,
                    "isEditing",
                    "()Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_EDIT_MODE_BEGIN_EDIT,
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeGroupUndo.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_EDIT_MODE_END_EDIT,
                    FakeEditMode.class,
                    "end",
                    "(ZLjava/lang/Object;)Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_GROUP_UNDO_ADD_EDIT,
                    FakeGroupUndo.class,
                    "add",
                    "(" + EditorTestFixtures.type(FakeUndo.class) + "Z)Z"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.FILE_UNDO_FACTORY_INSTANCE,
                    EditorTestFixtures.internal(FakeAnimationUndoFactory.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeAnimationUndoFactory.class),
                    25));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_UNDO_FACTORY_CREATE,
                    FakeAnimationUndoFactory.class,
                    "create",
                    "(Ljava/lang/String;Z"
                            + EditorTestFixtures.type(FakeFunction0.class)
                            + EditorTestFixtures.type(FakeFunction0.class)
                            + EditorTestFixtures.type(FakeAction.class)
                            + ")"
                            + EditorTestFixtures.type(FakeSimpleAnimationUndo.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CONTENT_ADD_SCENE,
                    FakeAnimationContent.class,
                    "addScene",
                    "(" + EditorTestFixtures.type(FakeSceneSource.class) + "Z)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CONTENT_SCENE_DOCS,
                    FakeAnimationContent.class,
                    "getSceneDocs",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CONTENT_DELETE_SCENE,
                    FakeAnimationContent.class,
                    "deleteScene",
                    "(" + EditorTestFixtures.type(FakeSceneDoc.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CONTENT_COMPLETE_PACK,
                    FakeAnimationContent.class,
                    "completePack",
                    "()" + EditorTestFixtures.type(FakeCompletePack.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.COMPLETE_PACK_UPDATE_MANAGER,
                    FakeCompletePack.class,
                    "updateManager",
                    "()" + EditorTestFixtures.type(FakeUpdateManager.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.UPDATE_MANAGER_UPDATE_SCENE,
                    FakeUpdateManager.class,
                    "updateScene",
                    "(" + EditorTestFixtures.type(FakeAnimationContent.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CONTENT_UPDATE_LAST_MODIFIED,
                    FakeAnimationContent.class,
                    "updateLastModifiedTimeOfAllDocs",
                    "()V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_SCENE_WIDTH, FakeSceneDoc.class, "width", "()I"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_SCENE_HEIGHT, FakeSceneDoc.class, "height", "()I"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_SOUND_TRACK_START_FRAME,
                    FakeSoundTrack.class,
                    "getStartFrame",
                    "()I"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_TRACK_START, FakeSoundTrack.class, "getStart", "()I"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MEDIA_TRACK_DURATION,
                    FakeSoundTrack.class,
                    "getDuration",
                    "()I"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOVIE_INFO_FPS, FakeMovieInfo.class, "fps", "()D"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MOVIE_INFO_SET_DURATION,
                    FakeMovieInfo.class,
                    "setDuration",
                    "(I)V"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MOVIE_INFO_SET_WORKSPACE_END,
                    FakeMovieInfo.class,
                    "setWorkspaceEnd",
                    "(I)V"));
            s.add(StaticSelector.constructor(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .SCENE_SOURCE_CREATE,
                    EditorTestFixtures.internal(FakeSceneSource.class),
                    "(" + EditorTestFixtures.type(FakeAnimation.class) + "Ljava/lang/String;)V",
                    1));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .SCENE_SOURCE_ROOT_TRACK,
                    FakeSceneSource.class,
                    "getRootTrack",
                    "()" + EditorTestFixtures.type(FakeRootTrack.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .SCENE_SOURCE_CANVAS,
                    FakeSceneSource.class,
                    "getCanvas",
                    "()" + EditorTestFixtures.type(FakeImageCanvas.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .IMAGE_CANVAS_SET_PIXEL_WIDTH,
                    FakeImageCanvas.class,
                    "setPixelWidth",
                    "(I)V"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .IMAGE_CANVAS_SET_PIXEL_HEIGHT,
                    FakeImageCanvas.class,
                    "setPixelHeight",
                    "(I)V"));
            s.add(StaticSelector.field(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_LIVE2D_MODEL_COMPANION,
                    EditorTestFixtures.internal(FakeModelTrackCompanion.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeModelTrackCompanion.class),
                    25));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_LIVE2D_MODEL_CREATE,
                    FakeModelTrackCompanion.class,
                    "create",
                    "(" + EditorTestFixtures.type(FakeSceneSource.class) + "Ljava/io/File;)"
                            + EditorTestFixtures.type(FakeModelTrack.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_GROUP_ADD_CHILD,
                    FakeRootTrack.class,
                    "addChild",
                    "(Ljava/lang/Object;IZ)V"));
            s.add(StaticSelector.constructor(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_SOUND_CREATE,
                    EditorTestFixtures.internal(FakeSoundTrack.class),
                    "("
                            + EditorTestFixtures.type(FakeSceneSource.class)
                            + "Ljava/lang/String;"
                            + EditorTestFixtures.type(FakeLinkedSound.class)
                            + EditorTestFixtures.type(FakeMovieInfo.class)
                            + EditorTestFixtures.type(FakeVector2.class)
                            + ")V",
                    1));
            s.add(StaticSelector.constructor(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.VECTOR2_CREATE,
                    EditorTestFixtures.internal(FakeVector2.class),
                    "(FF)V",
                    1));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_SET_DURATION,
                    FakeModelTrack.class,
                    "setDuration",
                    "(I)V"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.TRACK_END,
                    FakeSoundTrack.class,
                    "getEnd",
                    "()I"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_VISUAL_EFFECT,
                    FakeModelTrack.class,
                    "visualEffect",
                    "()" + EditorTestFixtures.type(FakeVisualEffect.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .VISUAL_EFFECT_ATTR_XY,
                    FakeVisualEffect.class,
                    "attrXY",
                    "()" + EditorTestFixtures.type(FakeAttrPt.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .VISUAL_EFFECT_ATTR_ANCHOR_XY,
                    FakeVisualEffect.class,
                    "attrAnchorXY",
                    "()" + EditorTestFixtures.type(FakeAttrPt.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .VISUAL_EFFECT_ATTR_SCALE_X,
                    FakeVisualEffect.class,
                    "attrScaleX",
                    "()" + EditorTestFixtures.type(FakeAttrF.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .VISUAL_EFFECT_ATTR_SCALE_Y,
                    FakeVisualEffect.class,
                    "attrScaleY",
                    "()" + EditorTestFixtures.type(FakeAttrF.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.ATTR_PT_GET_POINT,
                    FakeAttrPt.class,
                    "getPoint",
                    "(I)" + EditorTestFixtures.type(FakeVector2.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .ATTR_PT_SET_VALUE_AUTO,
                    FakeAttrPt.class,
                    "setValueAuto",
                    "(I" + EditorTestFixtures.type(FakeVector2.class) + ")V"));
            s.add(StaticSelector.classSelector(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.ATTR_F_CLASS,
                    EditorTestFixtures.internal(FakeAttrF.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .ATTR_F_GET_VALUE_DATA,
                    FakeAttrF.class,
                    "getValueData",
                    "()" + EditorTestFixtures.type(FakeMutableSequence.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .ATTR_F_GET_DOUBLE_VALUE,
                    FakeAttrF.class,
                    "getDoubleValue",
                    "(I)D"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .VALUE_SEQUENCE_SET_BASE_VALUE,
                    FakeMutableSequence.class,
                    "setBaseValue",
                    "(D)V"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_LIVE2D_MODEL_MODEL,
                    FakeModelTrack.class,
                    "getModel",
                    "()" + EditorTestFixtures.type(FakeModel.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.MODEL_MODEL_INFO,
                    FakeModel.class,
                    "getModelInfo",
                    "()" + EditorTestFixtures.type(FakeModelInfo.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MODEL_INFO_EFFECT_PARAMETER_GROUPS,
                    FakeModelInfo.class,
                    "getEffectParameterGroups",
                    "()" + EditorTestFixtures.type(FakeEffectParameterGroups.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .EFFECT_PARAMETER_GROUPS_GET,
                    FakeEffectParameterGroups.class,
                    "get",
                    "(" + EditorTestFixtures.type(FakeEffectParameterType.class) + ")Ljava/util/List;"));
            s.add(StaticSelector.field(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .EFFECT_PARAMETER_TYPE_LIPSYNC,
                    EditorTestFixtures.internal(FakeEffectParameterType.class),
                    "LIPSYNC",
                    EditorTestFixtures.type(FakeEffectParameterType.class),
                    25));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .TRACK_LIVE2D_MODEL_LIPSYNC_EFFECT,
                    FakeModelTrack.class,
                    "getLipSyncEffect",
                    "()" + EditorTestFixtures.type(FakeLipSyncEffect.class)));
            s.add(StaticSelector.field(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .LIPSYNC_EFFECT_COMPANION,
                    EditorTestFixtures.internal(FakeLipSyncEffectCompanion.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeLipSyncEffectCompanion.class),
                    25));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .LIPSYNC_EFFECT_ATTR_SOUND_LEVEL,
                    FakeLipSyncEffectCompanion.class,
                    "attrSoundLevelId",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor.EFFECT_GET_ATTR,
                    FakeLipSyncEffect.class,
                    "getAttr",
                    "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeAttrF.class)));
            s.add(StaticSelector.classSelector(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MUTABLE_SEQUENCE_CLASS,
                    EditorTestFixtures.internal(FakeMutableSequence.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO,
                    FakeMutableSequence.class,
                    "removeDoubleValueAuto",
                    "(I)V"));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO,
                    FakeMutableSequence.class,
                    "setDoubleValueAuto",
                    "(ID)V"));
            s.add(StaticSelector.field(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MUTABLE_SEQUENCE_COMPANION,
                    EditorTestFixtures.internal(FakeMutableSequenceCompanion.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeMutableSequenceCompanion.class),
                    25));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MUTABLE_SEQUENCE_OPTIMIZE_CURVE,
                    FakeMutableSequenceCompanion.class,
                    "optimizeCurve",
                    "(" + EditorTestFixtures.type(FakeMutableSequence.class) + "Ljava/lang/Object;)V"));
            s.add(StaticSelector.constructor(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .NULL_PROGRESS_MONITOR_CREATE,
                    EditorTestFixtures.internal(FakeNullProgressMonitor.class),
                    "()V",
                    1));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .SOUND_TRACK_GET_SOUND_LEVEL,
                    FakeSoundTrack.class,
                    "getSoundLevel",
                    "(" + EditorTestFixtures.type(FakeNullProgressMonitor.class) + ")"
                            + EditorTestFixtures.type(FakeMovieSoundLevel.class)));
            s.add(EditorTestFixtures.method(
                    dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor
                            .MOVIE_SOUND_LEVEL_GET_LEVEL01,
                    FakeMovieSoundLevel.class,
                    "getLevel01",
                    "(D)D"));
            if (version.compareTo("5.0.03") >= 0) {
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.SERIALIZE_GET_XML_FROM_FILE,
                        FakeSerializer.class,
                        "getXmlFromSerializedFile",
                        "(Ljava/io/File;)" + EditorTestFixtures.type(FakeXmlDoc.class)));
                s.add(StaticSelector.classSelector(
                        VerifiedEditorFileCommandOperations.ANIMATION_CLASS,
                        EditorTestFixtures.internal(FakeAnimation.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.ANIMATION_SCENES,
                        FakeAnimation.class,
                        "scenes",
                        "()Ljava/util/List;"));
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.IMPORT_SCENE_INSTANCE,
                        EditorTestFixtures.internal(FakeTimelineHelper.class),
                        "INSTANCE",
                        EditorTestFixtures.type(FakeTimelineHelper.class),
                        25));
                s.add(StaticSelector.method(
                        VerifiedEditorFileCommandOperations.IMPORT_SCENE_REBIND_RESOURCES,
                        EditorTestFixtures.internal(FakeTimelineHelper.class),
                        "rebindResources",
                        "(" + EditorTestFixtures.type(FakeSceneSource.class)
                                + EditorTestFixtures.type(FakeAnimationContent.class) + ")V",
                        2));
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.COPY_PARAM_MODE_NEW_GUID,
                        EditorTestFixtures.internal(FakeCopyMode.class),
                        "NEW_GUID",
                        EditorTestFixtures.type(FakeCopyMode.class),
                        25));
                s.add(StaticSelector.constructor(
                        VerifiedEditorFileCommandOperations.COPY_PARAM_CREATE,
                        EditorTestFixtures.internal(FakeCopyParam.class),
                        "(" + EditorTestFixtures.type(FakeCopyMode.class) + "Z)V",
                        1));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.COPY_PARAM_DRIVE,
                        FakeCopyParam.class,
                        "drive",
                        "(" + EditorTestFixtures.type(FakeFunction0.class) + ")Ljava/lang/Object;"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.SCENE_SOURCE_DEEP_COPY,
                        FakeSceneSource.class,
                        "deepCopy",
                        "(" + EditorTestFixtures.type(FakeCopyParam.class) + ")"
                                + EditorTestFixtures.type(FakeSceneSource.class)));
            }
            if (version.compareTo("5.3.00") >= 0) {
                s.add(StaticSelector.staticMethod(
                        AnimationDeserializeContextSupport.ANIMATION_VERIFY_DEFAULT,
                        EditorTestFixtures.internal(FakeAnimation.class),
                        "verifyDefault",
                        "(" + EditorTestFixtures.type(FakeAnimation.class) + "ZLjava/lang/Object;ILjava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC));
                s.add(StaticSelector.constructor(
                        VerifiedEditorFileCommandOperations.MOTION_EXPORTER_CREATE,
                        EditorTestFixtures.internal(FakeV53MotionExporter.class),
                        "()V",
                        1));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_EXPORT_JSON,
                        FakeV53MotionExporter.class,
                        "export",
                        "("
                                + EditorTestFixtures.type(FakeSceneDoc.class)
                                + EditorTestFixtures.type(FakeMotionExportableTrack.class)
                                + "ZIIIIIZZZ)"
                                + EditorTestFixtures.type(FakeV53MotionResult.class)));
                s.add(StaticSelector.classSelector(
                        VerifiedEditorFileCommandOperations.MOTION_RESULT_SUCCESS,
                        EditorTestFixtures.internal(FakeV53MotionResult.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_RESULT_JSON,
                        FakeV53MotionResult.class,
                        "json",
                        "()Ljava/lang/String;"));
            } else {
                s.add(StaticSelector.constructor(
                        VerifiedEditorFileCommandOperations.MOTION_EXPORTER_CREATE,
                        EditorTestFixtures.internal(FakeLegacyMotionExporter.class),
                        "()V",
                        1));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_EXPORT_JSON,
                        FakeLegacyMotionExporter.class,
                        "export",
                        "("
                                + EditorTestFixtures.type(FakeSceneDoc.class)
                                + EditorTestFixtures.type(FakeMotionExportableTrack.class)
                                + "ZIIIIIZZZ)Ljava/lang/String;"));
            }
            if (version.compareTo("5.3.04") >= 0) {
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORTER_INSTANCE,
                        EditorTestFixtures.internal(FakeV5304MotionImporter.class),
                        "INSTANCE",
                        EditorTestFixtures.type(FakeV5304MotionImporter.class),
                        25));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORT_JSON,
                        FakeV5304MotionImporter.class,
                        "importMotion",
                        "("
                                + EditorTestFixtures.type(FakeMotionExportableTrack.class)
                                + "Ljava/io/File;Z"
                                + EditorTestFixtures.type(FakeMotionImportCallback.class)
                                + ")"
                                + EditorTestFixtures.type(FakeMotionImportResult.class)));
                s.add(StaticSelector.classSelector(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORT_CALLBACK,
                        EditorTestFixtures.internal(FakeMotionImportCallback.class)));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORT_CALLBACK_VERSION,
                        FakeMotionImportCallback.class,
                        "onVersionMismatch",
                        "(Ljava/lang/String;ILjava/lang/Object;)Z"));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORT_CALLBACK_ERROR,
                        FakeMotionImportCallback.class,
                        "onParseError",
                        "(Ljava/lang/String;)V"));
            } else if (version.compareTo("5.3.00") >= 0) {
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORTER_INSTANCE,
                        EditorTestFixtures.internal(FakeV5300MotionImporter.class),
                        "INSTANCE",
                        EditorTestFixtures.type(FakeV5300MotionImporter.class),
                        25));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORT_JSON,
                        FakeV5300MotionImporter.class,
                        "importMotion",
                        "("
                                + EditorTestFixtures.type(FakeMotionExportableTrack.class)
                                + "Ljava/io/File;Z)"
                                + EditorTestFixtures.type(FakeMotionImportResult.class)));
            } else {
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORTER_INSTANCE,
                        EditorTestFixtures.internal(FakeLegacyMotionImporter.class),
                        "INSTANCE",
                        EditorTestFixtures.type(FakeLegacyMotionImporter.class),
                        25));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.MOTION_IMPORT_JSON,
                        FakeLegacyMotionImporter.class,
                        "importMotion",
                        "("
                                + EditorTestFixtures.type(FakeMotionExportableTrack.class)
                                + "Ljava/io/File;Z)"
                                + EditorTestFixtures.type(FakeMotionImportResult.class)));
            }
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOTION_IMPORT_RESULT_DURATION,
                    FakeMotionImportResult.class,
                    "duration",
                    "()D"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOTION_IMPORT_RESULT_BEZIER_RESTRICTED,
                    FakeMotionImportResult.class,
                    "bezierRestricted",
                    "()Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_MOVIE_INFO,
                    FakeSceneSource.class,
                    "movieInfo",
                    "()" + EditorTestFixtures.type(FakeMovieInfo.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOVIE_INFO_SET_BEZIER_RESTRICTED,
                    FakeMovieInfo.class,
                    "setBezierRestricted",
                    "(Z)V"));
            return s;
        }

        private static List<StaticSelector> mocSelectors(final String version) {
            String p = "cubism.editor-model.official-export.";
            List<StaticSelector> out = new ArrayList<>();
            out.add(StaticSelector.constructor(
                    p + "exporter-create", EditorTestFixtures.internal(FakeMocExporter.class), "()V", 1));
            out.add(StaticSelector.constructor(
                    p + "settings-create", EditorTestFixtures.internal(FakeMocSettings.class), "()V", 1));
            for (String f : List.of("300", "330", "400", "420", "500", "530")) {
                out.add(StaticSelector.field(
                        p + "format-" + f,
                        EditorTestFixtures.internal(FakeFormat.class),
                        "V" + f,
                        EditorTestFixtures.type(FakeFormat.class),
                        9));
            }
            out.add(EditorTestFixtures.method(
                    p + "exporter-settings",
                    FakeMocExporter.class,
                    "settings",
                    "(" + EditorTestFixtures.type(FakeMocSettings.class) + ")V"));
            out.add(EditorTestFixtures.method(
                    p + "export",
                    FakeMocExporter.class,
                    "export",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Ljava/lang/Object;)"
                            + EditorTestFixtures.type(FakeMocResult.class)));
            out.add(EditorTestFixtures.method(
                    p + "set-format",
                    FakeMocSettings.class,
                    "format",
                    "(" + EditorTestFixtures.type(FakeFormat.class) + ")V"));
            for (String field : List.of("origin-x", "origin-y", "pixels-per-unit")) {
                out.add(EditorTestFixtures.method(p + "set-" + field, FakeMocSettings.class, "number", "(F)V"));
            }
            for (String field :
                    List.of("invisible-part", "sketch-part", "invisible-mesh", "invisible-alias", "extend-edge")) {
                out.add(EditorTestFixtures.method(p + "set-" + field, FakeMocSettings.class, "flag", "(Z)V"));
            }
            out.add(EditorTestFixtures.method(p + "moc-bytes", FakeMocResult.class, "bytes", "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    p + "texture-images", FakeMocResult.class, "images", "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.EXPORTED_MODEL_ALIAS,
                    FakeMocResult.class,
                    "exportedModel",
                    "()" + EditorTestFixtures.type(FakeMocResult.class)));
            out.add(StaticSelector.constructor(
                    EditorMocExportSelectorContract.DISPLAY_INFO_CREATE_ALIAS,
                    EditorTestFixtures.internal(FakeDisplayInfoFormatter.class),
                    "()V",
                    1));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.DISPLAY_INFO_FORMAT_ALIAS,
                    FakeDisplayInfoFormatter.class,
                    "format",
                    "(" + EditorTestFixtures.type(FakeMocResult.class) + "ZZ)Ljava/lang/String;"));
            out.add(StaticSelector.constructor(
                    EditorMocExportSelectorContract.MODEL_JSON_CREATE_ALIAS,
                    EditorTestFixtures.internal(FakeModelJsonBuilder.class),
                    "()V",
                    1));
            out.add(StaticSelector.field(
                    EditorMocExportSelectorContract.MODEL_JSON_FORMAT_V3_ALIAS,
                    EditorTestFixtures.internal(FakeModelJsonFormat.class),
                    "V3",
                    EditorTestFixtures.type(FakeModelJsonFormat.class),
                    9));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_FORMAT_ALIAS,
                    FakeModelJsonBuilder.class,
                    "setFormat",
                    "(" + EditorTestFixtures.type(FakeModelJsonFormat.class) + ")V"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_MOC_ALIAS,
                    FakeModelJsonBuilder.class,
                    "setMoc",
                    "(Ljava/lang/String;)V"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_TEXTURES_ALIAS,
                    FakeModelJsonBuilder.class,
                    "textures",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_PHYSICS_ALIAS,
                    FakeModelJsonBuilder.class,
                    "setPhysics",
                    "(Ljava/lang/String;)V"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_DISPLAY_INFO_ALIAS,
                    FakeModelJsonBuilder.class,
                    "setDisplayInfo",
                    "(Ljava/lang/String;)V"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_USER_DATA_ALIAS,
                    FakeModelJsonBuilder.class,
                    "setUserData",
                    "(Ljava/lang/String;)V"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_MOTION_SYNC_ALIAS,
                    FakeModelJsonBuilder.class,
                    "setMotionSync",
                    "(Ljava/lang/String;)V"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_JSON_FORMAT_ALIAS,
                    FakeModelJsonBuilder.class,
                    "format",
                    "(Z)Ljava/lang/String;"));
            out.add(StaticSelector.field(
                    EditorMocExportSelectorContract.EXPORT_TYPE_SDK_ALIAS,
                    EditorTestFixtures.internal(FakeExportType.class),
                    "SDK",
                    EditorTestFixtures.type(FakeExportType.class),
                    9));
            out.add(StaticSelector.field(
                    EditorMocExportSelectorContract.EXPORT_TYPE_NIZIMA_ALIAS,
                    EditorTestFixtures.internal(FakeExportType.class),
                    "NIZIMA",
                    EditorTestFixtures.type(FakeExportType.class),
                    9));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_SOURCE_DOCUMENT_ALIAS,
                    FakeModelSource.class,
                    "document",
                    "()" + EditorTestFixtures.type(FakeModelingDoc.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODELING_DOCUMENT_FILE_ALIAS,
                    FakeModelingDoc.class,
                    "file",
                    "()Ljava/io/File;"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.WRITABLE_IMAGE_CREATE_REDUCED_ALIAS,
                    FakeImage.class,
                    "createReduced",
                    "(II)" + EditorTestFixtures.type(FakeImage.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.WRITABLE_IMAGE_FLUSH_ALIAS, FakeImage.class, "flush", "()V"));
            out.add(StaticSelector.constructor(
                    EditorMocExportSelectorContract.USER_DATA_JSON_CREATE_ALIAS,
                    EditorTestFixtures.internal(FakeUserDataExporter.class),
                    "()V",
                    1));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.USER_DATA_JSON_FORMAT_ALIAS,
                    FakeUserDataExporter.class,
                    "format",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Z)Ljava/lang/String;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.motion-sync-setting-source-set",
                    FakeModelSource.class,
                    "motionSyncSet",
                    "()" + EditorTestFixtures.type(FakeMotionSyncSet.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.motion-sync-set.verified-sources-for-sdk",
                    FakeMotionSyncSet.class,
                    "verifiedSources",
                    "()Ljava/util/List;"));
            out.add(StaticSelector.field(
                    EditorMocExportSelectorContract.MOTION_SYNC_JSON_INSTANCE_ALIAS,
                    EditorTestFixtures.internal(FakeMotionSyncExporter.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeMotionSyncExporter.class),
                    9));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MOTION_SYNC_JSON_FORMAT_ALIAS,
                    FakeMotionSyncExporter.class,
                    "format",
                    "(Ljava/util/List;)Ljava/lang/String;"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.MODEL_VIEWER_SETTING_ALIAS,
                    FakeModelSource.class,
                    "viewerSetting",
                    "()" + EditorTestFixtures.type(FakeViewerSetting.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.TRACK_CURSOR_SETTINGS_ALIAS,
                    FakeViewerSetting.class,
                    "trackCursorSettings",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.TRACK_CURSOR_GUID_ALIAS,
                    FakeTrackCursorSetting.class,
                    "guid",
                    "()" + EditorTestFixtures.type(FakeGuid.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.TRACK_CURSOR_VALUE_ALIAS,
                    FakeTrackCursorSetting.class,
                    "value",
                    "()" + EditorTestFixtures.type(FakeTrackCursorValue.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.TRACK_CURSOR_WEIGHT_ALIAS,
                    FakeTrackCursorSetting.class,
                    "weight",
                    "()D"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.PARAMETER_SOURCE_SET_ALIAS,
                    FakeModelSource.class,
                    "parameterSourceSet",
                    "()" + EditorTestFixtures.type(FakeParameterSourceSet.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.PARAMETER_SOURCE_SET_GET_ALIAS,
                    FakeParameterSourceSet.class,
                    "get",
                    "(" + EditorTestFixtures.type(FakeGuid.class) + ")"
                            + EditorTestFixtures.type(FakeParameterSource.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.PARAMETER_SOURCE_ID_ALIAS,
                    FakeParameterSource.class,
                    "id",
                    "()" + EditorTestFixtures.type(FakeId.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.HIT_AREAS_ID_VALUE_ALIAS,
                    FakeId.class,
                    "value",
                    "()Ljava/lang/String;"));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.PHYSICS_SETTINGS_SET_ALIAS,
                    FakeModelSource.class,
                    "physicsSet",
                    "()" + EditorTestFixtures.type(FakePhysicsSet.class)));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.PHYSICS_VERIFIED_SET_ALIAS,
                    FakePhysicsSet.class,
                    "verified",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Z)Ljava/lang/Object;"));
            out.add(StaticSelector.constructor(
                    EditorMocExportSelectorContract.PHYSICS_JSON_CREATE_ALIAS,
                    EditorTestFixtures.internal(FakePhysicsExporter.class),
                    "()V",
                    1));
            out.add(EditorTestFixtures.method(
                    EditorMocExportSelectorContract.PHYSICS_JSON_FORMAT_ALIAS,
                    FakePhysicsExporter.class,
                    "export",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Ljava/lang/Object;)Ljava/lang/String;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.current-instance",
                    FakeModelSource.class,
                    "current",
                    "()Ljava/lang/Object;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.model-instances",
                    FakeModelSource.class,
                    "instances",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    "cubism.texture-atlas.model-source.texture-manager",
                    FakeModelSource.class,
                    "manager",
                    "()" + EditorTestFixtures.type(FakeManager.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.texture-atlas.texture-manager.atlases",
                    FakeManager.class,
                    "atlases",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.image-resource.width", FakeImage.class, "width", "()I"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.image-resource.height", FakeImage.class, "height", "()I"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.image-resource.image",
                    FakeImage.class,
                    "image",
                    "()" + EditorTestFixtures.type(FakeImage.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.writable-image.j-buffered-image",
                    FakeImage.class,
                    "raster",
                    "()Ljava/awt/image/BufferedImage;"));
            out.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.TRACK_SOURCE_GUID,
                    FakeMotionExportableTrack.class,
                    "guid",
                    "()" + EditorTestFixtures.type(FakeGuid.class)));
            out.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.GUID_VALUE, FakeGuid.class, "value", "()Ljava/lang/String;"));
            out.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.TRACK_SOURCE_NAME,
                    FakeMotionExportableTrack.class,
                    "name",
                    "()Ljava/lang/String;"));
            // EditorAnimationModelReplacementService & EditorTimelineAccessCore writeWithLambdaUndo selectors
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.resource-manager",
                    FakeAnimation.class,
                    "resourceManager",
                    "()" + EditorTestFixtures.type(FakeResourceManager.class)));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-manager.class",
                    EditorTestFixtures.internal(FakeResourceManager.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.root-group",
                    FakeResourceManager.class,
                    "rootGroup",
                    "()" + EditorTestFixtures.type(FakeResourceGroup.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.get-resource-for",
                    FakeResourceManager.class,
                    "getResourceFor",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.update-map", FakeResourceManager.class, "updateMap", "()V"));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-group.class", EditorTestFixtures.internal(FakeResourceGroup.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.children",
                    FakeResourceGroup.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.add-entry",
                    FakeResourceGroup.class,
                    "addEntry",
                    "(" + EditorTestFixtures.type(FakeResourceData.class) + "I)V"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.add-ref",
                    FakeResourceGroup.class,
                    "add",
                    "(Ljava/lang/Object;I)V"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.remove-entry",
                    FakeResourceGroup.class,
                    "removeEntry",
                    "(" + EditorTestFixtures.type(FakeResourceData.class) + ")V"));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-data.class", EditorTestFixtures.internal(FakeResourceData.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.resource-ref",
                    FakeResourceData.class,
                    "getResourceRef",
                    "()Ljava/lang/Object;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.src-file",
                    FakeFileResource.class,
                    "getSrcFile",
                    "()Ljava/io/File;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.reload",
                    FakeFileResource.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-file.class", EditorTestFixtures.internal(FakeFileResource.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-file.set-src-file",
                    FakeFileResource.class,
                    "setSrcFile",
                    "(Ljava/io/File;)V"));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-model.class",
                    EditorTestFixtures.internal(FakeLinkedModel.class)));
            out.add(StaticSelector.constructor(
                    "cubism.editor-model.resource-linked-model.create",
                    EditorTestFixtures.internal(FakeLinkedModel.class),
                    "(Ljava/io/File;)V",
                    1));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-linked-model.reload",
                    FakeLinkedModel.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            out.add(StaticSelector.field(
                    "cubism.editor-model.resource-reload-context.companion",
                    EditorTestFixtures.internal(FakeReloadContextCompanion.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeReloadContextCompanion.class),
                    25));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-reload-context.create",
                    FakeReloadContextCompanion.class,
                    "create",
                    "()" + EditorTestFixtures.type(FakeReloadContext.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.resource-ref",
                    FakeModelTrack.class,
                    "resourceRef",
                    "()Ljava/lang/Object;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.reset-model",
                    FakeModelTrack.class,
                    "resetModel",
                    "(Ljava/lang/Object;)V"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDoc.class,
                    "editMode",
                    "()" + EditorTestFixtures.type(FakeEditMode.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDoc.class,
                    "sceneCompletePack",
                    "()" + EditorTestFixtures.type(FakeSceneCompletePack.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.update-modified", FakeSceneDoc.class, "updateModified", "()V"));
            if (version.compareTo("5.2.00") >= 0) {
                out.add(EditorTestFixtures.method(
                        "cubism.editor-model.scene-document.reset-all-view-context",
                        FakeSceneDoc.class,
                        "resetAllViewContext",
                        "()V"));
            }
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeGroupUndo.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)Z"));
            out.add(StaticSelector.constructor(
                    "cubism.editor-model.lambda-undo.create",
                    EditorTestFixtures.internal(FakeLambdaUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;"
                            + EditorTestFixtures.type(FakeAction.class)
                            + EditorTestFixtures.type(FakeAction.class)
                            + "Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-action.class", EditorTestFixtures.internal(FakeAction.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add",
                    FakeGroupUndo.class,
                    "add",
                    "(" + EditorTestFixtures.type(FakeUndo.class) + "Z)Z"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add-listener",
                    FakeUndo.class,
                    "addListener",
                    "(" + EditorTestFixtures.type(FakeUndoListener.class) + ")Z"));
            out.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeSceneCompletePack.class,
                    "updateProject",
                    "()V"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    FakeSceneCompletePack.class,
                    "repaint",
                    "(Z)V"));
            return out;
        }

        public static final class FakeApp {
            static FakeApp INSTANCE;
            Object viewContext;
            File lastOpenedFile;

            FakeApp(Object viewContext) {
                this.viewContext = viewContext;
            }

            public static FakeApp instance() {
                return INSTANCE;
            }

            public Object currentViewContext() {
                return viewContext;
            }

            public void openModel(File f, boolean flag) {
                this.lastOpenedFile = f;
            }
        }

        public static final class FakeModelingView {
            final FakeModelingDoc doc;

            FakeModelingView(FakeModelingDoc doc) {
                this.doc = doc;
            }

            public FakeModelingDoc doc() {
                return doc;
            }
        }

        public static final class FakeModelingDoc {
            final FakeModelSource source;
            File sourceFile;

            FakeModelingDoc(FakeModelSource source) {
                this.source = source;
                source.document = this;
            }

            public FakeModelSource modelSource() {
                return source;
            }

            public File file() {
                return sourceFile;
            }
        }

        public static final class FakeModelSource {
            final List<Object> objects;
            final List<Object> params;
            final Object current = new Object();
            final List<Object> instances = new ArrayList<>(List.of(current));
            final FakeManager manager = new FakeManager();
            final FakePhysicsSet physicsSet = new FakePhysicsSet();
            final FakeMotionSyncSet motionSyncSet = new FakeMotionSyncSet();
            final FakeViewerSetting viewerSetting = new FakeViewerSetting();
            final FakeParameterSourceSet parameterSourceSet = new FakeParameterSourceSet();
            FakeModelingDoc document;
            List<FakeImage> exportImages = List.of(new FakeImage());
            int paramUpdateCount;

            FakeModelSource(List<Object> objects, List<Object> params) {
                this.objects = List.copyOf(objects);
                this.params = List.copyOf(params);
            }

            public FakeModelingDoc document() {
                return document;
            }

            public List<Object> allObjects() {
                return objects;
            }

            public List<Object> allParameters() {
                return params;
            }

            public void updateParamInstance(boolean flag) {
                paramUpdateCount++;
            }

            public FakePhysicsSet physicsSet() {
                return physicsSet;
            }

            public Object current() {
                return current;
            }

            public List<Object> instances() {
                return instances;
            }

            public FakeManager manager() {
                return manager;
            }

            public FakeMotionSyncSet motionSyncSet() {
                return motionSyncSet;
            }

            public FakeViewerSetting viewerSetting() {
                return viewerSetting;
            }

            public FakeParameterSourceSet parameterSourceSet() {
                return parameterSourceSet;
            }
        }

        public static final class FakeObject {
            final String id;
            String localName;
            boolean failNextRename;

            FakeObject(String id, String localName) {
                this.id = id;
                this.localName = localName;
            }

            public String getId() {
                return id;
            }

            public String getLocalName() {
                return localName;
            }

            public void setLocalName(String name) {
                if (failNextRename) {
                    failNextRename = false;
                    throw new IllegalStateException("injected rename failure");
                }
                this.localName = name;
            }
        }

        public static final class FakeParam {
            final String id;
            String name;
            float min;
            float def;
            float max;
            boolean repeat;
            String description;
            boolean failNextUpdate;

            FakeParam(String id, String name, float min, float def, float max, boolean repeat, String description) {
                this.id = id;
                this.name = name;
                this.min = min;
                this.def = def;
                this.max = max;
                this.repeat = repeat;
                this.description = description;
            }

            public String getId() {
                return id;
            }

            public String getName() {
                return name;
            }

            public void setName(String name) {
                if (failNextUpdate) {
                    failNextUpdate = false;
                    throw new IllegalStateException("injected param failure");
                }
                this.name = name;
            }

            public float getMinValue() {
                return min;
            }

            public void setMinValue(float v) {
                this.min = v;
            }

            public float getDefaultValue() {
                return def;
            }

            public void setDefaultValue(float v) {
                this.def = v;
            }

            public float getMaxValue() {
                return max;
            }

            public void setMaxValue(float v) {
                this.max = v;
            }

            public boolean isRepeat() {
                return repeat;
            }

            public void setRepeat(boolean v) {
                this.repeat = v;
            }

            public String getDescription() {
                return description;
            }

            public void setDescription(String v) {
                this.description = v;
            }
        }

        public static final class FakePhysicsSet {
            Boolean lastIgnorePhysicsFps;

            public Object verified(FakeModelSource s, boolean b) {
                this.lastIgnorePhysicsFps = b;
                return new Object();
            }
        }

        public static final class FakePhysicsExporter {
            public String export(FakeModelSource s, Object verified) {
                return "{\"Version\":3,\"Meta\":{\"PhysicsSettingCount\":1}}";
            }
        }

        public static final class FakeSceneViewContext {
            final FakeSceneDoc doc;

            FakeSceneViewContext(final FakeSceneDoc doc) {
                this.doc = doc;
            }

            public FakeSceneDoc getDoc() {
                return doc;
            }
        }

        public static final class FakeSceneDoc {
            final FakeAnimationContent content = new FakeAnimationContent();
            final FakeAnimation animation;
            final FakeEditMode editMode = new FakeEditMode();
            final FakeSceneCompletePack sceneCompletePack = new FakeSceneCompletePack();
            FakeSceneSource attachedSceneSource;
            int width = 1920;
            int height = 1080;
            int resetAllViewContextCount;
            int updateModifiedCount;

            FakeSceneDoc(List<?> tracks) {
                this.animation = new FakeAnimation(new FakeSceneSource(tracks));
            }

            public Object content() {
                return content;
            }

            public FakeAnimation animation() {
                return animation;
            }

            public FakeEditMode editMode() {
                return editMode;
            }

            public FakeSceneCompletePack sceneCompletePack() {
                return sceneCompletePack;
            }

            public int width() {
                return width;
            }

            public int height() {
                return height;
            }

            public void resetAllViewContext() {
                resetAllViewContextCount++;
            }

            public void updateModified() {
                updateModifiedCount++;
            }
        }

        public interface FakeAction {
            Object invoke(Object target);
        }

        public interface FakeUndoListener {
            void onUndo();
        }

        public static class FakeUndo {
            public boolean addListener(final FakeUndoListener listener) {
                return true;
            }

            public void undo() {}
        }

        public static final class FakeLambdaUndo extends FakeUndo {
            private final Object target;
            private final FakeAction undoAction;
            private final FakeAction redoAction;

            public FakeLambdaUndo(
                    final String label,
                    final Object target,
                    final FakeAction undoAction,
                    final FakeAction redoAction,
                    final Object ignored) {
                this.target = target;
                this.undoAction = undoAction;
                this.redoAction = redoAction;
            }

            @Override
            public void undo() {
                undoAction.invoke(target);
            }

            public void redo() {
                redoAction.invoke(target);
            }
        }

        public static final class FakeSimpleAnimationUndo extends FakeUndo {
            final String label;
            final boolean flag;
            private final FakeFunction0 redoAction;
            private final FakeFunction0 undoAction;
            private final FakeAction updatedAction;

            public FakeSimpleAnimationUndo(
                    final String label,
                    final boolean flag,
                    final FakeFunction0 redoAction,
                    final FakeFunction0 undoAction,
                    final FakeAction updatedAction) {
                this.label = label;
                this.flag = flag;
                this.redoAction = redoAction;
                this.undoAction = undoAction;
                this.updatedAction = updatedAction;
            }

            @Override
            public void undo() {
                undoAction.invoke();
                if (updatedAction != null) {
                    updatedAction.invoke(Boolean.FALSE);
                }
            }

            public void redo() {
                redoAction.invoke();
                if (updatedAction != null) {
                    updatedAction.invoke(Boolean.TRUE);
                }
            }
        }

        public static final class FakeAnimationUndoFactory {
            public static final FakeAnimationUndoFactory INSTANCE = new FakeAnimationUndoFactory();

            public FakeSimpleAnimationUndo create(
                    final String label,
                    final boolean flag,
                    final FakeFunction0 redoAction,
                    final FakeFunction0 undoAction,
                    final FakeAction updatedAction) {
                return new FakeSimpleAnimationUndo(label, flag, redoAction, undoAction, updatedAction);
            }
        }

        public static final class FakeGroupUndo extends FakeUndo {
            static List<FakeLambdaUndo> sink = new ArrayList<>();
            private final List<FakeUndo> edits = new ArrayList<>();
            boolean rejectNextAdd;

            public boolean add(final FakeUndo undo, final boolean merge) {
                if (rejectNextAdd) {
                    return false;
                }
                if (undo instanceof FakeLambdaUndo lu) {
                    sink.add(lu);
                }
                return edits.add(undo);
            }

            @Override
            public void undo() {
                for (int i = edits.size() - 1; i >= 0; i--) {
                    edits.get(i).undo();
                }
            }

            public void redo() {
                for (final FakeUndo edit : edits) {
                    if (edit instanceof FakeSimpleAnimationUndo su) {
                        su.redo();
                    } else if (edit instanceof FakeLambdaUndo lu) {
                        lu.redo();
                    }
                }
            }
        }

        public static final class FakeEditMode {
            boolean editing;
            boolean returnNullOnBegin;
            boolean rejectAddOnNextGroup;
            boolean endResult = true;
            final List<FakeGroupUndo> committedGroups = new ArrayList<>();
            int cancelCount;
            FakeGroupUndo activeGroup;

            public boolean isEditing() {
                return editing;
            }

            public FakeGroupUndo begin(final String label) {
                if (returnNullOnBegin) {
                    return null;
                }
                editing = true;
                activeGroup = new FakeGroupUndo();
                activeGroup.rejectNextAdd = rejectAddOnNextGroup;
                return activeGroup;
            }

            public boolean end(final boolean aborted, final Object ignored) {
                if (aborted) {
                    editing = false;
                    activeGroup = null;
                    cancelCount++;
                    return true;
                }
                if (!endResult) {
                    return false;
                }
                editing = false;
                if (activeGroup != null) {
                    committedGroups.add(activeGroup);
                    activeGroup = null;
                }
                return true;
            }
        }

        public static final class FakeSceneCompletePack {
            int updateProjectCount;
            int repaintCount;

            public void updateProject() {
                updateProjectCount++;
            }

            public void repaint(final boolean now) {
                repaintCount++;
            }
        }

        public static final class FakeReloadContext {}

        public static final class FakeReloadContextCompanion {
            public static final FakeReloadContextCompanion INSTANCE = new FakeReloadContextCompanion();

            public FakeReloadContext create() {
                return new FakeReloadContext();
            }
        }

        public static final class FakeResourceData {
            final Object resourceRef;

            FakeResourceData(final Object resourceRef) {
                this.resourceRef = resourceRef;
            }

            public Object getResourceRef() {
                return resourceRef;
            }
        }

        public static final class FakeAnimation {
            static int setupCalls;
            static int verifyDefaultCalls;
            final FakeSceneSource scene;
            final List<FakeSceneSource> scenes;
            final FakeResourceManager resourceManager = new FakeResourceManager();
            boolean failVerify;

            static void resetCounters() {
                setupCalls = 0;
                verifyDefaultCalls = 0;
            }

            FakeAnimation(FakeSceneSource scene) {
                this.scene = scene;
                this.scenes = scene == null ? List.of() : List.of(scene);
            }

            FakeAnimation(List<FakeSceneSource> scenes) {
                this.scene = scenes.isEmpty() ? null : scenes.get(0);
                this.scenes = List.copyOf(scenes);
            }

            public FakeSceneSource currentScene() {
                return scene;
            }

            public List<FakeSceneSource> scenes() {
                return scenes;
            }

            public FakeResourceManager resourceManager() {
                return resourceManager;
            }

            public void setup() {
                setupCalls++;
            }

            public static void verifyDefault(
                    FakeAnimation target, boolean flag, Object verifier, int mask, Object marker) {
                Objects.requireNonNull(target, "target");
                verifyDefaultCalls++;
                if (target.failVerify) {
                    throw new IllegalStateException("simulated CAnimation.verify failure");
                }
            }
        }

        public static final class FakeResourceManager {
            final FakeResourceGroup rootGroup = new FakeResourceGroup();
            int updateMapCount;

            public Object getResourceFor(Object key) {
                if (key instanceof File file) {
                    for (Object entry : rootGroup.entries) {
                        if (entry instanceof FakeLinkedSound sound && file.equals(sound.srcFile)) {
                            return sound;
                        }
                        if (entry instanceof FakeLinkedModel model && file.equals(model.srcFile)) {
                            return model;
                        }
                    }
                }
                return null;
            }

            public FakeResourceGroup rootGroup() {
                return rootGroup;
            }

            public List<FakeResourceData> getResourceRefList() {
                return rootGroup.children;
            }

            public void updateMap() {
                updateMapCount++;
            }
        }

        public static final class FakeResourceGroup {
            final List<Object> entries = new ArrayList<>();
            final List<FakeResourceData> children = new ArrayList<>();
            int lastInsertIndex;

            public void add(Object resource, int index) {
                Objects.requireNonNull(resource, "resource");
                entries.add(resource);
                if (resource instanceof FakeResourceData data) {
                    children.add(data);
                } else {
                    children.add(new FakeResourceData(resource));
                }
                lastInsertIndex = index;
            }

            public void addEntry(FakeResourceData entry, int index) {
                Objects.requireNonNull(entry, "entry");
                children.add(entry);
                entries.add(entry.resourceRef);
                lastInsertIndex = index;
            }

            public void removeEntry(FakeResourceData entry) {
                if (children.remove(entry)) {
                    entries.remove(entry.resourceRef);
                }
            }

            public List<FakeResourceData> getChildren() {
                return children;
            }
        }

        public static final class FakeLinkedSound extends FakeFileResource {
            public FakeLinkedSound(File srcFile) {
                this.srcFile = Objects.requireNonNull(srcFile, "srcFile");
            }
        }

        public static final class FakeAnimationContent {
            final List<FakeSceneSource> addedScenes = new ArrayList<>();
            final List<Boolean> addedOpenFlags = new ArrayList<>();
            final List<FakeSceneDoc> sceneDocs = new ArrayList<>();
            final List<FakeSceneDoc> deletedScenes = new ArrayList<>();
            final FakeCompletePack completePack = new FakeCompletePack();
            int lastModifiedUpdates;
            int addSceneCalls;
            int failOnAddSceneCall;
            volatile Boolean lastAddSceneOnEdt;
            volatile Boolean lastRefreshOnEdt;

            public void addScene(FakeSceneSource scene, boolean select) {
                Objects.requireNonNull(scene, "scene");
                lastAddSceneOnEdt = javax.swing.SwingUtilities.isEventDispatchThread();
                addSceneCalls++;
                if (failOnAddSceneCall > 0 && addSceneCalls == failOnAddSceneCall) {
                    throw new IllegalStateException("simulated mid-loop addScene failure");
                }
                addedScenes.add(scene);
                addedOpenFlags.add(select);
                FakeSceneDoc doc = new FakeSceneDoc(scene.tracks);
                doc.attachedSceneSource = scene;
                sceneDocs.add(doc);
            }

            public List<FakeSceneDoc> getSceneDocs() {
                return sceneDocs;
            }

            public void deleteScene(FakeSceneDoc doc) {
                Objects.requireNonNull(doc, "doc");
                deletedScenes.add(doc);
                sceneDocs.remove(doc);
                if (doc.attachedSceneSource != null) {
                    addedScenes.remove(doc.attachedSceneSource);
                }
            }

            public FakeCompletePack completePack() {
                return completePack;
            }

            public void updateLastModifiedTimeOfAllDocs() {
                lastRefreshOnEdt = javax.swing.SwingUtilities.isEventDispatchThread();
                lastModifiedUpdates++;
            }
        }

        public static final class FakeCompletePack {
            final FakeUpdateManager updateManager = new FakeUpdateManager();

            public FakeUpdateManager updateManager() {
                return updateManager;
            }
        }

        public static final class FakeUpdateManager {
            final List<FakeAnimationContent> updatedContents = new ArrayList<>();

            public void updateScene(FakeAnimationContent content) {
                Objects.requireNonNull(content, "content");
                updatedContents.add(content);
            }
        }

        public enum FakeCopyMode {
            NEW_GUID
        }

        public interface FakeFunction0 {
            Object invoke();
        }

        public static final class FakeCopyParam {
            final FakeCopyMode mode;
            final boolean keepIds;

            public FakeCopyParam(FakeCopyMode mode, boolean keepIds) {
                this.mode = Objects.requireNonNull(mode, "mode");
                this.keepIds = keepIds;
            }

            public Object drive(FakeFunction0 callback) {
                Objects.requireNonNull(callback, "callback");
                return callback.invoke();
            }
        }

        public static final class FakeXmlDoc {
            final String payload;

            FakeXmlDoc(String payload) {
                this.payload = payload;
            }
        }

        public static final class FakeSerializer {
            public static final FakeSerializer INSTANCE = new FakeSerializer();
            File lastFile;
            volatile Runnable onGetXmlFromFile;
            volatile Boolean lastGetXmlOnEdt;
            volatile Boolean lastReadXmlOnEdt;

            public FakeXmlDoc getXmlFromSerializedFile(File file) {
                Objects.requireNonNull(file, "file");
                lastFile = file;
                lastGetXmlOnEdt = javax.swing.SwingUtilities.isEventDispatchThread();
                Runnable hook = onGetXmlFromFile;
                if (hook != null) {
                    hook.run();
                }
                try {
                    String content = Files.readString(file.toPath());
                    if ("CORRUPT".equals(content)) {
                        throw new IllegalStateException("corrupt can3");
                    }
                    return new FakeXmlDoc(content);
                } catch (IOException failure) {
                    throw new IllegalStateException(failure);
                }
            }

            public Object readXml(FakeXmlDoc doc, java.util.HashMap<?, ?> options) {
                Objects.requireNonNull(doc, "doc");
                Objects.requireNonNull(options, "options");
                lastReadXmlOnEdt = javax.swing.SwingUtilities.isEventDispatchThread();
                Object resolver = options.get(FakeFileResolver.COMPANION.key());
                if (!(resolver instanceof FakeFileResolver)) {
                    throw new RuntimeException("Illegal state :_");
                }
                if ("EMPTY".equals(doc.payload)) {
                    return new FakeAnimation(List.of());
                }
                if ("VERIFY_FAIL".equals(doc.payload)) {
                    FakeAnimation anim = new FakeAnimation(List.of(new FakeSceneSource(List.of())));
                    anim.failVerify = true;
                    return anim;
                }
                if ("WITH_ALL_SIX_RESOURCES".equals(doc.payload)) {
                    FakeSceneSource scene = new FakeSceneSource(List.of(), "AllSix", "guid-all-six", "");
                    scene.linkedResources.addAll(List.of(
                            new FakeLinkedModel(new File("hero.cmo3")),
                            new FakeLinkedSound(new File("voice.wav")),
                            new FakeLinkedImage(new File("bg.png")),
                            new FakeLinkedVideo(new File("clip.mp4")),
                            new FakeLinkedGuideImages(new File("guides")),
                            new FakeLinkedMoc3(new File("char.moc3"))));
                    return new FakeAnimation(List.of(scene));
                }
                if ("TWO_SCENES".equals(doc.payload)) {
                    return new FakeAnimation(List.of(new FakeSceneSource(List.of()), new FakeSceneSource(List.of())));
                }
                if ("TWO_SCENES_FAIL_COPY_SECOND".equals(doc.payload)) {
                    FakeSceneSource failing = new FakeSceneSource(List.of());
                    failing.failDeepCopy = true;
                    return new FakeAnimation(List.of(new FakeSceneSource(List.of()), failing));
                }
                if ("TWO_SCENES_WITH_RESOURCES_FAIL_COPY_SECOND".equals(doc.payload)) {
                    FakeSceneSource first = new FakeSceneSource(List.of(), "First", "guid-1", "");
                    first.linkedResources.add(new FakeLinkedModel(new File("m1.cmo3")));
                    first.linkedResources.add(new FakeLinkedSound(new File("s1.wav")));
                    FakeSceneSource second = new FakeSceneSource(List.of(), "Second", "guid-2", "");
                    second.failDeepCopy = true;
                    return new FakeAnimation(List.of(first, second));
                }
                if ("TWO_SCENES_WITH_RESOURCES".equals(doc.payload)) {
                    FakeSceneSource first = new FakeSceneSource(List.of(), "First", "guid-1", "");
                    first.linkedResources.add(new FakeLinkedModel(new File("m1.cmo3")));
                    first.linkedResources.add(new FakeLinkedSound(new File("s1.wav")));
                    FakeSceneSource second = new FakeSceneSource(List.of(), "Second", "guid-2", "");
                    second.linkedResources.add(new FakeLinkedImage(new File("img2.png")));
                    return new FakeAnimation(List.of(first, second));
                }
                if ("THREE_NAMED_SCENES".equals(doc.payload)) {
                    return new FakeAnimation(List.of(
                            new FakeSceneSource(List.of(), "Intro", "guid-intro", ""),
                            new FakeSceneSource(List.of(), "Idle", "guid-idle", "BaseTag"),
                            new FakeSceneSource(List.of(), "Outro", "guid-outro", "   ")));
                }
                return new FakeAnimation(List.of(new FakeSceneSource(List.of())));
            }
        }

        public static final class FakeLinkedImage extends FakeFileResource {
            public FakeLinkedImage(File srcFile) {
                this.srcFile = Objects.requireNonNull(srcFile, "srcFile");
            }
        }

        public static final class FakeLinkedVideo extends FakeFileResource {
            public FakeLinkedVideo(File srcFile) {
                this.srcFile = Objects.requireNonNull(srcFile, "srcFile");
            }
        }

        public static final class FakeLinkedGuideImages extends FakeFileResource {
            public FakeLinkedGuideImages(File srcFile) {
                this.srcFile = Objects.requireNonNull(srcFile, "srcFile");
            }
        }

        public static final class FakeLinkedMoc3 extends FakeFileResource {
            public FakeLinkedMoc3(File srcFile) {
                this.srcFile = Objects.requireNonNull(srcFile, "srcFile");
            }
        }

        public static final class FakeFileResolver {
            public static final Companion COMPANION = new Companion();
            static volatile FakeFileResolver lastCreated;
            boolean skipAll;
            boolean interactive = true;
            File savedFile;
            File currentFile;

            public FakeFileResolver() {
                lastCreated = this;
            }

            static void reset() {
                lastCreated = null;
            }

            public void setSavedFile(File file) {
                this.savedFile = file;
            }

            public void setCurrentFile(File file) {
                this.currentFile = file;
            }

            public void setSkipAll(boolean value) {
                this.skipAll = value;
            }

            public void setInteractive(boolean value) {
                this.interactive = value;
            }

            public static final class Companion {
                public String key() {
                    return "FAKE_FILE_RESOLVER_KEY";
                }
            }
        }

        public static final class FakeConstants {
            public static final FakeConstants INSTANCE = new FakeConstants();

            public int formatVersion() {
                return 50000;
            }
        }

        public static final class FakeSerializeDef {
            public static final FakeSerializeDef INSTANCE = new FakeSerializeDef();

            public String versionKey() {
                return "buildVersion";
            }
        }

        public static final class FakeArchiveFormat {
            public static final FakeArchiveFormat INSTANCE = new FakeArchiveFormat();

            public String tagMainXml() {
                return "main.xml";
            }
        }

        public static final class FakeArchiveReader {
            private final File file;

            public FakeArchiveReader(File file) {
                this.file = Objects.requireNonNull(file, "file");
            }

            public byte[] firstByTag(String tag) {
                try {
                    String content = Files.readString(file.toPath());
                    if ("FUTURE_VERSION".equals(content)) {
                        return "<root buildVersion=\"999999\"/>".getBytes(StandardCharsets.UTF_8);
                    }
                    if ("MISSING_VERSION".equals(content)) {
                        return "<root/>".getBytes(StandardCharsets.UTF_8);
                    }
                    if ("UNPARSEABLE_VERSION".equals(content)) {
                        return "<root buildVersion=\"not-a-number\"/>".getBytes(StandardCharsets.UTF_8);
                    }
                    if ("CORRUPT".equals(content)) {
                        throw new IllegalStateException("corrupt archive");
                    }
                    return "<root buildVersion=\"50000\"/>".getBytes(StandardCharsets.UTF_8);
                } catch (IOException failure) {
                    throw new IllegalStateException(failure);
                }
            }

            public void close() {}
        }

        public static final class FakeSceneSource {
            final List<Object> tracks;
            final List<FakeFileResource> linkedResources = new ArrayList<>();
            final FakeMovieInfo movieInfo = new FakeMovieInfo();
            final FakeRootTrack rootTrack;
            final FakeImageCanvas canvas = new FakeImageCanvas();
            final String sceneName;
            final FakeGuid guid;
            String tag;
            boolean rebound;
            boolean failDeepCopy;

            FakeSceneSource(List<?> tracks) {
                this(tracks, "Scene1", "scene-guid-default", "");
            }

            public FakeSceneSource(FakeAnimation animation, String sceneName) {
                this(new ArrayList<>(), sceneName, "scene-guid-" + sceneName, "");
                Objects.requireNonNull(animation, "animation");
            }

            FakeSceneSource(List<?> tracks, String sceneName, String guid, String tag) {
                this.tracks = new ArrayList<>(tracks);
                this.rootTrack = new FakeRootTrack(this.tracks);
                this.sceneName = sceneName;
                this.guid = new FakeGuid(guid);
                this.tag = tag;
            }

            public List<Object> allTracks() {
                return tracks;
            }

            public FakeRootTrack getRootTrack() {
                return rootTrack;
            }

            public FakeImageCanvas getCanvas() {
                return canvas;
            }

            public FakeMovieInfo movieInfo() {
                return movieInfo;
            }

            public String getSceneName() {
                return sceneName;
            }

            public FakeGuid getGuid() {
                return guid;
            }

            public String getTag() {
                return tag;
            }

            public void setTag(String tag) {
                this.tag = tag;
            }

            public FakeSceneSource deepCopy(FakeCopyParam copyParam) {
                Objects.requireNonNull(copyParam, "copyParam");
                if (failDeepCopy) {
                    throw new IllegalStateException("simulated deepCopy failure");
                }
                FakeSceneSource copy = new FakeSceneSource(tracks, sceneName, "copy-" + guid.value, tag);
                copy.rebound = this.rebound;
                return copy;
            }
        }

        public static final class FakeRootTrack {
            final List<Object> children;

            FakeRootTrack(List<Object> backingTracks) {
                this.children = backingTracks;
            }

            public void addChild(Object track, int index, boolean notify) {
                Objects.requireNonNull(track, "track");
                if (index < 0 || index >= children.size()) {
                    children.add(track);
                } else {
                    children.add(index, track);
                }
            }
        }

        public static final class FakeImageCanvas {
            int pixelWidth;
            int pixelHeight;

            public void setPixelWidth(int width) {
                this.pixelWidth = width;
            }

            public void setPixelHeight(int height) {
                this.pixelHeight = height;
            }
        }

        public static final class FakeMovieInfo {
            boolean bezierRestricted = true;
            int setBezierRestrictedCalls;
            double fps = 30.0;
            int duration = 90;
            int workspaceEnd = 90;

            public double fps() {
                return fps;
            }

            public int duration() {
                return duration;
            }

            public void setDuration(int duration) {
                this.duration = duration;
            }

            public void setWorkspaceEnd(int workspaceEnd) {
                this.workspaceEnd = workspaceEnd;
            }

            public void setBezierRestricted(boolean restricted) {
                this.bezierRestricted = restricted;
                this.setBezierRestrictedCalls++;
            }
        }

        public static final class FakeGuid {
            final String value;

            FakeGuid(String value) {
                this.value = value;
            }

            public String value() {
                return value;
            }
        }

        public interface FakeMotionExportableTrack {
            FakeGuid guid();

            String name();
        }

        public static final class FakeMoc3Track implements FakeMotionExportableTrack {
            final FakeGuid guid;
            final String name;

            FakeMoc3Track(String guid, String name) {
                this.guid = new FakeGuid(guid);
                this.name = name;
            }

            @Override
            public FakeGuid guid() {
                return guid;
            }

            @Override
            public String name() {
                return name;
            }
        }

        public static final class FakeModelTrack implements FakeMotionExportableTrack {
            Object ref;
            final FakeGuid guid;
            final String name;
            Object lastResetRef;
            boolean failNextResetModel;
            int duration = 90;
            final FakeVisualEffect visualEffect = new FakeVisualEffect();
            final FakeModel model = new FakeModel();
            final FakeLipSyncEffect lipSyncEffect = new FakeLipSyncEffect();

            FakeModelTrack(FakeFileResource ref, String guid, String name) {
                this.ref = ref;
                this.guid = new FakeGuid(guid);
                this.name = name;
            }

            public Object resourceRef() {
                return ref;
            }

            public FakeGuid guid() {
                return guid;
            }

            public String name() {
                return name;
            }

            public void setDuration(int duration) {
                this.duration = duration;
            }

            public FakeVisualEffect visualEffect() {
                return visualEffect;
            }

            public FakeModel getModel() {
                return model;
            }

            public FakeLipSyncEffect getLipSyncEffect() {
                return lipSyncEffect;
            }

            public void resetModel(Object ref) {
                if (failNextResetModel) {
                    failNextResetModel = false;
                    throw new IllegalStateException("simulated host resetModel failure");
                }
                this.ref = ref;
                this.lastResetRef = ref;
            }
        }

        public static final class FakeVector2 {
            final float x;
            final float y;

            public FakeVector2(float x, float y) {
                this.x = x;
                this.y = y;
            }
        }

        public static final class FakeAttrPt {
            FakeVector2 value = new FakeVector2(0.0f, 0.0f);

            public FakeVector2 getPoint(int frame) {
                return value;
            }

            public void setValueAuto(int frame, FakeVector2 point) {
                this.value = Objects.requireNonNull(point, "point");
            }
        }

        public static final class FakeAttrF {
            final FakeMutableSequence sequence = new FakeMutableSequence();

            public FakeMutableSequence getValueData() {
                return sequence;
            }

            public double getDoubleValue(int frame) {
                return sequence.keyframes.getOrDefault(frame, sequence.baseValue);
            }
        }

        public static final class FakeMutableSequence {
            double baseValue = 1.0;
            final Map<Integer, Double> keyframes = new LinkedHashMap<>();
            int removedCount;
            int optimizeCount;

            public void setBaseValue(double value) {
                this.baseValue = value;
            }

            public void removeDoubleValueAuto(int frame) {
                removedCount++;
                keyframes.remove(frame);
            }

            public void setDoubleValueAuto(int frame, double value) {
                keyframes.put(frame, value);
            }
        }

        public static final class FakeMutableSequenceCompanion {
            public static final FakeMutableSequenceCompanion INSTANCE = new FakeMutableSequenceCompanion();

            public void optimizeCurve(FakeMutableSequence seq, Object progress) {
                Objects.requireNonNull(seq, "seq");
                seq.optimizeCount++;
            }
        }

        public static final class FakeVisualEffect {
            final FakeAttrPt xy = new FakeAttrPt();
            final FakeAttrPt anchorXY = new FakeAttrPt();
            final FakeAttrF scaleX = new FakeAttrF();
            final FakeAttrF scaleY = new FakeAttrF();

            public FakeAttrPt attrXY() {
                return xy;
            }

            public FakeAttrPt attrAnchorXY() {
                return anchorXY;
            }

            public FakeAttrF attrScaleX() {
                return scaleX;
            }

            public FakeAttrF attrScaleY() {
                return scaleY;
            }
        }

        public enum FakeEffectParameterType {
            LIPSYNC
        }

        public static final class FakeEffectParameterGroups {
            List<String> lipSyncParams = List.of("ParamMouthOpenY");

            public List<String> get(FakeEffectParameterType type) {
                return type == FakeEffectParameterType.LIPSYNC ? lipSyncParams : List.of();
            }
        }

        public static final class FakeModelInfo {
            final FakeEffectParameterGroups effectParameterGroups = new FakeEffectParameterGroups();

            public FakeEffectParameterGroups getEffectParameterGroups() {
                return effectParameterGroups;
            }
        }

        public static final class FakeModel {
            final FakeModelInfo modelInfo = new FakeModelInfo();

            public FakeModelInfo getModelInfo() {
                return modelInfo;
            }
        }

        public static final class FakeLipSyncEffect {
            final FakeAttrF soundLevelAttr = new FakeAttrF();

            public FakeAttrF getAttr(String attrId) {
                return "ATTR_SOUND_LEVEL".equals(attrId) ? soundLevelAttr : null;
            }
        }

        public static final class FakeLipSyncEffectCompanion {
            public static final FakeLipSyncEffectCompanion INSTANCE = new FakeLipSyncEffectCompanion();

            public String attrSoundLevelId() {
                return "ATTR_SOUND_LEVEL";
            }
        }

        public static final class FakeModelTrackCompanion {
            public static final FakeModelTrackCompanion INSTANCE = new FakeModelTrackCompanion();
            static List<String> nextLipSyncParams = List.of("ParamMouthOpenY");

            public FakeModelTrack create(FakeSceneSource scene, File modelFile) {
                Objects.requireNonNull(scene, "scene");
                Objects.requireNonNull(modelFile, "modelFile");
                FakeLinkedModel linked = new FakeLinkedModel(modelFile);
                FakeModelTrack created =
                        new FakeModelTrack(linked, "model-guid-" + scene.sceneName, modelFile.getName());
                created.model.modelInfo.effectParameterGroups.lipSyncParams = nextLipSyncParams;
                return created;
            }
        }

        public static final class FakeNullProgressMonitor {}

        public static final class FakeMovieSoundLevel {
            public double getLevel01(double sec) {
                return Math.min(1.0, Math.max(0.0, 0.25 + 0.5 * Math.sin(sec * Math.PI)));
            }
        }

        public static final class FakeSoundTrack {
            static int defaultDuration = 10;
            static File failSoundLevelForFile;
            final FakeSceneSource scene;
            final String name;
            final FakeLinkedSound soundResource;
            final FakeMovieInfo movieInfo;
            final FakeVector2 offset;
            int start = 0;
            int startFrame = 0;
            int duration = defaultDuration;
            int soundLevelCalls;

            public FakeSoundTrack(
                    FakeSceneSource scene,
                    String name,
                    FakeLinkedSound soundResource,
                    FakeMovieInfo movieInfo,
                    FakeVector2 offset) {
                this.scene = Objects.requireNonNull(scene, "scene");
                this.name = Objects.requireNonNull(name, "name");
                this.soundResource = Objects.requireNonNull(soundResource, "soundResource");
                this.movieInfo = Objects.requireNonNull(movieInfo, "movieInfo");
                this.offset = Objects.requireNonNull(offset, "offset");
            }

            public int getStart() {
                return start;
            }

            public int getEnd() {
                return start + duration;
            }

            public int getStartFrame() {
                return startFrame;
            }

            public int getDuration() {
                return duration;
            }

            public FakeMovieSoundLevel getSoundLevel(FakeNullProgressMonitor monitor) {
                Objects.requireNonNull(monitor, "monitor");
                soundLevelCalls++;
                if (failSoundLevelForFile != null && failSoundLevelForFile.equals(soundResource.srcFile)) {
                    throw new IllegalStateException("simulated getSoundLevel failure for " + soundResource.srcFile);
                }
                return new FakeMovieSoundLevel();
            }
        }

        public static final class FakeLinkedModel extends FakeFileResource {
            final File file;

            public FakeLinkedModel(File file) {
                this.file = file;
                this.srcFile = file;
            }

            @Override
            public void reload(FakeReloadContext context) {
                super.reload(context);
            }
        }

        public static class FakeFileResource {
            File srcFile = new File("model.cmo3");
            int reloadCount;
            int reloadWithContextCount;
            int fireReloadCount;

            public File getSrcFile() {
                return srcFile;
            }

            public void setSrcFile(File file) {
                this.srcFile = file;
            }

            public void reload(FakeReloadContext context) {
                Objects.requireNonNull(context, "context");
                reloadWithContextCount++;
                reloadCount++;
            }

            public void fireReloadEvent() {
                fireReloadCount++;
                reloadCount++;
            }
        }

        public interface FakeMotionImportCallback {
            boolean onVersionMismatch(String fileName, int version, Object supportedRange);

            void onParseError(String fileName);
        }

        public static final class FakeMotionImportResult {
            private final double duration;
            private final boolean bezierRestricted;

            public FakeMotionImportResult(double duration, boolean bezierRestricted) {
                this.duration = duration;
                this.bezierRestricted = bezierRestricted;
            }

            public double duration() {
                return duration;
            }

            public boolean bezierRestricted() {
                return bezierRestricted;
            }
        }

        public static final class FakeLegacyMotionImporter {
            public static final FakeLegacyMotionImporter INSTANCE = new FakeLegacyMotionImporter();
            FakeMotionExportableTrack lastTrack;
            File lastFile;
            boolean lastOverwrite;
            Boolean lastImportOnEdt;
            boolean nextBezierRestricted = true;

            public FakeMotionImportResult importMotion(FakeMotionExportableTrack track, File file, boolean overwrite) {
                this.lastTrack = track;
                this.lastFile = file;
                this.lastOverwrite = overwrite;
                this.lastImportOnEdt = SwingUtilities.isEventDispatchThread();
                return new FakeMotionImportResult(1.5d, nextBezierRestricted);
            }
        }

        public static final class FakeV5300MotionImporter {
            public static final FakeV5300MotionImporter INSTANCE = new FakeV5300MotionImporter();
            FakeMotionExportableTrack lastTrack;
            File lastFile;
            boolean lastOverwrite;
            Boolean lastImportOnEdt;
            boolean nextBezierRestricted = true;

            public FakeMotionImportResult importMotion(FakeMotionExportableTrack track, File file, boolean overwrite) {
                this.lastTrack = track;
                this.lastFile = file;
                this.lastOverwrite = overwrite;
                this.lastImportOnEdt = SwingUtilities.isEventDispatchThread();
                return new FakeMotionImportResult(1.5d, nextBezierRestricted);
            }
        }

        public static final class FakeV5304MotionImporter {
            public static final FakeV5304MotionImporter INSTANCE = new FakeV5304MotionImporter();
            FakeMotionExportableTrack lastTrack;
            File lastFile;
            boolean lastOverwrite;
            String lastReadContent;
            boolean simulateVersionMismatch;
            boolean simulateParseError;
            boolean lastVersionCallbackAllowed;
            Boolean lastImportOnEdt;
            boolean nextBezierRestricted = true;

            public FakeMotionImportResult importMotion(
                    FakeMotionExportableTrack track, File file, boolean overwrite, FakeMotionImportCallback callback) {
                this.lastTrack = track;
                this.lastFile = file;
                this.lastOverwrite = overwrite;
                this.lastImportOnEdt = SwingUtilities.isEventDispatchThread();
                try {
                    this.lastReadContent = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                } catch (IOException ignored) {
                    this.lastReadContent = null;
                }
                if (simulateParseError) {
                    callback.onParseError(file.getName());
                    return null;
                }
                if (simulateVersionMismatch) {
                    boolean allowed = callback.onVersionMismatch(file.getName(), 99, "3..3");
                    this.lastVersionCallbackAllowed = allowed;
                    if (!allowed) {
                        return null;
                    }
                }
                return new FakeMotionImportResult(1.5d, nextBezierRestricted);
            }
        }

        public enum FakeFormat {
            V300,
            V330,
            V400,
            V420,
            V500,
            V530
        }

        public static final class FakeMocSettings {
            public void format(FakeFormat f) {}

            public void number(float v) {}

            public void flag(boolean b) {}
        }

        public static final class FakeMocExporter {
            public void settings(FakeMocSettings s) {}

            public FakeMocResult export(FakeModelSource src, Object progress) {
                return new FakeMocResult(src.exportImages);
            }
        }

        public static final class FakeMocResult {
            final List<Object> bytes = new ArrayList<>();
            final List<FakeImage> images;

            FakeMocResult(final List<FakeImage> images) {
                this.images = List.copyOf(images);
                for (int i = 0; i < 64; i++) bytes.add((byte) 0);
                for (int i = 0; i < 4; i++) bytes.set(i, (byte) "MOC3".charAt(i));
            }

            public List<Object> bytes() {
                return bytes;
            }

            public List<FakeImage> images() {
                return images;
            }

            public FakeMocResult exportedModel() {
                return this;
            }
        }

        public enum FakeModelJsonFormat {
            V3
        }

        public static final class FakeDisplayInfoFormatter {
            public String format(FakeMocResult model, boolean a, boolean b) {
                return "{\"Version\":3,\"DisplayInfo\":true}";
            }
        }

        public enum FakeExportType {
            SDK,
            NIZIMA
        }

        public enum FakeTrackCursorValue {
            MouseX
        }

        public static final class FakeId {
            final String value;

            FakeId(final String value) {
                this.value = value;
            }

            public String value() {
                return value;
            }
        }

        public static final class FakeParameterSource {
            final FakeId id;

            FakeParameterSource(final String id) {
                this.id = new FakeId(id);
            }

            public FakeId id() {
                return id;
            }
        }

        public static final class FakeParameterSourceSet {
            final FakeParameterSource param = new FakeParameterSource("ParamAngleX");

            public FakeParameterSource get(final FakeGuid guid) {
                return param;
            }
        }

        public static final class FakeTrackCursorSetting {
            final FakeGuid guid = new FakeGuid("guid-param-angle-x");

            public FakeGuid guid() {
                return guid;
            }

            public FakeTrackCursorValue value() {
                return FakeTrackCursorValue.MouseX;
            }

            public double weight() {
                return 1.0d;
            }
        }

        public static final class FakeViewerSetting {
            final List<FakeTrackCursorSetting> settings = List.of(new FakeTrackCursorSetting());

            public List<FakeTrackCursorSetting> trackCursorSettings() {
                return settings;
            }
        }

        public static final class FakeUserDataExporter {
            public String format(final FakeModelSource source, final boolean pretty) {
                return "{\"Version\":3,\"Meta\":{\"UserDataCount\":1},\"UserData\":[]}";
            }
        }

        public static final class FakeMotionSyncSet {
            public List<Object> verifiedSources() {
                return List.of(new Object());
            }
        }

        public static final class FakeMotionSyncExporter {
            public static final FakeMotionSyncExporter INSTANCE = new FakeMotionSyncExporter();

            public String format(final List<?> sources) {
                return "{\"Version\":3,\"Settings\":[{\"Id\":\"Default\"}]}";
            }
        }

        public static final class FakeModelJsonBuilder {
            String moc;
            final List<String> textures = new ArrayList<>();
            String physics;
            String displayInfo;
            String userData;
            String motionSync;

            public void setFormat(FakeModelJsonFormat format) {}

            public void setMoc(String moc) {
                this.moc = moc;
            }

            public List<String> textures() {
                return textures;
            }

            public void setPhysics(String physics) {
                this.physics = physics;
            }

            public void setDisplayInfo(String displayInfo) {
                this.displayInfo = displayInfo;
            }

            public void setUserData(String userData) {
                this.userData = userData;
            }

            public void setMotionSync(String motionSync) {
                this.motionSync = motionSync;
            }

            public String format(boolean pretty) {
                Map<String, Object> refs = new LinkedHashMap<>();
                refs.put("Moc", moc);
                refs.put("Textures", List.copyOf(textures));
                if (physics != null) {
                    refs.put("Physics", physics);
                }
                if (displayInfo != null) {
                    refs.put("DisplayInfo", displayInfo);
                }
                if (userData != null) {
                    refs.put("UserData", userData);
                }
                if (motionSync != null) {
                    refs.put("MotionSync", motionSync);
                }
                Map<String, Object> root = new LinkedHashMap<>();
                root.put("Version", 3);
                root.put("FileReferences", refs);
                return dev.turboism.sdk.json.Json.stringify(root);
            }
        }

        public static final class FakeLegacyMotionExporter {
            public String export(
                    FakeSceneDoc scene,
                    FakeMotionExportableTrack track,
                    boolean a,
                    int b,
                    int c,
                    int d,
                    int e,
                    int f,
                    boolean g,
                    boolean h,
                    boolean i) {
                return "{\"Version\":3,\"Meta\":{\"Source\":\"legacy-motion\"}}";
            }
        }

        public static final class FakeV53MotionExporter {
            static FakeMotionExportableTrack lastTrack;
            static boolean lastOutputWorkArea;
            static int lastParameterExportMode;
            static int lastPartOpacityExportMode;
            static int lastModelOpacityExportMode;
            static int lastLipSyncExportMode;
            static int lastEyeBlinkExportMode;
            static boolean lastExportEvents;
            static boolean lastBakeLipSyncAndEyeBlink;
            static boolean lastApplyFrameStepping;
            static String nextExportJson;

            public FakeV53MotionResult export(
                    FakeSceneDoc scene,
                    FakeMotionExportableTrack track,
                    boolean outputWorkArea,
                    int parameterExportMode,
                    int partOpacityExportMode,
                    int modelOpacityExportMode,
                    int lipSyncExportMode,
                    int eyeBlinkExportMode,
                    boolean exportEvents,
                    boolean bakeLipSyncAndEyeBlink,
                    boolean applyFrameStepping) {
                lastTrack = track;
                lastOutputWorkArea = outputWorkArea;
                lastParameterExportMode = parameterExportMode;
                lastPartOpacityExportMode = partOpacityExportMode;
                lastModelOpacityExportMode = modelOpacityExportMode;
                lastLipSyncExportMode = lipSyncExportMode;
                lastEyeBlinkExportMode = eyeBlinkExportMode;
                lastExportEvents = exportEvents;
                lastBakeLipSyncAndEyeBlink = bakeLipSyncAndEyeBlink;
                lastApplyFrameStepping = applyFrameStepping;
                String payload = nextExportJson != null
                        ? nextExportJson
                        : "{\"Version\":3,\"Meta\":{\"Source\":\"v53-motion\"}}";
                return new FakeV53MotionResult(payload);
            }
        }

        public static final class FakeV53MotionResult {
            final String json;

            FakeV53MotionResult(String json) {
                this.json = json;
            }

            public String json() {
                return json;
            }
        }

        public static final class FakeManager {
            final List<Object> atlases = List.of(new Object());

            public List<Object> atlases() {
                return atlases;
            }
        }

        public static final class FakeImage {
            final int width;
            final int height;
            final BufferedImage raster;

            FakeImage() {
                this(1, 1);
            }

            FakeImage(final int width, final int height) {
                this.width = width;
                this.height = height;
                this.raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            }

            public int width() {
                return width;
            }

            public int height() {
                return height;
            }

            public FakeImage image() {
                return this;
            }

            public BufferedImage raster() {
                return raster;
            }

            public FakeImage createReduced(final int scale, final int mode) {
                return new FakeImage(Math.max(1, width / scale), Math.max(1, height / scale));
            }

            public void flush() {}
        }

        public static final class FakeTimelineHelper {
            public static final FakeTimelineHelper INSTANCE = new FakeTimelineHelper();
            int rebindCount;
            volatile Boolean lastRebindOnEdt;
            boolean reboundInsideEditMode;
            FakeSceneDoc activeSceneDoc;

            void reset() {
                rebindCount = 0;
                lastRebindOnEdt = null;
                reboundInsideEditMode = false;
            }

            private void rebindResources(FakeSceneSource scene, FakeAnimationContent content) {
                Objects.requireNonNull(scene, "scene");
                Objects.requireNonNull(content, "content");
                lastRebindOnEdt = javax.swing.SwingUtilities.isEventDispatchThread();
                if (activeSceneDoc != null && activeSceneDoc.editMode.isEditing()) {
                    reboundInsideEditMode = true;
                }
                if (activeSceneDoc != null && !scene.linkedResources.isEmpty()) {
                    FakeResourceGroup rootGroup = activeSceneDoc.animation.resourceManager.rootGroup;
                    for (FakeFileResource res : scene.linkedResources) {
                        boolean alreadyPresent = rootGroup.entries.stream()
                                .anyMatch(existing -> existing instanceof FakeFileResource fr
                                        && Objects.equals(fr.srcFile, res.srcFile));
                        if (!alreadyPresent) {
                            rootGroup.add(res, -1);
                        }
                    }
                }
                scene.rebound = true;
                rebindCount++;
            }
        }
    }

    @Test
    void encodesMultiPageTexturesInParallelWithBitExactPixelParityAndCancelsSiblingsOnFailure() throws Exception {
        // Verify runtime SPI is wired to FastExportTexturePngEncoder.
        var providers = java.util.ServiceLoader.load(
                CubismExportTexture.PngEncoder.class, CubismExportTexture.class.getClassLoader());
        assertTrue(providers.iterator().hasNext(), "Runtime must register FastExportTexturePngEncoder SPI");

        // Build diverse textures: opaque, alpha=0, intermediate alpha, odd dimensions, and high-res 1024x1024.
        List<CubismExportTexture> textures = List.of(
                patternedTexture(1, 1, 1),
                patternedTexture(13, 7, 2),
                patternedTexture(127, 65, 3),
                patternedTexture(1024, 1024, 4));

        // Verify single-page uses allowParallelStrips = true and multi-page uses allowParallelStrips = false.
        java.util.List<Boolean> singleFlags = new java.util.concurrent.CopyOnWriteArrayList<>();
        VerifiedEditorFileCommandOperations.encodeTexturesPng(List.of(textures.get(0)), (tex, allowStrips) -> {
            singleFlags.add(allowStrips);
            return tex.encodePng(allowStrips);
        });
        assertEquals(List.of(Boolean.TRUE), singleFlags);

        java.util.List<Boolean> multiFlags = new java.util.concurrent.CopyOnWriteArrayList<>();
        byte[][] encoded = VerifiedEditorFileCommandOperations.encodeTexturesPng(textures, (tex, allowStrips) -> {
            multiFlags.add(allowStrips);
            return tex.encodePng(allowStrips);
        });
        assertEquals(textures.size(), encoded.length);
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(multiFlags.stream().allMatch(flag -> !flag));
        }

        // Verify bit-for-bit decoded 0xAARRGGBB parity against original pixels and baseline ImageIO.
        for (int i = 0; i < textures.size(); i++) {
            CubismExportTexture tex = textures.get(i);
            BufferedImage decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(encoded[i]));
            assertNotNull(decoded);
            assertEquals(tex.width(), decoded.getWidth());
            assertEquals(tex.height(), decoded.getHeight());
            int[] actual = decoded.getRGB(0, 0, tex.width(), tex.height(), null, 0, tex.width());
            assertArrayEquals(tex.argb(), actual, "Pixel mismatch on page " + i);
        }

        // Verify failure on one page propagates IOException and cancels siblings.
        IOException syntheticFailure = new IOException("page-1 failure");
        java.util.concurrent.CountDownLatch siblingStarted = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch siblingInterrupted = new java.util.concurrent.CountDownLatch(1);
        IOException thrown = assertThrows(
                IOException.class,
                () -> VerifiedEditorFileCommandOperations.encodeTexturesPng(
                        List.of(textures.get(0), textures.get(1), textures.get(2)), (tex, allowStrips) -> {
                            if (tex == textures.get(0)) {
                                siblingStarted.countDown();
                                try {
                                    new java.util.concurrent.CountDownLatch(1)
                                            .await(5, java.util.concurrent.TimeUnit.SECONDS);
                                } catch (InterruptedException interrupted) {
                                    siblingInterrupted.countDown();
                                    Thread.currentThread().interrupt();
                                    throw new java.io.InterruptedIOException("cancelled");
                                }
                                return new byte[0];
                            }
                            if (tex == textures.get(1)) {
                                try {
                                    siblingStarted.await(5, java.util.concurrent.TimeUnit.SECONDS);
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                    throw new java.io.InterruptedIOException("interrupted");
                                }
                                throw syntheticFailure;
                            }
                            return tex.encodePng(allowStrips);
                        }));
        assertSame(syntheticFailure, thrown);
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    siblingInterrupted.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "Sibling worker should be interrupted on batch failure");
        }
    }

    @Test
    void callerInterruptionCancelsSiblingTextureEncodeTasksAndRestoresInterruptStatus() throws Exception {
        if (Runtime.getRuntime().availableProcessors() <= 1) {
            return;
        }
        List<CubismExportTexture> textures = List.of(patternedTexture(4, 4, 1), patternedTexture(4, 4, 2));
        java.util.concurrent.CountDownLatch workersStarted = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch workersInterrupted = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.atomic.AtomicReference<Throwable> callerFailure =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean interruptFlagPreserved =
                new java.util.concurrent.atomic.AtomicBoolean(false);

        Thread caller = new Thread(() -> {
            try {
                VerifiedEditorFileCommandOperations.encodeTexturesPng(textures, (tex, allowStrips) -> {
                    workersStarted.countDown();
                    try {
                        new java.util.concurrent.CountDownLatch(1).await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        workersInterrupted.countDown();
                        Thread.currentThread().interrupt();
                        throw new java.io.InterruptedIOException("cancelled");
                    }
                    return new byte[0];
                });
            } catch (Throwable thrown) {
                callerFailure.set(thrown);
                interruptFlagPreserved.set(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        });
        caller.start();
        assertTrue(
                workersStarted.await(2, java.util.concurrent.TimeUnit.SECONDS),
                "Both worker tasks should start before caller interruption");
        caller.interrupt();
        caller.join(2000);
        assertFalse(caller.isAlive(), "Caller thread should exit promptly when interrupted");
        org.junit.jupiter.api.Assertions.assertInstanceOf(java.io.InterruptedIOException.class, callerFailure.get());
        assertTrue(interruptFlagPreserved.get(), "Caller interrupt status must be restored");
        assertTrue(
                workersInterrupted.await(2, java.util.concurrent.TimeUnit.SECONDS),
                "All sibling workers should be interrupted when caller is interrupted");
    }

    private static CubismExportTexture patternedTexture(int width, int height, int seed) {
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int idx = y * width + x;
                int alpha =
                        switch ((idx + seed) & 3) {
                            case 0 -> 0xFF;
                            case 1 -> 0x00;
                            case 2 -> 0x80;
                            default -> ((x * 23 + y * 41 + seed * 17) & 0xFF);
                        };
                int r = (x * 31 + y * 7 + seed * 13) & 0xFF;
                int g = (x * 11 + y * 59 + seed * 29) & 0xFF;
                int b = (x * 47 + y * 19 + seed * 37) & 0xFF;
                argb[idx] = (alpha << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return new CubismExportTexture(width, height, argb);
    }
}
