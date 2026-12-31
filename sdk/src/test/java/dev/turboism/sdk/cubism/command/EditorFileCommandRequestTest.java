package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class EditorFileCommandRequestTest {
    @Test
    void openRequiresAnActiveReadableOpaqueGrant() {
        UserFileHandle readable = handle(UserFileMode.READ, UserFileHandleState.ACTIVE);

        EditorFileCommandRequest request =
                new EditorFileCommandRequest(EditorFileCommand.OPEN, readable, EditorOverwritePolicy.REJECT_EXISTING);

        assertEquals("open", request.commandId());
        assertEquals(readable, request.file());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.OPEN,
                        handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE),
                        EditorOverwritePolicy.REJECT_EXISTING));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.OPEN,
                        handle(UserFileMode.READ, UserFileHandleState.REVOKED),
                        EditorOverwritePolicy.REJECT_EXISTING));
    }

    @Test
    void writeCommandsRequireWritableGrantsAndExplicitOverwritePolicy() {
        UserFileHandle writable = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE);

        EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.SAVE_AS, writable, EditorOverwritePolicy.REPLACE_EXISTING);

        assertEquals("save.as", request.commandId());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.SAVE_AS,
                        handle(UserFileMode.READ, UserFileHandleState.ACTIVE),
                        EditorOverwritePolicy.REPLACE_EXISTING));
        assertThrows(
                NullPointerException.class,
                () -> new EditorFileCommandRequest(EditorFileCommand.SAVE_AS, writable, null));

        assertEquals(UserFileMode.READ, EditorFileCommand.CSV_IMPORT_MODEL_IDS.mode());
        assertEquals(UserFileMode.WRITE, EditorFileCommand.CSV_EXPORT_MODEL_IDS.mode());
        assertEquals(UserFileMode.READ, EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.mode());
        assertEquals(UserFileMode.WRITE, EditorFileCommand.EXPORT_PHYSICS_SETTINGS.mode());
        assertEquals(UserFileMode.WRITE, EditorFileCommand.EXPORT_MOTION.mode());
        assertEquals(true, EditorFileCommand.EXPORT_MOTION.supports("5.0.00"));
        assertEquals(true, EditorFileCommand.EXPORT_MOTION.supports("5.3.05"));
        assertEquals(UserFileMode.READ, EditorFileCommand.IMPORT_MOTION.mode());
        assertEquals("import.motion", EditorFileCommand.IMPORT_MOTION.id());
        assertEquals(true, EditorFileCommand.IMPORT_MOTION.supports("5.0.00"));
        assertEquals(true, EditorFileCommand.IMPORT_MOTION.supports("5.3.05"));
    }

    @Test
    void embeddedModelExportRequiresBundleScopedWriteGrantAndSingleFileCommandsRejectIt() {
        UserFileHandle regularWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);
        UserFileHandle bundleWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true);

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_EMBEDDED_MODEL, regularWrite, EditorOverwritePolicy.REPLACE_EXISTING));
        EditorFileCommandRequest accepted = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL, bundleWrite, EditorOverwritePolicy.REJECT_EXISTING);
        assertEquals("export.embedded.model", accepted.commandId());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.SAVE_AS, bundleWrite, EditorOverwritePolicy.REPLACE_EXISTING));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION, bundleWrite, EditorOverwritePolicy.REPLACE_EXISTING));
    }

    @Test
    void typedOptionsValidateCommandCompatibilityAndBounds() {
        UserFileHandle read = handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false);
        UserFileHandle write = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);
        UserFileHandle bundleWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true);

        // 3-arg constructor produces empty options
        EditorFileCommandRequest legacy =
                new EditorFileCommandRequest(EditorFileCommand.SAVE_AS, write, EditorOverwritePolicy.REJECT_EXISTING);
        assertTrue(legacy.options().isEmpty());

        // Valid EXPORT_EMBEDDED_MODEL options
        EditorEmbeddedModelExportOptions embeddedOpts =
                new EditorEmbeddedModelExportOptions(new CubismMocExportSettings(
                        0f, 0f, 1000f, false, false, false, false, true, true, Optional.empty(), true, true));
        EditorFileCommandRequest embeddedReq = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                bundleWrite,
                EditorOverwritePolicy.REPLACE_EXISTING,
                Optional.of(embeddedOpts));
        assertEquals(Optional.of(embeddedOpts), embeddedReq.options());

        // Valid EXPORT_PHYSICS_SETTINGS options
        EditorFileCommandOptions.PhysicsSettingsExportOptions physicsDefaults =
                EditorFileCommandOptions.PhysicsSettingsExportOptions.defaults();
        assertFalse(physicsDefaults.ignorePhysicsFps());
        assertTrue(physicsDefaults.supports(EditorFileCommand.EXPORT_PHYSICS_SETTINGS));
        assertFalse(physicsDefaults.supports(EditorFileCommand.EXPORT_MOTION));
        EditorFileCommandOptions.PhysicsSettingsExportOptions physicsIgnoreFps =
                new EditorFileCommandOptions.PhysicsSettingsExportOptions(true);
        assertTrue(physicsIgnoreFps.ignorePhysicsFps());
        EditorFileCommandRequest physicsReq = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_PHYSICS_SETTINGS,
                write,
                EditorOverwritePolicy.REPLACE_EXISTING,
                Optional.of(physicsIgnoreFps));
        assertEquals(Optional.of(physicsIgnoreFps), physicsReq.options());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION,
                        write,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(physicsIgnoreFps)));

        // Valid EXPORT_MOTION options
        EditorMotionExportOptions motionOpts = EditorMotionExportOptions.defaults();
        EditorFileCommandRequest motionReq = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_MOTION, write, EditorOverwritePolicy.REJECT_EXISTING, Optional.of(motionOpts));
        assertEquals(Optional.of(motionOpts), motionReq.options());

        // Valid IMPORT_MOTION options and READ mode enforcement
        EditorMotionImportOptions importMotionOpts = EditorMotionImportOptions.defaults();
        EditorFileCommandRequest importMotionReq = new EditorFileCommandRequest(
                EditorFileCommand.IMPORT_MOTION,
                read,
                EditorOverwritePolicy.REJECT_EXISTING,
                Optional.of(importMotionOpts));
        assertEquals(Optional.of(importMotionOpts), importMotionReq.options());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.IMPORT_MOTION,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(importMotionOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(importMotionOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorMotionImportOptions(
                        EditorModelTrackTarget.first(),
                        true,
                        -0.01d,
                        EditorMotionImportOptions.VersionMismatchPolicy.REJECT));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorMotionImportOptions(
                        EditorModelTrackTarget.first(),
                        true,
                        Double.POSITIVE_INFINITY,
                        EditorMotionImportOptions.VersionMismatchPolicy.REJECT));
        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionImportOptions(EditorModelTrackTarget.first(), true, 0.001d, null));

        // Valid REPLACE_MODEL / REPLACE_MODEL_RESOURCE options
        EditorModelTrackSelectionOptions trackOpts =
                new EditorModelTrackSelectionOptions(EditorModelTrackTarget.byIndex(2));
        assertEquals(
                Optional.of(trackOpts),
                new EditorFileCommandRequest(
                                EditorFileCommand.REPLACE_MODEL,
                                read,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(trackOpts))
                        .options());
        assertEquals(
                Optional.of(trackOpts),
                new EditorFileCommandRequest(
                                EditorFileCommand.REPLACE_MODEL_RESOURCE,
                                read,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(trackOpts))
                        .options());

        // Mismatched options rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.SAVE_AS,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(motionOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MOTION,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(trackOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                        bundleWrite,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(motionOpts)));

        // Target & motion option validation
        assertTrue(EditorModelTrackTarget.first().trackIndex().isEmpty());
        assertTrue(EditorModelTrackTarget.first().trackId().isEmpty());
        assertEquals(0, EditorModelTrackTarget.byIndex(0).trackIndex().orElseThrow());
        assertEquals("track-1", EditorModelTrackTarget.byId("track-1").trackId().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> EditorModelTrackTarget.byIndex(-1));
        assertThrows(IllegalArgumentException.class, () -> EditorModelTrackTarget.byId("  "));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorModelTrackTarget(java.util.OptionalInt.of(0), Optional.of("id")));
        assertFalse(motionOpts.outputWorkArea());
        assertEquals(EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS, motionOpts.parameterExportMode());
        assertEquals(EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS, motionOpts.partOpacityExportMode());
        assertEquals(EditorMotionExportOptions.CurveExportMode.EXPORT, motionOpts.modelOpacityExportMode());
        assertEquals(EditorMotionExportOptions.CurveExportMode.EXPORT, motionOpts.lipSyncExportMode());
        assertEquals(EditorMotionExportOptions.CurveExportMode.EXPORT, motionOpts.eyeBlinkExportMode());
        assertTrue(motionOpts.exportEvents());
        assertFalse(motionOpts.bakeLipSyncAndEyeBlink());
        assertFalse(motionOpts.applyFrameStepping());

        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        null,
                        false,
                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        true,
                        false,
                        false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        EditorModelTrackTarget.first(),
                        false,
                        null,
                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        true,
                        false,
                        false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        EditorModelTrackTarget.first(),
                        false,
                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                        null,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        true,
                        false,
                        false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        EditorModelTrackTarget.first(),
                        false,
                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                        null,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        true,
                        false,
                        false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        EditorModelTrackTarget.first(),
                        false,
                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        null,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        true,
                        false,
                        false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorMotionExportOptions(
                        EditorModelTrackTarget.first(),
                        false,
                        EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                        EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        EditorMotionExportOptions.CurveExportMode.EXPORT,
                        null,
                        true,
                        false,
                        false));
    }

    @Test
    void reimportPsdOptionsValidateModesTargetsAndCommandCompatibility() {
        assertEquals(UserFileMode.READ, EditorFileCommand.REIMPORT_PSD.mode());
        assertEquals("reimport.psd", EditorFileCommand.REIMPORT_PSD.id());
        assertTrue(EditorFileCommand.REIMPORT_PSD.supports("5.0.00"));
        assertTrue(EditorFileCommand.REIMPORT_PSD.supports("5.3.05"));

        UserFileHandle read = handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false);
        UserFileHandle write = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);
        UserFileHandle revoked = handle(UserFileMode.READ, UserFileHandleState.REVOKED, false);

        RawImageId img1 = new RawImageId("raw-1");
        RawImageId img2 = new RawImageId("raw-2");
        EditorPsdReimportOptions replaceOpts = EditorPsdReimportOptions.replaceRawImages(List.of(img1, img2));
        EditorPsdReimportOptions addOpts = EditorPsdReimportOptions.addAsNewLayeredImage();

        assertEquals(EditorPsdReimportOptions.Mode.REPLACE_RAW_IMAGES, replaceOpts.mode());
        assertEquals(List.of(img1, img2), replaceOpts.targetRawImageIds());
        assertEquals(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, replaceOpts.blendModePolicy());
        assertTrue(replaceOpts.supports(EditorFileCommand.REIMPORT_PSD));
        assertEquals(EditorPsdReimportOptions.Mode.ADD_AS_NEW_LAYERED_IMAGE, addOpts.mode());
        assertTrue(addOpts.targetRawImageIds().isEmpty());
        assertEquals(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, addOpts.blendModePolicy());
        assertTrue(addOpts.supports(EditorFileCommand.REIMPORT_PSD));

        EditorPsdReimportOptions addForce52 =
                EditorPsdReimportOptions.addAsNewLayeredImage(PsdBlendModePolicy.FORCE_5_2_EARLIER);
        assertEquals(EditorPsdReimportOptions.Mode.ADD_AS_NEW_LAYERED_IMAGE, addForce52.mode());
        assertTrue(addForce52.targetRawImageIds().isEmpty());
        assertEquals(PsdBlendModePolicy.FORCE_5_2_EARLIER, addForce52.blendModePolicy());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorPsdReimportOptions(
                        EditorPsdReimportOptions.Mode.REPLACE_RAW_IMAGES,
                        List.of(img1),
                        PsdBlendModePolicy.FORCE_5_2_EARLIER));
        assertThrows(
                NullPointerException.class,
                () -> new EditorPsdReimportOptions(
                        EditorPsdReimportOptions.Mode.ADD_AS_NEW_LAYERED_IMAGE, List.of(), null));

        EditorFileCommandRequest replaceReq = new EditorFileCommandRequest(
                EditorFileCommand.REIMPORT_PSD, read, EditorOverwritePolicy.REJECT_EXISTING, Optional.of(replaceOpts));
        assertEquals("reimport.psd", replaceReq.commandId());
        assertEquals(Optional.of(replaceOpts), replaceReq.options());

        EditorFileCommandRequest addReq = new EditorFileCommandRequest(
                EditorFileCommand.REIMPORT_PSD, read, EditorOverwritePolicy.REJECT_EXISTING, Optional.of(addOpts));
        assertEquals(Optional.of(addOpts), addReq.options());

        // Reject invalid mode/target combinations
        assertThrows(IllegalArgumentException.class, () -> EditorPsdReimportOptions.replaceRawImages(List.of()));
        assertThrows(
                IllegalArgumentException.class, () -> EditorPsdReimportOptions.replaceRawImages(List.of(img1, img1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorPsdReimportOptions(
                        EditorPsdReimportOptions.Mode.ADD_AS_NEW_LAYERED_IMAGE, List.of(img1)));

        // Reject mismatched command or grant mode/state
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.OPEN, read, EditorOverwritePolicy.REJECT_EXISTING, Optional.of(replaceOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.REIMPORT_PSD,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(replaceOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.REIMPORT_PSD,
                        revoked,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(addOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.REIMPORT_PSD,
                        read,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(new EditorModelTrackSelectionOptions(EditorModelTrackTarget.first()))));
    }

    @Test
    void psdImportOptionsValidateBlendModePolicyPreviewRatioAndCommandCompatibility() {
        UserFileHandle read = handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false);
        UserFileHandle write = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);

        EditorPsdImportOptions defaults = EditorPsdImportOptions.defaults();
        assertEquals(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, defaults.blendModePolicy());
        assertTrue(defaults.previewReductionRatio().isEmpty());
        assertTrue(defaults.supports(EditorFileCommand.OPEN));

        for (int ratio : List.of(1, 2, 4, 8)) {
            EditorPsdImportOptions withRatio = EditorPsdImportOptions.withPreviewReductionRatio(ratio);
            assertEquals(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, withRatio.blendModePolicy());
            assertEquals(OptionalInt.of(ratio), withRatio.previewReductionRatio());
            assertTrue(EditorPsdImportOptions.isValidPreviewReductionRatio(ratio));
        }

        EditorPsdImportOptions explicit =
                new EditorPsdImportOptions(PsdBlendModePolicy.FORCE_5_2_EARLIER, OptionalInt.of(4));
        assertEquals(PsdBlendModePolicy.FORCE_5_2_EARLIER, explicit.blendModePolicy());
        assertEquals(OptionalInt.of(4), explicit.previewReductionRatio());
        EditorFileCommandRequest openReq = new EditorFileCommandRequest(
                EditorFileCommand.OPEN, read, EditorOverwritePolicy.REJECT_EXISTING, Optional.of(explicit));
        assertEquals(Optional.of(explicit), openReq.options());

        for (int invalid : List.of(-1, 0, 3, 5, 6, 16)) {
            assertThrows(
                    IllegalArgumentException.class, () -> EditorPsdImportOptions.withPreviewReductionRatio(invalid));
        }
        assertThrows(NullPointerException.class, () -> new EditorPsdImportOptions(null, OptionalInt.empty()));
        assertThrows(
                NullPointerException.class,
                () -> new EditorPsdImportOptions(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.REIMPORT_PSD,
                        read,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(defaults)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.SAVE_AS,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(defaults)));
    }

    @Test
    void partPackageCommandsValidateModesOptionsAndSummary() {
        assertEquals(UserFileMode.WRITE, EditorFileCommand.EXPORT_MODEL_PART_PACKAGE.mode());
        assertEquals("export.model.part.package", EditorFileCommand.EXPORT_MODEL_PART_PACKAGE.id());
        assertTrue(EditorFileCommand.EXPORT_MODEL_PART_PACKAGE.supports("5.0.00"));
        assertTrue(EditorFileCommand.EXPORT_MODEL_PART_PACKAGE.supports("5.3.05"));

        assertEquals(UserFileMode.READ, EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.mode());
        assertEquals("import.model.part.package", EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.id());
        assertTrue(EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.supports("5.0.00"));
        assertTrue(EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.supports("5.3.05"));

        UserFileHandle read = handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false);
        UserFileHandle write = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);
        UserFileHandle bundleWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true);

        PartId partA = new PartId("PartA");
        PartId partB = new PartId("PartB");
        EditorModelPartPackageExportOptions exportOpts =
                new EditorModelPartPackageExportOptions(List.of(partA, partB), true);
        EditorModelPartPackageImportOptions importOpts = new EditorModelPartPackageImportOptions(
                Optional.of(partA), EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT);

        assertTrue(exportOpts.supports(EditorFileCommand.EXPORT_MODEL_PART_PACKAGE));
        assertTrue(importOpts.supports(EditorFileCommand.IMPORT_MODEL_PART_PACKAGE));

        EditorFileCommandRequest exportReq = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                write,
                EditorOverwritePolicy.REPLACE_EXISTING,
                Optional.of(exportOpts));
        assertEquals(Optional.of(exportOpts), exportReq.options());

        EditorFileCommandRequest importReq = new EditorFileCommandRequest(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                read,
                EditorOverwritePolicy.REJECT_EXISTING,
                Optional.of(importOpts));
        assertEquals(Optional.of(importOpts), importReq.options());

        // Reject invalid export/import options and mismatched commands/grants
        assertThrows(IllegalArgumentException.class, () -> new EditorModelPartPackageExportOptions(List.of(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorModelPartPackageExportOptions(List.of(partA, partA), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                        read,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(exportOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                        bundleWrite,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(exportOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(importOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(importOpts)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                        read,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(exportOpts)));

        // PartPackageSummary validation
        PartPackageSummary summary =
                new PartPackageSummary(50000L, 50300, true, 3, 1, 1, 2, 1, 0, 1, 0, List.of(partA), List.of("ParamX"));
        assertTrue(summary.compatibleWithHost());
        assertEquals(List.of(partA), summary.partIds());
        assertThrows(
                IllegalArgumentException.class,
                () -> new PartPackageSummary(50000L, 50300, true, -1, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of()));

        // PartPackageService.unavailable() sentinel
        PartPackageService unavailable = PartPackageService.unavailable();
        assertEquals(false, unavailable.isAvailable());
        assertThrows(UnsupportedOperationException.class, () -> unavailable.inspect(read));
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                unavailable
                        .exportParts(write, EditorOverwritePolicy.REJECT_EXISTING, exportOpts)
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                unavailable.importParts(read, importOpts).status());
    }

    @Test
    void validatesSceneImportOptionsAndRequestBinding() {
        UserFileHandle read = handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false);
        UserFileHandle write = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);
        UserFileHandle bundleWrite = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, true);

        EditorSceneImportOptions defaults = EditorSceneImportOptions.defaults();
        assertEquals(List.of(), defaults.sceneNames());
        assertEquals(List.of(), defaults.sceneGuids());
        assertEquals(Optional.empty(), defaults.tagSuffix());
        assertEquals(false, defaults.openImportedScenes());
        assertTrue(defaults.supports(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION));
        assertEquals(false, defaults.supports(EditorFileCommand.OPEN));
        assertEquals(false, defaults.supports(EditorFileCommand.IMPORT_MOTION));

        EditorSceneImportOptions normalizedBlankTag =
                new EditorSceneImportOptions(List.of("Idle_Happy"), List.of("guid-1"), Optional.of("   "), true);
        assertEquals(Optional.empty(), normalizedBlankTag.tagSuffix());
        assertEquals(List.of("Idle_Happy"), normalizedBlankTag.sceneNames());
        assertEquals(List.of("guid-1"), normalizedBlankTag.sceneGuids());
        assertTrue(normalizedBlankTag.openImportedScenes());

        EditorSceneImportOptions trimmedTag =
                new EditorSceneImportOptions(List.of(), List.of(), Optional.of("  v2  "), false);
        assertEquals(Optional.of("v2"), trimmedTag.tagSuffix());

        EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                read,
                EditorOverwritePolicy.REJECT_EXISTING,
                Optional.of(normalizedBlankTag));
        assertEquals(Optional.of(normalizedBlankTag), request.options());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorSceneImportOptions(List.of(" "), List.of(), Optional.empty(), false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorSceneImportOptions(List.of("A", "A"), List.of(), Optional.empty(), false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorSceneImportOptions(List.of(), List.of(" "), Optional.empty(), false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorSceneImportOptions(List.of(), List.of("g1", "g1"), Optional.empty(), false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorSceneImportOptions(null, List.of(), Optional.empty(), false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorSceneImportOptions(List.of(), null, Optional.empty(), false));
        assertThrows(NullPointerException.class, () -> new EditorSceneImportOptions(List.of(), List.of(), null, false));

        // Reject binding to other commands or non-READ / bundle grants
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.OPEN, read, EditorOverwritePolicy.REJECT_EXISTING, Optional.of(defaults)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                        write,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(defaults)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                        bundleWrite,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(defaults)));
    }

    @Test
    void csvOptionsValidateEncodingsObjectTypeFiltersAndCommandCompatibility() {
        UserFileHandle read = handle(UserFileMode.READ, UserFileHandleState.ACTIVE, false);
        UserFileHandle write = handle(UserFileMode.WRITE, UserFileHandleState.ACTIVE, false);

        // Encoding version support
        assertEquals("UTF-8", EditorCsvEncoding.UTF_8.charsetName());
        assertEquals("Shift_JIS", EditorCsvEncoding.SHIFT_JIS.charsetName());
        assertTrue(EditorCsvEncoding.UTF_8.supports("5.0.00"));
        assertTrue(EditorCsvEncoding.UTF_8.supports("5.3.05"));
        assertEquals(false, EditorCsvEncoding.SHIFT_JIS.supports("5.1.03"));
        assertTrue(EditorCsvEncoding.SHIFT_JIS.supports("5.2.00"));
        assertTrue(EditorCsvEncoding.SHIFT_JIS.supports("5.3.05"));

        // Alias version support
        assertEquals(false, EditorCsvModelIdsExportOptions.ALIAS_SUPPORTED_VERSIONS.contains("5.2.03"));
        assertTrue(EditorCsvModelIdsExportOptions.ALIAS_SUPPORTED_VERSIONS.contains("5.3.00"));
        assertTrue(EditorCsvModelIdsExportOptions.ALIAS_SUPPORTED_VERSIONS.contains("5.3.05"));

        // Export model IDs options
        EditorCsvModelIdsExportOptions exportIdsDefaults = EditorCsvModelIdsExportOptions.defaults();
        assertTrue(exportIdsDefaults.includeParts());
        assertEquals(false, exportIdsDefaults.includeAliases());
        assertEquals(EditorCsvEncoding.UTF_8, exportIdsDefaults.encoding());
        assertTrue(EditorCsvModelIdsExportOptions.allTypesIncludingAliases().includeAliases());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorCsvModelIdsExportOptions(
                        false, false, false, false, false, false, false, EditorCsvEncoding.UTF_8));
        assertThrows(
                NullPointerException.class,
                () -> new EditorCsvModelIdsExportOptions(true, false, false, false, false, false, false, null));

        // Valid pairings
        EditorCsvModelIdsImportOptions importIdsOpts = new EditorCsvModelIdsImportOptions(EditorCsvEncoding.SHIFT_JIS);
        EditorCsvParameterExportOptions exportParamOpts =
                new EditorCsvParameterExportOptions(EditorCsvEncoding.SHIFT_JIS);
        EditorCsvParameterExportOptions exportParamDefaults = EditorCsvParameterExportOptions.defaults();
        EditorCsvParameterExportOptions exportParamEmptyGuid =
                new EditorCsvParameterExportOptions(EditorCsvEncoding.UTF_8, true);
        EditorCsvParameterImportOptions importParamOpts = EditorCsvParameterImportOptions.defaults();
        EditorCsvParameterImportOptions importParamCompat =
                new EditorCsvParameterImportOptions(EditorCsvEncoding.SHIFT_JIS);
        EditorCsvParameterImportOptions importParamReplace =
                new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, true);

        assertEquals(EditorCsvEncoding.UTF_8, exportParamDefaults.encoding());
        assertFalse(exportParamDefaults.emptyGuid());
        assertEquals(EditorCsvEncoding.SHIFT_JIS, exportParamOpts.encoding());
        assertFalse(exportParamOpts.emptyGuid());
        assertTrue(exportParamEmptyGuid.emptyGuid());

        assertEquals(EditorCsvEncoding.UTF_8, importParamOpts.encoding());
        assertFalse(importParamOpts.replaceExisting());
        assertEquals(EditorCsvEncoding.SHIFT_JIS, importParamCompat.encoding());
        assertFalse(importParamCompat.replaceExisting());
        assertTrue(importParamReplace.replaceExisting());

        assertEquals(
                Optional.of(exportIdsDefaults),
                new EditorFileCommandRequest(
                                EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                                write,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(exportIdsDefaults))
                        .options());
        assertEquals(
                Optional.of(importIdsOpts),
                new EditorFileCommandRequest(
                                EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                                read,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(importIdsOpts))
                        .options());
        assertEquals(
                Optional.of(exportParamOpts),
                new EditorFileCommandRequest(
                                EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                                write,
                                EditorOverwritePolicy.REPLACE_EXISTING,
                                Optional.of(exportParamOpts))
                        .options());
        assertEquals(
                Optional.of(importParamOpts),
                new EditorFileCommandRequest(
                                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                                read,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(importParamOpts))
                        .options());

        // Mismatched command pairings rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                        read,
                        EditorOverwritePolicy.REJECT_EXISTING,
                        Optional.of(exportIdsDefaults)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorFileCommandRequest(
                        EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                        write,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(importParamOpts)));
        assertThrows(NullPointerException.class, () -> new EditorCsvModelIdsImportOptions(null));
        assertThrows(NullPointerException.class, () -> new EditorCsvParameterExportOptions(null));
        assertThrows(NullPointerException.class, () -> new EditorCsvParameterExportOptions(null, true));
        assertThrows(NullPointerException.class, () -> new EditorCsvParameterImportOptions(null));
        assertThrows(NullPointerException.class, () -> new EditorCsvParameterImportOptions(null, true));
    }

    private static UserFileHandle handle(final UserFileMode mode, final UserFileHandleState state) {
        return handle(mode, state, false);
    }

    private static UserFileHandle handle(
            final UserFileMode mode, final UserFileHandleState state, final boolean bundleGrant) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant";
            }

            @Override
            public String displayName() {
                return "fixture.cmo3";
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
                return state;
            }

            @Override
            public boolean isBundleGrant() {
                return bundleGrant;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
