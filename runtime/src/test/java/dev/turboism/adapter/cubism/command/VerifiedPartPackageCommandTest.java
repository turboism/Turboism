package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.export.VerifiedPartPackageImportOperations;
import dev.turboism.adapter.cubism.command.export.VerifiedPartPackageImportOrchestrator;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Synthetic host tests for modal-free {@code .cmp3} part package export, import, and inspect. */
class VerifiedPartPackageCommandTest {

    @TempDir
    Path tempDir;

    @Test
    void exportsRequestedPartsAndHonorsIncludeDescendantsAndValidation() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path out = tempDir.resolve("hair.cmp3");
        EditorCommandResult withDesc = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                out,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("PartHead")), true))));
        assertEquals(EditorCommandResult.Status.EXECUTED, withDesc.status());
        assertEquals(List.of("PartHead", "PartHair"), host.lastExportedPartIds);
        assertTrue(host.lastCreateRanOnEdt, "PartExportData snapshot creation must run on the EDT");
        assertFalse(host.lastSerializeRanOnEdt, "File serialization/compression/IO must run off the EDT");
        assertTrue(Files.exists(out));

        Path outShallow = tempDir.resolve("head_only.cmp3");
        EditorCommandResult withoutDesc = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                outShallow,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("PartHead")), false))));
        assertEquals(EditorCommandResult.Status.EXECUTED, withoutDesc.status());
        assertEquals(List.of("PartHead"), host.lastExportedPartIds);

        // Missing Part ID rejected
        EditorCommandResult missingPart = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                tempDir.resolve("missing.cmp3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("NoSuchPart")), true))));
        assertEquals(EditorCommandResult.Status.REJECTED, missingPart.status());

        // Non-.cmp3 extension rejected
        EditorCommandResult wrongExt = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                tempDir.resolve("wrong.cmo3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageExportOptions(List.of(new PartId("PartHead")), true))));
        assertEquals(EditorCommandResult.Status.REJECTED, wrongExt.status());
    }

    @Test
    void importsCompatiblePackageResetsTextureInputRestoresSelectionAndEnforcesGuards() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("accessory.cmp3");
        Files.writeString(cmp3, "cmp3-payload");

        // Pre-existing selection that must be restored after targetParentPartId import
        FakePart initialSelected = host.parts.get(0);
        host.selector.selected.add(initialSelected);

        FakeModelImage img = new FakeModelImage("img1", "GroupA", "layer-1");
        FakeTextureAtlas atlas = new FakeTextureAtlas("atlas1", List.of(new FakeAtlasEntry("img1")));
        FakePart newPart = new FakePart("PartNewAccessory", List.of());
        FakeArtMesh newMesh = new FakeArtMesh("ArtMeshAccessory", "img1");
        FakeDeformer newDeformer = new FakeDeformer("Deformer1");

        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(newPart, newMesh),
                List.of(new FakeParam("ParamAccessory")),
                List.of(newDeformer),
                List.of(),
                new LinkedHashMap<>(Map.of("img1", img)),
                Map.of(),
                new LinkedHashMap<>(Map.of("atlas1", atlas)),
                List.of());

        EditorCommandResult imported = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.EXECUTED, imported.status());
        assertEquals(0, host.legacyCompanionImportCalls, "Must never delegate to modal PartExportData$a.a");
        assertEquals(1, host.beginEditCalls);
        assertEquals(1, host.endEditCommitCalls);
        assertEquals(0, host.endEditCancelCalls);
        assertEquals(1, host.atlasRebuildCalls);
        assertEquals(1, host.resetTextureInputCalls);
        assertEquals(List.of("PartHair"), host.selectionDuringImport);
        assertEquals(List.of(initialSelected), host.selector.selected);
        assertTrue(host.objects.contains(newPart));
        assertTrue(host.objects.contains(newMesh));

        // Undoing the single committed GroupUndo restores pre-import state
        host.lastGroupUndo.undo();
        assertFalse(host.objects.contains(newPart));
        assertFalse(host.objects.contains(newMesh));

        // Backward-compatibility guard: fileBuildVersion > hostBuildVersion rejected BEFORE deserializeFromFile
        host.deserializeCalls = 0;
        host.nextXmlVersion = "50400";
        EditorCommandResult tooNew = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.REJECTED, tooNew.status());
        assertEquals(0, host.deserializeCalls, "Higher-version .cmp3 must be rejected before deserializing");
        assertEquals(1, host.beginEditCalls);
        assertEquals(1, host.resetTextureInputCalls);

        // Missing targetParentPartId rejected without mutating
        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartAnother", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        EditorCommandResult missingParent = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("NoSuchParent")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.REJECTED, missingParent.status());
        assertEquals(1, host.beginEditCalls);
    }

    @Test
    void failOnIdConflictRejectsPartsParametersArtMeshesAndDeformersWithoutMutating() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        host.parameters.add(new FakeParam("ParamExisting"));
        host.objects.add(new FakeArtMesh("ArtMeshExisting", "existing-img"));
        host.objects.add(new FakeDeformer("DeformerExisting"));
        host.textureManager.modelImages.put("existing-img", new FakeModelImage("existing-img", "G", "L"));
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("conflict.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        EditorModelPartPackageImportOptions strictOptions = new EditorModelPartPackageImportOptions(
                Optional.empty(), EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT);

        // 1. Part ID conflict
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartHead", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                                cmp3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(strictOptions)))
                        .status());

        // 2. Parameter ID conflict
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartUnique1", List.of())),
                List.of(new FakeParam("ParamExisting")),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                                cmp3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(strictOptions)))
                        .status());

        // 3. ArtMesh ID conflict
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakeArtMesh("ArtMeshExisting", "existing-img")),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                                cmp3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(strictOptions)))
                        .status());

        // 4. Deformer ID conflict in copyObjects
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakeDeformer("DeformerExisting")),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                                cmp3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(strictOptions)))
                        .status());

        // 5. Deformer ID conflict in targetDeformers
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartUnique2", List.of())),
                List.of(),
                List.of(new FakeDeformer("DeformerExisting")),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                ops.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                                cmp3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false,
                                Optional.of(strictOptions)))
                        .status());

        assertEquals(0, host.beginEditCalls, "No GroupUndo transaction may open on ID conflict");
        assertEquals(0, host.resetTextureInputCalls);
    }

    @Test
    void rejectsMissingArtMeshModelImageBindingBeforeBeginEdit() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("missing_img.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        // ArtMesh references missing-guid (not in package modelImages and not in target CTextureManager)
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakeArtMesh("ArtMeshBroken", "missing-guid")),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());

        EditorCommandResult result = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertEquals(0, host.beginEditCalls, "Missing image binding must reject before beginEdit");
        assertEquals(0, host.atlasRebuildCalls);
        assertEquals(0, host.resetTextureInputCalls);
    }

    @Test
    void rollsBackAtomicallyAndRestoresSelectionOnAtlasRebuildOrRemapFailure() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("fault.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        FakePart initialSelected = host.parts.get(0);
        host.selector.selected.add(initialSelected);
        int initialObjectCount = host.objects.size();

        // 1. Fault injection during TextureManagerHandler.rebuildAtlases
        host.throwOnAtlasRebuild = true;
        FakeModelImage img = new FakeModelImage("img-fail", "GroupA", "L1");
        FakeTextureAtlas atlas = new FakeTextureAtlas("atlas-fail", List.of(new FakeAtlasEntry("img-fail")));
        host.nextDeserialized = new FakePartExportData(
                List.of(
                        new FakePart("PartShouldRollback", List.of()),
                        new FakeArtMesh("MeshShouldRollback", "img-fail")),
                List.of(),
                List.of(),
                List.of(),
                new LinkedHashMap<>(Map.of("img-fail", img)),
                Map.of(),
                new LinkedHashMap<>(Map.of("atlas-fail", atlas)),
                List.of());

        EditorCommandResult atlasFailed = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.FAILED, atlasFailed.status());
        assertEquals(1, host.beginEditCalls);
        assertEquals(1, host.groupUndoUndoCalls, "GroupUndo.undo() must run on atlas rebuild failure");
        assertEquals(1, host.endEditCancelCalls, "editMode.endEdit(true, null) must cancel the failed edit");
        assertEquals(0, host.endEditCommitCalls);
        assertEquals(0, host.resetTextureInputCalls);
        assertEquals(initialObjectCount, host.objects.size(), "Model objects must be restored after rollback");
        assertEquals(List.of(initialSelected), host.selector.selected, "Prior selection must be restored");

        // 2. Fault injection during reference remapping (CGlueSource target resolution)
        host.throwOnAtlasRebuild = false;
        host.throwOnResolveDrawableGuid = true;
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartGlueRollback", List.of()), new FakeGlue("GlueBroken", "meshA", "meshB")),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());

        EditorCommandResult remapFailed = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.FAILED, remapFailed.status());
        assertEquals(2, host.beginEditCalls);
        assertEquals(2, host.groupUndoUndoCalls, "GroupUndo.undo() must run on reference remapping failure");
        assertEquals(2, host.endEditCancelCalls);
        assertEquals(0, host.endEditCommitCalls);
        assertEquals(initialObjectCount, host.objects.size());
        assertEquals(List.of(initialSelected), host.selector.selected);
    }

    @Test
    void remapsAliasReferencesOn5305AndSucceedsWithoutAliasSelectorsOn5203() throws Exception {
        Path cmp3 = tempDir.resolve("alias.cmp3");
        Files.writeString(cmp3, "cmp3-payload");

        // 5.3.05: CAliasSource selectors present -> remaps existing reference and clears dangling reference
        FakePartPackageHost host53 = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops53 = host53.ops("5.3.05", true, false, true);
        FakePart targetInPkg = new FakePart("PartAliased", List.of());
        FakeAlias validAlias = new FakeAlias("AliasValid", targetInPkg.guid);
        FakeAlias danglingAlias = new FakeAlias("AliasDangling", "nonexistent-guid");
        host53.nextXmlVersion = "50300";
        host53.nextDeserialized = new FakePartExportData(
                List.of(targetInPkg, validAlias, danglingAlias),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        EditorCommandResult res53 = ops53.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, res53.status());
        assertEquals(targetInPkg.guid, validAlias.referenceObjectGuid);
        assertNull(danglingAlias.referenceObjectGuid);

        // 5.2.03: CAliasSource selectors absent -> import still succeeds cleanly
        FakePartPackageHost host52 = new FakePartPackageHost(50203);
        VerifiedTypedEditorCommandOperations ops52 = host52.ops("5.2.03", true, false, false);
        host52.nextXmlVersion = "50200";
        host52.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartV52", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        EditorCommandResult res52 = ops52.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, res52.status());
        assertEquals(1, host52.endEditCommitCalls);
    }

    @Test
    void inspectsCompatibleAndIncompatiblePackagesWithoutMutatingHost() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("inspect.cmp3");
        Files.writeString(cmp3, "cmp3-payload");

        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartRibbon", List.of()), new FakeArtMesh("ArtMeshRibbon", "img1")),
                List.of(new FakeParam("ParamRibbonX")),
                List.of(new FakeDeformer("WarpRibbon")),
                List.of(new FakeParam("ParamRibbonY")),
                Map.of("img1", new FakeModelImage("img1", "G", "L")),
                Map.of("raw1", "data"),
                Map.of("atlas1", new FakeTextureAtlas("atlas1", List.of())),
                List.of("Brush1"));

        PartPackageSummary compatible = ops.inspectModelPartPackage(cmp3);
        assertTrue(compatible.compatibleWithHost());
        assertEquals(50300L, compatible.formatBuildVersion());
        assertEquals(50305, compatible.hostFormatBuildVersion());
        assertEquals(2, compatible.objectCount());
        assertEquals(1, compatible.partCount());
        assertEquals(1, compatible.deformerCount());
        assertEquals(2, compatible.parameterCount());
        assertEquals(1, compatible.modelImageCount());
        assertEquals(1, compatible.rawImageCount());
        assertEquals(1, compatible.textureAtlasCount());
        assertEquals(1, compatible.brushCount());
        assertEquals(List.of(new PartId("PartRibbon")), compatible.partIds());
        assertEquals(List.of("ParamRibbonX", "ParamRibbonY"), compatible.parameterIds());
        assertEquals(0, host.beginEditCalls);

        // Incompatible higher-version package returns compatibleWithHost=false without deserializing
        host.deserializeCalls = 0;
        host.nextXmlVersion = "60000";
        PartPackageSummary incompatible = ops.inspectModelPartPackage(cmp3);
        assertFalse(incompatible.compatibleWithHost());
        assertEquals(60000L, incompatible.formatBuildVersion());
        assertEquals(50305, incompatible.hostFormatBuildVersion());
        assertEquals(0, incompatible.objectCount());
        assertEquals(0, host.deserializeCalls);
    }

    @Test
    void failsClosedOnMissingOrCorruptFormatVersionHeaders() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("corrupt.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNew", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());

        List<byte[]> invalidXmlPayloads = new ArrayList<>();
        invalidXmlPayloads.add("<PartExportData/>".getBytes(StandardCharsets.UTF_8));
        invalidXmlPayloads.add(
                "<PartExportData file_format_version=\"not-a-number\"/>".getBytes(StandardCharsets.UTF_8));
        invalidXmlPayloads.add("<PartExportData file_format_version=\"-5\"/>".getBytes(StandardCharsets.UTF_8));
        invalidXmlPayloads.add("<<<malformed-xml".getBytes(StandardCharsets.UTF_8));
        invalidXmlPayloads.add(new byte[0]);
        invalidXmlPayloads.add(null);

        for (byte[] xmlBytes : invalidXmlPayloads) {
            host.nextXmlBytesOverride = xmlBytes;
            host.useRawXmlBytesOverride = true;
            host.deserializeCalls = 0;
            host.beginEditCalls = 0;
            int closesBefore = host.archiveReaderCloseCalls;

            EditorCommandResult importResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                    cmp3,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorModelPartPackageImportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.REJECTED, importResult.status());
            assertEquals(0, host.deserializeCalls);
            assertEquals(0, host.beginEditCalls);
            assertEquals(closesBefore + 1, host.archiveReaderCloseCalls);

            PartPackageSummary summary = ops.inspectModelPartPackage(cmp3);
            assertFalse(summary.compatibleWithHost());
            assertEquals(-1L, summary.formatBuildVersion());
            assertEquals(50305, summary.hostFormatBuildVersion());
            assertEquals(0, host.deserializeCalls);
            assertEquals(closesBefore + 2, host.archiveReaderCloseCalls);
        }

        // Archive reader construction failure also fails closed
        host.throwOnArchiveOpen = true;
        host.deserializeCalls = 0;
        EditorCommandResult openFailed = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.REJECTED, openFailed.status());
        assertEquals(0, host.deserializeCalls);
        PartPackageSummary openFailedSummary = ops.inspectModelPartPackage(cmp3);
        assertFalse(openFailedSummary.compatibleWithHost());
        assertEquals(-1L, openFailedSummary.formatBuildVersion());
        assertEquals(0, host.deserializeCalls);
    }

    @Test
    void failsClosedWhenTargetParentSpecifiedWithoutSelectionSelectorsOrSelector() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations opsWithoutSelection = host.ops("5.3.05", false);

        Path cmp3 = tempDir.resolve("target.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNew", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());

        // With targetParentPartId and missing selection selectors -> UNAVAILABLE before deserialization
        EditorCommandResult unavailable = opsWithoutSelection.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.UNAVAILABLE, unavailable.status());
        assertEquals(0, host.deserializeCalls);
        assertEquals(0, host.beginEditCalls);

        // Without targetParentPartId, missing selection selectors still allow import
        EditorCommandResult withoutTarget = opsWithoutSelection.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, withoutTarget.status());
        assertEquals(1, host.beginEditCalls);

        // With selection selectors present but editMode.getSelector() returning null -> FAILED
        VerifiedTypedEditorCommandOperations opsWithSelection = host.ops("5.3.05", true);
        host.returnNullSelector = true;
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNew2", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        EditorCommandResult nullSelector = opsWithSelection.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.FAILED, nullSelector.status());
        assertEquals(1, host.beginEditCalls);
    }

    @Test
    void restoresSelectionSafelyForNonListReturnsAndFailsClosedOnUnrecognizedSelection() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true, true, true);

        Path cmp3 = tempDir.resolve("selection.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        FakePart initialSelected = host.parts.get(0);
        host.selector.selected.add(initialSelected);

        // Non-List Collection (LinkedHashSet) is safely snapshotted and restored
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNewSet", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        host.selector.customSelectedReturn = new LinkedHashSet<>(List.of(initialSelected));
        host.selector.useCustomSelectedReturn = true;
        EditorCommandResult setResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.EXECUTED, setResult.status());
        assertEquals(List.of("PartHair"), host.selectionDuringImport);
        assertEquals(List.of(initialSelected), host.selector.selected);

        // Null return is safely treated as empty prior selection (cleared after import)
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNewNull", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        host.selector.customSelectedReturn = null;
        EditorCommandResult nullResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.EXECUTED, nullResult.status());
        assertTrue(host.selector.selected.isEmpty());

        // Unrecognized non-iterable return fails closed without mutating selection or importing
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartNewBad", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        host.selector.selected.add(initialSelected);
        host.selector.customSelectedReturn = new Object();
        int beginsBefore = host.beginEditCalls;
        EditorCommandResult badSelection = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorModelPartPackageImportOptions(
                        Optional.of(new PartId("PartHair")),
                        EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE))));
        assertEquals(EditorCommandResult.Status.FAILED, badSelection.status());
        assertEquals(beginsBefore, host.beginEditCalls);
        assertEquals(List.of(initialSelected), host.selector.selected);
    }

    @Test
    void logsDiagnosticAndRetainsReasonWhenAssertionErrorOccursDuringImport() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("assertion_failure.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        FakeModelImage img = new FakeModelImage("img-assert", "GroupA", "L1");
        FakeTextureAtlas atlas = new FakeTextureAtlas("atlas-assert", List.of(new FakeAtlasEntry("img-assert")));
        host.throwAssertionErrorOnAtlasRebuild = true;
        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartAssert", List.of()), new FakeArtMesh("MeshAssert", "img-assert")),
                List.of(),
                List.of(),
                List.of(),
                new LinkedHashMap<>(Map.of("img-assert", img)),
                Map.of(),
                new LinkedHashMap<>(Map.of("atlas-assert", atlas)),
                List.of());

        List<LogRecord> records = new ArrayList<>();
        Logger logger = Logger.getLogger(VerifiedPartPackageImportOrchestrator.class.getName());
        Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        logger.addHandler(capture);
        try {
            // 1. Host call-site AssertionError (wrapped by VerifiedMethodCallSite into VerifiedAccessException)
            EditorCommandResult hostResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                    cmp3,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorModelPartPackageImportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.FAILED, hostResult.status());
            assertEquals(1, host.groupUndoUndoCalls);
            assertEquals(1, host.endEditCancelCalls);
            assertFalse(host.nextDeserialized.isConsumed(), "Failed import must not mark package consumed");

            // 2. Direct AssertionError thrown inside orchestrator collection iteration
            host.throwAssertionErrorOnAtlasRebuild = false;
            FakeTextureAtlas directAssertAtlas = new FakeTextureAtlas("atlas-direct", List.of()) {
                @Override
                public ArrayList<FakeAtlasEntry> getModelImages() {
                    return new ArrayList<>(List.of(new FakeAtlasEntry("img-assert"))) {
                        @Override
                        public boolean removeIf(final java.util.function.Predicate<? super FakeAtlasEntry> filter) {
                            throw new AssertionError("Simulated direct assertion failure");
                        }
                    };
                }
            };
            host.nextDeserialized = new FakePartExportData(
                    List.of(
                            new FakePart("PartDirectAssert", List.of()),
                            new FakeArtMesh("MeshDirectAssert", "img-assert")),
                    List.of(),
                    List.of(),
                    List.of(),
                    new LinkedHashMap<>(Map.of("img-assert", img)),
                    Map.of(),
                    new LinkedHashMap<>(Map.of("atlas-direct", directAssertAtlas)),
                    List.of());
            EditorCommandResult directResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                    cmp3,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorModelPartPackageImportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.FAILED, directResult.status());
            assertEquals(2, host.groupUndoUndoCalls);
            assertEquals(2, host.endEditCancelCalls);
            assertFalse(host.nextDeserialized.isConsumed(), "Failed import must not mark package consumed");
        } finally {
            logger.removeHandler(capture);
        }

        assertTrue(
                records.stream()
                        .anyMatch(r -> r.getLevel().intValue() >= Level.WARNING.intValue()
                                && r.getMessage() != null
                                && r.getMessage().contains("VerifiedAccessException")
                                && r.getMessage().contains("texture-handler-rebuild-atlases")
                                && r.getThrown() != null),
                "Orchestrator must log WARNING with failing host alias on VerifiedAccessException");
        assertTrue(
                records.stream()
                        .anyMatch(r -> r.getLevel().intValue() >= Level.WARNING.intValue()
                                && r.getMessage() != null
                                && r.getMessage().contains("AssertionError")
                                && r.getMessage().contains("Simulated direct assertion failure")
                                && r.getThrown() instanceof AssertionError),
                "Orchestrator must log WARNING with exception class, message, and cause on direct AssertionError");
    }

    @Test
    void doesNotMarkPackageConsumedWhenRemapperOrBeginEditFailsAndAllowsRetry() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("retry.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        // 1. Remapper construction failure leaves consumed=false so retry succeeds
        FakePartExportData pkgA = new FakePartExportData(
                List.of(new FakePart("PartRetryRemapper", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        host.nextDeserialized = pkgA;
        host.throwOnRemapperCreate = true;

        EditorCommandResult remapperFailed = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.FAILED, remapperFailed.status());
        assertFalse(pkgA.isConsumed(), "Remapper creation failure must not mark package consumed");
        assertEquals(0, host.beginEditCalls);

        host.throwOnRemapperCreate = false;
        EditorCommandResult remapperRetried = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, remapperRetried.status());
        assertTrue(pkgA.isConsumed(), "Successful import must mark package consumed");

        // 2. beginEdit returning null leaves consumed=false so retry succeeds
        FakePartExportData pkgB = new FakePartExportData(
                List.of(new FakePart("PartRetryBeginEdit", List.of())),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());
        host.nextDeserialized = pkgB;
        host.returnNullBeginEdit = true;

        EditorCommandResult beginFailed = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.FAILED, beginFailed.status());
        assertFalse(pkgB.isConsumed(), "beginEdit failure must not mark package consumed");

        host.returnNullBeginEdit = false;
        EditorCommandResult beginRetried = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, beginRetried.status());
        assertTrue(pkgB.isConsumed(), "Successful retry after beginEdit failure must mark package consumed");
    }

    @Test
    void refusesToMutateSharedIdTableInstanceAndRollsBackWithoutLeakingIds() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        FakeIdTable sharedLiveTable = new FakeIdTable();
        sharedLiveTable.add("PartHead");
        sharedLiveTable.add("PartHair");
        host.sharedIdTable = sharedLiveTable;

        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Path cmp3 = tempDir.resolve("shared_id_table.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        host.nextDeserialized = new FakePartExportData(
                List.of(new FakePart("PartMustNotLeak", List.of())),
                List.of(),
                List.of(new FakeDeformer("DeformerMustNotLeak")),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());

        EditorCommandResult result = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.FAILED, result.status());
        assertEquals(1, host.groupUndoUndoCalls);
        assertEquals(1, host.endEditCancelCalls);
        assertFalse(
                sharedLiveTable.contains("PartMustNotLeak"),
                "Package object ID must not leak into shared host ID table");
        assertFalse(
                sharedLiveTable.contains("DeformerMustNotLeak"),
                "Package deformer ID must not leak into shared host ID table");
    }

    @Test
    void handlesUnresolvedClipMaskGuidsFailFastUnderStrictPolicyAndLogsUnderMergePolicy() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        host.textureManager.modelImages.put("img-clip", new FakeModelImage("img-clip", "G", "L"));
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path cmp3 = tempDir.resolve("clip_mask.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        EditorModelPartPackageImportOptions strictOptions = new EditorModelPartPackageImportOptions(
                Optional.empty(), EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT);
        int initialObjectCount = host.objects.size();

        // 1. ArtMesh with unresolved clip mask GUID fails fast and rolls back under FAIL_ON_ID_CONFLICT
        FakeArtMesh meshWithBrokenClip = new FakeArtMesh("ArtMeshClipBroken", "img-clip");
        meshWithBrokenClip.clipGuids.add("missing-clip-mesh-guid");
        host.nextDeserialized = new FakePartExportData(
                List.of(meshWithBrokenClip), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());
        EditorCommandResult meshStrictResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(strictOptions)));
        assertEquals(EditorCommandResult.Status.FAILED, meshStrictResult.status());
        assertEquals(1, host.groupUndoUndoCalls);
        assertEquals(1, host.endEditCancelCalls);
        assertEquals(initialObjectCount, host.objects.size());

        // 2. ArtPath with unresolved clip mask GUID fails fast and rolls back under FAIL_ON_ID_CONFLICT
        FakeArtPath pathWithBrokenClip = new FakeArtPath("ArtPathClipBroken");
        pathWithBrokenClip.clipGuids.add("missing-clip-path-guid");
        host.nextDeserialized = new FakePartExportData(
                List.of(pathWithBrokenClip), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());
        EditorCommandResult pathStrictResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(strictOptions)));
        assertEquals(EditorCommandResult.Status.FAILED, pathStrictResult.status());
        assertEquals(2, host.groupUndoUndoCalls);
        assertEquals(2, host.endEditCancelCalls);
        assertEquals(initialObjectCount, host.objects.size());

        // 3. Under MERGE_COMPATIBLE, unresolved clip mask GUID logs a WARNING diagnostic instead of silently dropping
        FakeArtMesh meshMergeClip = new FakeArtMesh("ArtMeshClipMerge", "img-clip");
        meshMergeClip.clipGuids.add("missing-clip-merge-guid");
        host.nextDeserialized = new FakePartExportData(
                List.of(meshMergeClip), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());
        List<LogRecord> remapperLogs = new ArrayList<>();
        Logger remapperLogger =
                Logger.getLogger("dev.turboism.adapter.cubism.command.export.VerifiedPartPackageReferenceRemapper");
        Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                remapperLogs.add(record);
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        remapperLogger.addHandler(capture);
        try {
            EditorCommandResult mergeResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                    cmp3,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorModelPartPackageImportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, mergeResult.status());
            assertTrue(meshMergeClip.clipGuids.isEmpty(), "Unresolved clip GUID dropped under MERGE_COMPATIBLE");
        } finally {
            remapperLogger.removeHandler(capture);
        }
        assertTrue(
                remapperLogs.stream()
                        .anyMatch(r -> r.getLevel().intValue() >= Level.WARNING.intValue()
                                && r.getMessage() != null
                                && r.getMessage().contains("missing-clip-merge-guid")),
                "Unresolved clipping mask drop under MERGE_COMPATIBLE must emit a WARNING diagnostic");
    }

    @Test
    void cachesHostGuidIndicesAndDeduplicatesObjectSetupDuringExternalReferenceRemap() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        host.textureManager.modelImages.put("img-cache", new FakeModelImage("img-cache", "G", "L"));

        // Populate host model with multiple ArtMeshes, ArtPaths, and an object with a null GUID.
        List<FakeArtMesh> hostMeshes = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            FakeArtMesh hostMesh = new FakeArtMesh("HostMesh_" + i, "img-cache");
            hostMeshes.add(hostMesh);
            host.objects.add(hostMesh);
        }
        List<FakeArtPath> hostPaths = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            FakeArtPath hostPath = new FakeArtPath("HostPath_" + i);
            hostPaths.add(hostPath);
            host.objects.add(hostPath);
        }
        FakeArtMesh hostMeshWithNullGuid = new FakeArtMesh("HostMeshNullGuid", "img-cache");
        hostMeshWithNullGuid.guid = null;
        host.objects.add(hostMeshWithNullGuid);

        // Build imported objects referencing multiple external host GUIDs using distinct String instances.
        List<Object> copyObjects = new ArrayList<>();
        List<FakeArtMesh> importedMeshes = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            FakeArtMesh importedMesh = new FakeArtMesh("ImportedMesh_" + i, "img-cache");
            for (int c = 0; c < 4; c++) {
                String canonical = hostMeshes.get((i + c) % hostMeshes.size()).guid;
                importedMesh.clipGuids.add(new String(canonical));
            }
            importedMeshes.add(importedMesh);
            copyObjects.add(importedMesh);
        }
        List<FakeArtPath> importedPaths = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            FakeArtPath importedPath = new FakeArtPath("ImportedPath_" + i);
            for (int c = 0; c < 3; c++) {
                String canonical = hostPaths.get((i + c) % hostPaths.size()).guid;
                importedPath.clipGuids.add(new String(canonical));
            }
            importedPaths.add(importedPath);
            copyObjects.add(importedPath);
        }
        List<FakeAlias> importedAliases = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String canonical = hostMeshes.get(i % hostMeshes.size()).guid;
            FakeAlias alias = new FakeAlias("ImportedAlias_" + i, new String(canonical));
            importedAliases.add(alias);
            copyObjects.add(alias);
        }

        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Path cmp3 = tempDir.resolve("external_refs.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";
        host.nextDeserialized = new FakePartExportData(
                copyObjects, List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());

        EditorCommandResult result = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());

        // Each host collection is fetched at most once across all drawables, clip masks, and aliases.
        assertEquals(1, host.modelAllArtMeshesCalls, "getAllArtMeshes must be fetched once per import");
        assertEquals(1, host.modelAllArtPathsCalls, "getAllArtPaths must be fetched once per import");
        assertEquals(1, host.modelAllObjectsCalls, "getAllObjects must be fetched once per import");

        // Each host object's getGuid is only called linearly (1x existingGuids + 1x type index + 1x allObjects index).
        for (FakeArtMesh hostMesh : hostMeshes) {
            assertEquals(3, hostMesh.getGuidCalls, "Host ArtMesh getGuid must not scale with D * C or A");
        }
        for (FakeArtPath hostPath : hostPaths) {
            assertEquals(3, hostPath.getGuidCalls, "Host ArtPath getGuid must not scale with D * C or A");
        }

        // Remapped references resolve to the canonical host GUID instance.
        for (int i = 0; i < importedMeshes.size(); i++) {
            FakeArtMesh importedMesh = importedMeshes.get(i);
            assertEquals(4, importedMesh.clipGuids.size());
            for (int c = 0; c < 4; c++) {
                String canonical = hostMeshes.get((i + c) % hostMeshes.size()).guid;
                assertSame(canonical, importedMesh.clipGuids.get(c));
            }
            assertEquals(1, importedMesh.setupCalls, "Each imported ArtMesh must run setup exactly once");
        }
        for (int i = 0; i < importedPaths.size(); i++) {
            FakeArtPath importedPath = importedPaths.get(i);
            assertEquals(3, importedPath.clipGuids.size());
            for (int c = 0; c < 3; c++) {
                String canonical = hostPaths.get((i + c) % hostPaths.size()).guid;
                assertSame(canonical, importedPath.clipGuids.get(c));
            }
            assertEquals(1, importedPath.setupCalls, "Each imported ArtPath must run setup exactly once");
        }
        for (int i = 0; i < importedAliases.size(); i++) {
            FakeAlias alias = importedAliases.get(i);
            String canonical = hostMeshes.get(i % hostMeshes.size()).guid;
            assertSame(canonical, alias.referenceObjectGuid);
            assertEquals(1, alias.setupCalls, "Each imported Alias must run setup exactly once");
        }
        assertEquals(copyObjects.size(), host.objectSetupCalls, "Total setup calls must equal copyObjects.size()");
        assertEquals(1, host.modelReinitCalls, "reinitModelInstance must run once when wrapRootDeformer returns null");
    }

    @Test
    void selfContainedPartPackageSkipsHostListFetchesAndReinitFollowsWrapRootDeformerResult() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        host.textureManager.modelImages.put("img-self", new FakeModelImage("img-self", "G", "L"));
        host.objects.add(new FakeArtMesh("HostExistingMesh", "img-self"));
        host.objects.add(new FakeArtPath("HostExistingPath"));

        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Path cmp3 = tempDir.resolve("self_contained.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        // 1. Self-contained package with wrapRootDeformer returning null: 0 host list fetches, 1 reinitModelInstance.
        FakeArtMesh maskMesh = new FakeArtMesh("PkgMaskMesh", "img-self");
        FakeArtMesh clippedMesh = new FakeArtMesh("PkgClippedMesh", "img-self");
        clippedMesh.clipGuids.add(maskMesh.guid);
        FakeArtPath maskPath = new FakeArtPath("PkgMaskPath");
        FakeArtPath clippedPath = new FakeArtPath("PkgClippedPath");
        clippedPath.clipGuids.add(maskPath.guid);
        FakeAlias internalAlias = new FakeAlias("PkgInternalAlias", maskMesh.guid);
        List<Object> firstCopyObjects = List.of(maskMesh, clippedMesh, maskPath, clippedPath, internalAlias);
        host.nextDeserialized = new FakePartExportData(
                firstCopyObjects, List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());

        EditorCommandResult firstResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, firstResult.status());
        assertEquals(0, host.modelAllArtMeshesCalls, "Self-contained import must not call getAllArtMeshes");
        assertEquals(0, host.modelAllArtPathsCalls, "Self-contained import must not call getAllArtPaths");
        assertEquals(0, host.modelAllObjectsCalls, "Self-contained import must not call getAllObjects");
        assertEquals(firstCopyObjects.size(), host.objectSetupCalls);
        assertEquals(1, host.modelReinitCalls);

        // 2. When wrapRootDeformer returns a non-null root deformer, a second reinitModelInstance is invoked.
        host.modelReinitCalls = 0;
        host.objectSetupCalls = 0;
        host.wrapRootDeformerResult = new FakeDeformer("WrappedRootDeformer");
        FakeArtMesh wrappedMesh = new FakeArtMesh("WrappedMesh", "img-self");
        host.nextDeserialized = new FakePartExportData(
                List.of(wrappedMesh), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());

        EditorCommandResult wrappedResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(EditorModelPartPackageImportOptions.defaults())));
        assertEquals(EditorCommandResult.Status.EXECUTED, wrappedResult.status());
        assertEquals(1, wrappedMesh.setupCalls);
        assertEquals(1, host.objectSetupCalls);
        assertEquals(
                2,
                host.modelReinitCalls,
                "reinitModelInstance must run twice when wrapRootDeformer creates a wrapper root deformer");
    }

    @Test
    void cachesHostListOnMultipleUnresolvedClipMasksUnderStrictRollbackAndMergeWarning() throws Exception {
        FakePartPackageHost host = new FakePartPackageHost(50305);
        host.textureManager.modelImages.put("img-unres", new FakeModelImage("img-unres", "G", "L"));
        for (int i = 0; i < 5; i++) {
            host.objects.add(new FakeArtMesh("HostUnresMesh_" + i, "img-unres"));
        }
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");
        Path cmp3 = tempDir.resolve("unresolved_multi.cmp3");
        Files.writeString(cmp3, "cmp3-payload");
        host.nextXmlVersion = "50300";

        // 1. FAIL_ON_ID_CONFLICT fails fast and rolls back on first unresolved clip mask with 1 host list fetch.
        FakeArtMesh strictMesh = new FakeArtMesh("StrictMesh", "img-unres");
        strictMesh.clipGuids.add("missing-strict-1");
        strictMesh.clipGuids.add("missing-strict-2");
        host.nextDeserialized = new FakePartExportData(
                List.of(strictMesh), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());
        EditorModelPartPackageImportOptions strictOptions = new EditorModelPartPackageImportOptions(
                Optional.empty(), EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT);
        EditorCommandResult strictResult = ops.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                cmp3,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(strictOptions)));
        assertEquals(EditorCommandResult.Status.FAILED, strictResult.status());
        assertEquals(1, host.groupUndoUndoCalls);
        assertEquals(1, host.endEditCancelCalls);
        assertEquals(1, host.modelAllArtMeshesCalls);

        // 2. MERGE_COMPATIBLE drops multiple unresolved clip masks across multiple meshes with only 1 host list fetch.
        host.modelAllArtMeshesCalls = 0;
        FakeArtMesh mergeMeshA = new FakeArtMesh("MergeMeshA", "img-unres");
        mergeMeshA.clipGuids.add("missing-merge-a1");
        mergeMeshA.clipGuids.add("missing-merge-a2");
        FakeArtMesh mergeMeshB = new FakeArtMesh("MergeMeshB", "img-unres");
        mergeMeshB.clipGuids.add("missing-merge-b1");
        mergeMeshB.clipGuids.add("missing-merge-b2");
        host.nextDeserialized = new FakePartExportData(
                List.of(mergeMeshA, mergeMeshB),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of());

        List<LogRecord> remapperLogs = new ArrayList<>();
        Logger remapperLogger =
                Logger.getLogger("dev.turboism.adapter.cubism.command.export.VerifiedPartPackageReferenceRemapper");
        Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                remapperLogs.add(record);
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        remapperLogger.addHandler(capture);
        try {
            EditorCommandResult mergeResult = ops.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                    cmp3,
                    EditorOverwritePolicy.REJECT_EXISTING,
                    false,
                    Optional.of(EditorModelPartPackageImportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, mergeResult.status());
        } finally {
            remapperLogger.removeHandler(capture);
        }
        assertEquals(1, host.modelAllArtMeshesCalls, "Unresolved clip masks must still fetch getAllArtMeshes once");
        assertTrue(mergeMeshA.clipGuids.isEmpty());
        assertTrue(mergeMeshB.clipGuids.isEmpty());
        assertEquals(
                4,
                remapperLogs.stream()
                        .filter(r -> r.getLevel().intValue() >= Level.WARNING.intValue()
                                && r.getMessage() != null
                                && r.getMessage().contains("missing-merge-"))
                        .count(),
                "Each unresolved clipping mask drop under MERGE_COMPATIBLE must emit a WARNING");
    }

    // ---- Synthetic Cubism Host Fixture ----

    public static final class FakePartPackageHost {
        static FakePartPackageHost ACTIVE;
        static final AtomicInteger GUID_SEQ = new AtomicInteger(1);

        final int hostBuildVersion;
        final FakePart rootPart = new FakePart("PartRoot", List.of());
        final List<FakePart> parts = new ArrayList<>();
        final List<FakeControllable> objects = new ArrayList<>();
        final List<FakeParam> parameters = new ArrayList<>();
        final FakeTextureManager textureManager = new FakeTextureManager();
        final FakeModelHandler modelHandler = new FakeModelHandler();
        final FakeBrushSetting brushSetting = new FakeBrushSetting();
        final FakeModelSource modelSource =
                new FakeModelSource(rootPart, parts, objects, parameters, textureManager, modelHandler, brushSetting);
        final FakeModel model = new FakeModel(objects);
        final FakeSelector selector = new FakeSelector();
        final FakeModelingDoc modelingDoc = new FakeModelingDoc(modelSource, "doc-guid-target");
        final FakeEditMode editMode = new FakeEditMode(selector, model, modelingDoc);
        final FakeModelingView modelingView = new FakeModelingView(modelingDoc);
        final FakeApp app = new FakeApp(this, modelingView, editMode);

        List<String> lastExportedPartIds = List.of();
        List<String> selectionDuringImport = List.of();
        String nextXmlVersion = "50300";
        byte[] nextXmlBytesOverride;
        boolean useRawXmlBytesOverride;
        boolean throwOnArchiveOpen;
        boolean throwOnAtlasRebuild;
        boolean throwAssertionErrorOnAtlasRebuild;
        boolean throwOnResolveDrawableGuid;
        boolean throwOnRemapperCreate;
        boolean returnNullBeginEdit;
        boolean returnNullSelector;
        FakeIdTable sharedIdTable;
        boolean lastCreateRanOnEdt;
        boolean lastSerializeRanOnEdt;
        FakePartExportData nextDeserialized;
        FakeGroupUndo lastGroupUndo;
        int deserializeCalls;
        int legacyCompanionImportCalls;
        int beginEditCalls;
        int endEditCommitCalls;
        int endEditCancelCalls;
        int groupUndoUndoCalls;
        int atlasRebuildCalls;
        int resetTextureInputCalls;
        int archiveReaderCloseCalls;
        int modelReinitCalls;
        int modelAllArtMeshesCalls;
        int modelAllArtPathsCalls;
        int modelAllObjectsCalls;
        int controllableGetGuidCalls;
        int objectSetupCalls;
        Object wrapRootDeformerResult;

        FakePartPackageHost(final int hostBuildVersion) {
            this.hostBuildVersion = hostBuildVersion;
            FakePart hair = new FakePart("PartHair", List.of());
            FakePart head = new FakePart("PartHead", List.of(hair));
            parts.add(head);
            parts.add(hair);
            objects.add(head);
            objects.add(hair);
            ACTIVE = this;
        }

        VerifiedTypedEditorCommandOperations ops(final String version) {
            return ops(version, true, false, true);
        }

        VerifiedTypedEditorCommandOperations ops(final String version, final boolean includeSelectionSelectors) {
            return ops(version, includeSelectionSelectors, false, true);
        }

        VerifiedTypedEditorCommandOperations ops(
                final String version,
                final boolean includeSelectionSelectors,
                final boolean objectSelectedReturn,
                final boolean includeAliasSelectors) {
            final List<StaticSelector> s = new ArrayList<>();
            s.add(sm(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    FakeApp.class,
                    "getInstance",
                    "()" + desc(FakeApp.class)));
            s.add(m(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    FakeApp.class,
                    "getCurrentViewContext",
                    "()" + desc(FakeModelingView.class)));
            s.add(c(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, FakeModelingView.class));
            s.add(m(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                    FakeModelingView.class,
                    "getDocument",
                    "()" + desc(FakeModelingDoc.class)));
            s.add(m(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                    FakeModelingDoc.class,
                    "getModelSource",
                    "()" + desc(FakeModelSource.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_OBJECTS,
                    FakeModelSource.class,
                    "getAllObjects",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_PARTS,
                    FakeModelSource.class,
                    "getAllParts",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_PARAMETERS,
                    FakeModelSource.class,
                    "getAllParameters",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_ROOT_PART,
                    FakeModelSource.class,
                    "getRootPart",
                    "()" + desc(FakePart.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_HANDLER,
                    FakeModelSource.class,
                    "getHandler",
                    "()" + desc(FakeModelHandler.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.MODEL_HANDLER_ID_TABLE,
                    FakeModelHandler.class,
                    "getIdTable",
                    "()" + desc(FakeIdTable.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_ID,
                    FakeControllable.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_GUID,
                    FakeControllable.class,
                    "getGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PARAM_GET_ID,
                    FakeParam.class,
                    "getId",
                    "()Ljava/lang/String;"));

            // Existing part package selectors
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_CONSTANTS_INSTANCE,
                    FakeConstants.class,
                    "INSTANCE",
                    desc(FakeConstants.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_FILE_EXTENSION,
                    FakeConstants.class,
                    "getFileExtension",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_FORMAT_VERSION,
                    FakeConstants.class,
                    "getFormatVersion",
                    "()I"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_APP_CURRENT_EDIT_MODE,
                    FakeApp.class,
                    "getCurrentEditMode",
                    "()" + desc(FakeEditMode.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_APP_RESET_TEXTURE_INPUT,
                    FakeApp.class,
                    "command_resetTextureInput",
                    "()V"));
            s.add(c(VerifiedEditorFileCommandOperations.PART_PACKAGE_EDIT_MODE_MAIN, FakeEditMode.class));
            if (includeSelectionSelectors) {
                s.add(m(
                        VerifiedEditorFileCommandOperations.PART_PACKAGE_EDIT_MODE_SELECTOR,
                        FakeEditMode.class,
                        "getSelector",
                        "()" + desc(FakeSelector.class)));
                s.add(m(
                        VerifiedEditorFileCommandOperations.PART_PACKAGE_SELECTOR_SELECTED_OBJECTS,
                        FakeSelector.class,
                        objectSelectedReturn ? "getSelectedObjectsRaw" : "getSelectedObjects",
                        objectSelectedReturn ? "()Ljava/lang/Object;" : "()Ljava/util/List;"));
                s.add(m(
                        VerifiedEditorFileCommandOperations.PART_PACKAGE_SELECTOR_CLEAR,
                        FakeSelector.class,
                        "clear",
                        "()V"));
                s.add(m(
                        VerifiedEditorFileCommandOperations.PART_PACKAGE_SELECTOR_ADD,
                        FakeSelector.class,
                        "add",
                        "(Ljava/lang/Object;I)V"));
            }
            s.add(c(VerifiedEditorFileCommandOperations.PART_PACKAGE_PART_SOURCE, FakePart.class));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_PART_ALL_DESCENDANTS,
                    FakePart.class,
                    "getAllDescendant",
                    "(Z)Ljava/util/List;"));
            s.add(c(VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_CLASS, FakePartExportData.class));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_COMPANION,
                    FakePartExportData.class,
                    "Companion",
                    desc(FakePartExportCompanion.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_COMPANION_EXPORT,
                    FakePartExportCompanion.class,
                    "create",
                    "(" + desc(FakeEditMode.class) + desc(FakeModelSource.class) + "Ljava/util/List;)"
                            + desc(FakePartExportData.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_COMPANION_IMPORT,
                    FakePartExportCompanion.class,
                    "importData",
                    "(" + desc(FakeEditMode.class) + desc(FakeModelSource.class) + desc(FakePartExportData.class)
                            + desc(FakeClipboardContext.class) + ")V"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_COPY_OBJECTS,
                    FakePartExportData.class,
                    "getCopyObjects",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_PARAMS_COPIED,
                    FakePartExportData.class,
                    "getParamsCopied",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_TARGET_DEFORMERS,
                    FakePartExportData.class,
                    "getTargetDeformers",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                    FakePartExportData.class,
                    "getParamsDeformers",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_MODEL_IMAGES,
                    FakePartExportData.class,
                    "getModelImages",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_RAW_IMAGES,
                    FakePartExportData.class,
                    "getRawImages",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_TEXTURE_ATLASES,
                    FakePartExportData.class,
                    "getTextureAtlases",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_DATA_BRUSHES,
                    FakePartExportData.class,
                    "getBrushes",
                    "()Ljava/util/List;"));
            s.add(ctor(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE,
                    FakeClipboardContext.class));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_INSTANCE,
                    FakeSerializer.class,
                    "INSTANCE",
                    desc(FakeSerializer.class)));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_COMPRESS_FAST,
                    FakeCompressOption.class,
                    "FAST",
                    desc(FakeCompressOption.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_WRITE_FILE,
                    FakeSerializer.class,
                    "serializeToFile",
                    "(Ljava/io/File;Ljava/lang/Object;Z" + desc(FakeCompressOption.class)
                            + "Ljava/lang/Object;Ljava/util/Map;ZI)Z"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZER_READ_FILE,
                    FakeSerializer.class,
                    "deserializeFromFile",
                    "(Ljava/io/File;Ljava/util/Map;IZ)Ljava/lang/Object;"));
            s.add(ctor(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_READER_CREATE,
                    FakeArchiveReader.class,
                    "(Ljava/io/File;)V"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                    FakeArchiveReader.class,
                    "getFirstFileByTag",
                    "(Ljava/lang/String;)[B"));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_READER_CLOSE,
                    FakeArchiveReader.class,
                    "close",
                    "()V"));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                    FakeArchiveFormat.class,
                    "INSTANCE",
                    desc(FakeArchiveFormat.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                    FakeArchiveFormat.class,
                    "getTAG_MAIN_XML",
                    "()Ljava/lang/String;"));
            s.add(f(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                    FakeSerializeDef.class,
                    "INSTANCE",
                    desc(FakeSerializeDef.class)));
            s.add(m(
                    VerifiedEditorFileCommandOperations.PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY,
                    FakeSerializeDef.class,
                    "getVersionKey",
                    "()Ljava/lang/String;"));

            // Decomposed modal-free import selectors
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_ART_MESH_SOURCE, FakeArtMesh.class));
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_SOURCE, FakeDeformer.class));
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_SOURCE, FakeArtPath.class));
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_DRAWABLE_SOURCE, FakeDrawable.class));
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_DRAWABLE_GUID, String.class));
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_GLUE_SOURCE, FakeGlue.class));
            s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_CONTROLLER_EXTENSION, FakeControllerExt.class));
            s.add(c(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_BINDING_EXTENSION,
                    FakeArtPathBindingExt.class));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_EDIT_MODE_CURRENT_MODEL,
                    FakeEditMode.class,
                    "getCurrentModel",
                    "()" + desc(FakeModel.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_EDIT_MODE_DOC,
                    FakeEditMode.class,
                    "getDoc",
                    "()" + desc(FakeModelingDoc.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_EDIT_MODE_BEGIN_EDIT,
                    FakeEditMode.class,
                    "beginEdit",
                    "(Ljava/lang/String;)" + desc(FakeGroupUndo.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_EDIT_MODE_END_EDIT,
                    FakeEditMode.class,
                    "endEdit",
                    "(ZLjava/lang/Object;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DOC_FILE_INSTANCE_GUID,
                    FakeModelingDoc.class,
                    "getFileContentInstanceGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_GROUP_UNDO_PLUS_ASSIGN,
                    FakeGroupUndo.class,
                    "plusAssign",
                    "(Ljava/lang/Runnable;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_GROUP_UNDO_UNDO,
                    FakeGroupUndo.class,
                    "undo",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_REINIT,
                    FakeModel.class,
                    "reinitModelInstance",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_PARAMETER_SET,
                    FakeModel.class,
                    "getParameterSet",
                    "()Ljava/lang/Object;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_ALL_ART_MESHES,
                    FakeModel.class,
                    "getAllArtMeshes",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_ALL_ART_PATHS,
                    FakeModel.class,
                    "getAllArtPaths",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_ALL_OBJECTS,
                    FakeModel.class,
                    "getAllObjects",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_CONTROLLABLE_GET_GUID,
                    FakeControllable.class,
                    "getGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_SOURCE_SETUP,
                    FakeModelSource.class,
                    "setup",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_SOURCE_UPDATE_INSTANCES,
                    FakeModelSource.class,
                    "updateModelInstances",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_SOURCE_ALL_ART_PATHS,
                    FakeModelSource.class,
                    "getAllArtPaths",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_SOURCE_BRUSH_SETTING,
                    FakeModelSource.class,
                    "getArtPathBrushesSetting",
                    "()" + desc(FakeBrushSetting.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_SOURCE_TEXTURE_MANAGER,
                    FakeModelSource.class,
                    "getTextureManager",
                    "()" + desc(FakeTextureManager.class)));
            s.add(sm(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_HANDLER_APPLY_DEFORMERS,
                    FakeModelHandler.class,
                    "applyDeformers",
                    "(" + desc(FakeModelHandler.class) + "Ljava/util/List;" + desc(FakeModel.class)
                            + "ZILjava/lang/Object;)Ljava/lang/Runnable;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_HANDLER_APPLY_PARAM,
                    FakeModelHandler.class,
                    "applyParam",
                    "(Ljava/lang/String;Ljava/lang/Object;Z)Ljava/lang/Runnable;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DATA_FILE_INSTANCE_GUID,
                    FakePartExportData.class,
                    "getFileContentInstanceGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DATA_IS_CONSUMED,
                    FakePartExportData.class,
                    "isConsumed",
                    "()Z"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DATA_SET_CONSUMED,
                    FakePartExportData.class,
                    "setConsumed",
                    "(Z)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DATA_CHANGED_IMAGE_GUID_MAP,
                    FakePartExportData.class,
                    "getChangedImageGuidMap",
                    "()Ljava/util/HashMap;"));
            s.add(sm(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DATA_REMAP_IMAGE_GUID,
                    FakePartExportData.class,
                    "remapImageGuid",
                    "(" + desc(FakePartExportData.class)
                            + "Ljava/lang/String;Ljava/lang/String;ILjava/lang/Object;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_IMPORT_BRUSHES,
                    FakePartExportCompanion.class,
                    "importBrushes",
                    "(" + desc(FakePartExportData.class) + desc(FakeModelSource.class) + desc(FakeEditMode.class)
                            + desc(FakeGroupUndo.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_COLLECT_PARENT_DEFORMERS,
                    FakePartExportCompanion.class,
                    "collectParentDeformers",
                    "(" + desc(FakeModel.class) + desc(FakePartExportData.class) + desc(FakeClipboardContext.class)
                            + ")Ljava/util/HashMap;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_COLLECT_PARENT_PARTS,
                    FakePartExportCompanion.class,
                    "collectParentParts",
                    "(" + desc(FakeModel.class) + desc(FakePartExportData.class) + desc(FakeClipboardContext.class)
                            + ")Ljava/util/HashMap;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_IMPORT_PARAM_GROUPS,
                    FakePartExportCompanion.class,
                    "importParamGroups",
                    "(" + desc(FakePartExportData.class) + desc(FakeModelSource.class)
                            + desc(FakeClipboardContext.class) + desc(FakeIdTable.class) + desc(FakeGroupUndo.class)
                            + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_IMPORT_PARAMS,
                    FakePartExportCompanion.class,
                    "importParams",
                    "(" + desc(FakePartExportData.class) + desc(FakeModelSource.class) + desc(FakeIdTable.class)
                            + desc(FakeClipboardContext.class) + desc(FakeGroupUndo.class) + ")Ljava/util/ArrayList;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_INSERT_OBJECT,
                    FakePartExportCompanion.class,
                    "insertObject",
                    "(" + desc(FakeModelSource.class) + desc(FakePart.class) + "I" + desc(FakeControllable.class)
                            + "Ljava/util/List;" + desc(FakeGroupUndo.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_INSERT_TARGET_DEFORMERS,
                    FakePartExportCompanion.class,
                    "insertTargetDeformers",
                    "(" + desc(FakePartExportData.class) + desc(FakeModelSource.class) + desc(FakePart.class) + "I"
                            + desc(FakeGroupUndo.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_WRAP_ROOT_DEFORMER,
                    FakePartExportCompanion.class,
                    "wrapRootDeformer",
                    "(Ljava/util/List;" + desc(FakeModel.class) + desc(FakeModelSource.class) + desc(FakeIdTable.class)
                            + desc(FakeGroupUndo.class) + desc(FakePart.class) + "I" + desc(FakePartExportData.class)
                            + desc(FakeClipboardContext.class) + ")Ljava/lang/Object;"));
            s.add(sm(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_COMPANION_RESOLVE_DRAWABLE_GUID,
                    FakePartExportCompanion.class,
                    "resolveDrawableGuid",
                    "(" + desc(FakeRemapper.class) + desc(FakePartExportData.class) + desc(FakeModel.class)
                            + "Ljava/lang/String;)Ljava/lang/String;"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_REMAPPER_CREATE,
                    FakeRemapper.class,
                    "(" + desc(FakeModel.class) + desc(FakePartExportData.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_REMAPPER_GUID_MAP,
                    FakeRemapper.class,
                    "getGuidMap",
                    "()Ljava/util/Map;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_REMAPPER_RECORD_ID,
                    FakeRemapper.class,
                    "recordId",
                    "(Ljava/lang/String;Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_REMAPPER_RECORD_GUID,
                    FakeRemapper.class,
                    "recordGuid",
                    "(Ljava/lang/String;Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_REMAPPER_APPLY_ID,
                    FakeRemapper.class,
                    "applyId",
                    "(" + desc(FakeControllable.class) + "Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_REMAPPER_REGENERATE_GUID,
                    FakeRemapper.class,
                    "regenerateGuid",
                    "(" + desc(FakeControllable.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_CLIPBOARD_CTX_BEGIN,
                    FakeClipboardContext.class,
                    "begin",
                    "(" + desc(FakeControllable.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_CLIPBOARD_CTX_END,
                    FakeClipboardContext.class,
                    "end",
                    "(" + desc(FakeControllable.class) + "Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ID_TABLE_ADD,
                    FakeIdTable.class,
                    "add",
                    "(Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ID_TABLE_CONTAINS,
                    FakeIdTable.class,
                    "contains",
                    "(Ljava/lang/String;)Z"));
            s.add(sm(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ID_TABLE_CREATE_UNIQUE,
                    FakeIdTable.class,
                    "createUnique",
                    "(" + desc(FakeIdTable.class)
                            + "Ljava/lang/String;ZLjava/lang/String;ILjava/lang/Object;)Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_PARAM_GET_GUID,
                    FakeParam.class,
                    "getGuid",
                    "()Ljava/lang/String;"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_ID_CREATE,
                    FakeIdToken.class,
                    "(Ljava/lang/String;)V"));
            s.add(ctor(VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_GUID_CREATE, FakeIdToken.class));
            s.add(f(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_GUID_COMPANION,
                    FakeDeformerGuidCompanion.class,
                    "INSTANCE",
                    desc(FakeDeformerGuidCompanion.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_GUID_NONE,
                    FakeDeformerGuidCompanion.class,
                    "none",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_SET_ID,
                    FakeDeformer.class,
                    "setIdToken",
                    "(" + desc(FakeIdToken.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DEFORMER_SET_GUID,
                    FakeDeformer.class,
                    "setGuidToken",
                    "(" + desc(FakeIdToken.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_GET_PARENT,
                    FakeControllable.class,
                    "getParent",
                    "()" + desc(FakePart.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_SET_PARENT,
                    FakeControllable.class,
                    "setParent",
                    "(" + desc(FakePart.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_SET_TARGET_DEFORMER_GUID,
                    FakeControllable.class,
                    "setTargetDeformerGuid",
                    "(Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_SETUP,
                    FakeControllable.class,
                    "setup",
                    "(" + desc(FakeModelSource.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_GET_LOCAL_NAME,
                    FakeControllable.class,
                    "getLocalName",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_SET_LOCAL_NAME,
                    FakeControllable.class,
                    "setLocalName",
                    "(Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_OBJECT_GET_EXTENSIONS,
                    FakeControllable.class,
                    "getExtensions",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_PART_INDEX_OF,
                    FakePart.class,
                    "indexOf",
                    "(Ljava/lang/String;)I"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_PART_REMOVE_ALL_CHILDREN,
                    FakePart.class,
                    "removeAllChildren",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_DRAWABLE_CLIP_GUIDS,
                    FakeDrawable.class,
                    "getClipGuidList",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_GLUE_GET_TARGET_A,
                    FakeGlue.class,
                    "getTargetA",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_GLUE_GET_TARGET_B,
                    FakeGlue.class,
                    "getTargetB",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_GLUE_SET_TARGET_A,
                    FakeGlue.class,
                    "setTargetA",
                    "(Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_GLUE_SET_TARGET_B,
                    FakeGlue.class,
                    "setTargetB",
                    "(Ljava/lang/String;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_CONTROLLER_SUB_GUIDS,
                    FakeControllerExt.class,
                    "getSubArtMeshGuids",
                    "()Ljava/util/ArrayList;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_CONTROLLER_SET_NEED_BIND,
                    FakeControllerExt.class,
                    "setNeedBind",
                    "(Z)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_MESH_TEXTURE_INPUT_EXT,
                    FakeArtMesh.class,
                    "getTextureInputExtension",
                    "()" + desc(FakeTextureInputExt.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_INPUT_EXT_MODEL_IMAGE,
                    FakeTextureInputExt.class,
                    "getModelImageInput",
                    "()" + desc(FakeTextureInputModelImage.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_INPUT_MODEL_IMAGE_GUID,
                    FakeTextureInputModelImage.class,
                    "getModelImageGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_MANAGER_GET_MODEL_IMAGE,
                    FakeTextureManager.class,
                    "getModelImage",
                    "(Ljava/lang/String;)" + desc(FakeModelImage.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_MANAGER_GET_HANDLER,
                    FakeTextureManager.class,
                    "getHandler",
                    "()" + desc(FakeTextureManagerHandler.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_MANAGER_SWITCH_TO_MODEL_IMAGE,
                    FakeTextureManager.class,
                    "switchToModelImage",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_IMAGE_LAYER_INPUT_DATA,
                    FakeModelImage.class,
                    "getCurrentLayerInputData",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_IMAGE_GET_GROUP,
                    FakeModelImage.class,
                    "getGroup",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MODEL_IMAGE_GET_GUID,
                    FakeModelImage.class,
                    "getGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_LAYER_INPUT_DATA_GET_LAYER,
                    FakeLayerInputData.class,
                    "getLayer",
                    "()" + desc(FakeLayer.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_LAYER_ENTRY_GET_GUID,
                    FakeLayer.class,
                    "getGuid",
                    "()Ljava/lang/String;"));
            s.add(f(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_BINDER_INSTANCE,
                    FakeTextureBinder.class,
                    "INSTANCE",
                    desc(FakeTextureBinder.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_BINDER_APPLY,
                    FakeTextureBinder.class,
                    "apply",
                    "(" + desc(FakeArtMesh.class) + desc(FakeModelSource.class) + ")V"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_IMAGE_GROUP_REGISTRAR_CREATE,
                    FakeImageGroupRegistrar.class,
                    "(" + desc(FakeGroupUndo.class) + desc(FakeModelSource.class) + desc(FakePartExportData.class)
                            + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_IMAGE_GROUP_REGISTRAR_APPLY,
                    FakeImageGroupRegistrar.class,
                    "apply",
                    "(Ljava/lang/String;Ljava/util/List;)V"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_ENTRY_FILTER_CREATE,
                    FakeAtlasEntryFilter.class,
                    "(Ljava/util/List;" + desc(FakePartExportData.class) + desc(FakeModelSource.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_ENTRY_FILTER_TEST,
                    FakeAtlasEntryFilter.class,
                    "test",
                    "(" + desc(FakeAtlasEntry.class) + ")Ljava/lang/Boolean;"));
            s.add(ctor(VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_GUID_CREATE, FakeIdToken.class));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_SET_GUID,
                    FakeTextureAtlas.class,
                    "setGuid",
                    "(" + desc(FakeIdToken.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_GET_MODEL_IMAGES,
                    FakeTextureAtlas.class,
                    "getModelImages",
                    "()Ljava/util/ArrayList;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_SETUP,
                    FakeTextureAtlas.class,
                    "setup",
                    "(" + desc(FakeModelSource.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_ENTRY_GET_GUID,
                    FakeAtlasEntry.class,
                    "getModelImageGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ATLAS_ENTRY_SET_GUID,
                    FakeAtlasEntry.class,
                    "setModelImageGuid",
                    "(Ljava/lang/String;)V"));
            s.add(sm(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_HANDLER_ADD_ATLAS,
                    FakeTextureManagerHandler.class,
                    "addAtlas",
                    "(" + desc(FakeTextureManagerHandler.class) + desc(FakeTextureAtlas.class)
                            + "IILjava/lang/Object;)Ljava/lang/Runnable;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_HANDLER_REBUILD_ATLASES,
                    FakeTextureManagerHandler.class,
                    "rebuildAtlases",
                    "()V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_TEXTURE_HANDLER_UPDATE_TEXTURES,
                    FakeTextureManagerHandler.class,
                    "updateTextures",
                    "(Z)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_KEYFORMS,
                    FakeArtPath.class,
                    "getKeyforms",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_DEFAULT_KEYFORM,
                    FakeArtPath.class,
                    "getDefaultKeyForm",
                    "()" + desc(FakeArtPathForm.class)));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_FORM_POSITIONS,
                    FakeArtPathForm.class,
                    "getPositions",
                    "()Ljava/util/List;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_POINT_GET_ID,
                    FakeArtPathPoint.class,
                    "getCtrlPtId",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_POINT_SET_ID,
                    FakeArtPathPoint.class,
                    "setCtrlPtId",
                    "(Ljava/lang/Object;)V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_POINT_GET_OWNER,
                    FakeArtPathPoint.class,
                    "getOwnerGuid",
                    "()Ljava/lang/String;"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_POINT_SET_OWNER,
                    FakeArtPathPoint.class,
                    "setOwnerGuid",
                    "(Ljava/lang/String;)V"));
            s.add(ctor(VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_POINT_GUID_CREATE, FakeIdToken.class));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_BRUSH_SETTING_REPLACE_GUID,
                    FakeBrushSetting.class,
                    "replaceCopyPastedBrushGuid",
                    "(Ljava/util/List;" + desc(FakeArtPath.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_BINDING_MAP,
                    FakeArtPathBindingExt.class,
                    "getMap",
                    "()Ljava/util/HashMap;"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_BINDING_REMAPPER_CREATE,
                    FakeArtPathBindingRemapper.class,
                    "(Ljava/util/HashMap;" + desc(FakeRemapper.class) + desc(FakeModel.class)
                            + desc(FakeArtPathBindingExt.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_ART_PATH_BINDING_REMAPPER_APPLY,
                    FakeArtPathBindingRemapper.class,
                    "apply",
                    "(Ljava/lang/Object;Ljava/lang/Object;)V"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MORPH_TARGET_REFRESH_CREATE,
                    FakeMorphTargetOp.class,
                    "(" + desc(FakeModelSource.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MORPH_TARGET_REFRESH_RUN,
                    FakeMorphTargetOp.class,
                    "run",
                    "()V"));
            s.add(ctor(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MORPH_TARGET_VALIDATE_CREATE,
                    FakeMorphTargetOp.class,
                    "(" + desc(FakeModelSource.class) + ")V"));
            s.add(m(
                    VerifiedPartPackageImportOperations.PART_PACKAGE_MORPH_TARGET_VALIDATE_RUN,
                    FakeMorphTargetOp.class,
                    "run",
                    "()V"));
            s.add(ctor(VerifiedPartPackageImportOperations.PART_PACKAGE_CARRAYLIST_CREATE, FakeCArrayList.class));
            if (includeAliasSelectors) {
                s.add(c(VerifiedPartPackageImportOperations.PART_PACKAGE_ALIAS_SOURCE, FakeAlias.class));
                s.add(m(
                        VerifiedPartPackageImportOperations.PART_PACKAGE_ALIAS_GET_REF_GUID,
                        FakeAlias.class,
                        "getReferenceObjectGuid",
                        "()Ljava/lang/String;"));
                s.add(m(
                        VerifiedPartPackageImportOperations.PART_PACKAGE_ALIAS_SET_REF_GUID,
                        FakeAlias.class,
                        "setReferenceObjectGuid",
                        "(Ljava/lang/String;)V"));
            }

            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    version,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    s,
                    FakePartPackageHost.class.getClassLoader());
            return new VerifiedTypedEditorCommandOperations(
                    resolver, null, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE, null, null, null);
        }

        private static String desc(final Class<?> type) {
            return "L" + type.getName().replace('.', '/') + ";";
        }

        private static StaticSelector c(final String alias, final Class<?> type) {
            return StaticSelector.classSelector(alias, type.getName().replace('.', '/'));
        }

        private static StaticSelector m(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.method(alias, owner.getName().replace('.', '/'), name, descriptor);
        }

        private static StaticSelector sm(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.staticMethod(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    descriptor,
                    java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.STATIC);
        }

        private static StaticSelector f(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.field(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    descriptor,
                    java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.STATIC);
        }

        private static StaticSelector ctor(final String alias, final Class<?> owner) {
            return ctor(alias, owner, "()V");
        }

        private static StaticSelector ctor(final String alias, final Class<?> owner, final String descriptor) {
            return StaticSelector.constructor(
                    alias, owner.getName().replace('.', '/'), descriptor, java.lang.reflect.Modifier.PUBLIC);
        }
    }

    public static final class FakeApp {
        final FakePartPackageHost host;
        final FakeModelingView view;
        final FakeEditMode editMode;

        FakeApp(final FakePartPackageHost host, final FakeModelingView view, final FakeEditMode editMode) {
            this.host = host;
            this.view = view;
            this.editMode = editMode;
        }

        public static FakeApp getInstance() {
            return FakePartPackageHost.ACTIVE.app;
        }

        public FakeModelingView getCurrentViewContext() {
            return view;
        }

        public FakeEditMode getCurrentEditMode() {
            return editMode;
        }

        public void command_resetTextureInput() {
            host.resetTextureInputCalls++;
        }
    }

    public static final class FakeModelingView {
        final FakeModelingDoc doc;

        FakeModelingView(final FakeModelingDoc doc) {
            this.doc = doc;
        }

        public FakeModelingDoc getDocument() {
            return doc;
        }
    }

    public static final class FakeModelingDoc {
        final FakeModelSource modelSource;
        final String fileContentInstanceGuid;

        FakeModelingDoc(final FakeModelSource modelSource, final String fileContentInstanceGuid) {
            this.modelSource = modelSource;
            this.fileContentInstanceGuid = fileContentInstanceGuid;
        }

        public FakeModelSource getModelSource() {
            return modelSource;
        }

        public String getFileContentInstanceGuid() {
            return fileContentInstanceGuid;
        }
    }

    public static final class FakeModelSource {
        final FakePart rootPart;
        final List<FakePart> parts;
        final List<FakeControllable> objects;
        final List<FakeParam> parameters;
        final FakeTextureManager textureManager;
        final FakeModelHandler handler;
        final FakeBrushSetting brushSetting;

        FakeModelSource(
                final FakePart rootPart,
                final List<FakePart> parts,
                final List<FakeControllable> objects,
                final List<FakeParam> parameters,
                final FakeTextureManager textureManager,
                final FakeModelHandler handler,
                final FakeBrushSetting brushSetting) {
            this.rootPart = rootPart;
            this.parts = parts;
            this.objects = objects;
            this.parameters = parameters;
            this.textureManager = textureManager;
            this.handler = handler;
            this.brushSetting = brushSetting;
        }

        public FakePart getRootPart() {
            return rootPart;
        }

        public List<FakeControllable> getAllObjects() {
            return objects;
        }

        public List<FakePart> getAllParts() {
            return parts;
        }

        public List<FakeParam> getAllParameters() {
            return parameters;
        }

        public List<FakeArtPath> getAllArtPaths() {
            return List.of();
        }

        public FakeModelHandler getHandler() {
            return handler;
        }

        public FakeBrushSetting getArtPathBrushesSetting() {
            return brushSetting;
        }

        public FakeTextureManager getTextureManager() {
            return textureManager;
        }

        public void setup() {}

        public void updateModelInstances() {}
    }

    public static final class FakeModel {
        final List<FakeControllable> objects;

        FakeModel(final List<FakeControllable> objects) {
            this.objects = objects;
        }

        public void reinitModelInstance() {
            FakePartPackageHost.ACTIVE.modelReinitCalls++;
        }

        public Object getParameterSet() {
            return new Object();
        }

        public List<FakeArtMesh> getAllArtMeshes() {
            FakePartPackageHost.ACTIVE.modelAllArtMeshesCalls++;
            return objects.stream()
                    .filter(FakeArtMesh.class::isInstance)
                    .map(FakeArtMesh.class::cast)
                    .toList();
        }

        public List<FakeArtPath> getAllArtPaths() {
            FakePartPackageHost.ACTIVE.modelAllArtPathsCalls++;
            return objects.stream()
                    .filter(FakeArtPath.class::isInstance)
                    .map(FakeArtPath.class::cast)
                    .toList();
        }

        public List<FakeControllable> getAllObjects() {
            FakePartPackageHost.ACTIVE.modelAllObjectsCalls++;
            return objects;
        }
    }

    public static final class FakeGroupUndo {
        final List<Runnable> undoSteps = new ArrayList<>();

        public void plusAssign(final Runnable step) {
            if (step != null) undoSteps.add(step);
        }

        public void undo() {
            FakePartPackageHost.ACTIVE.groupUndoUndoCalls++;
            for (int i = undoSteps.size() - 1; i >= 0; i--) {
                undoSteps.get(i).run();
            }
            undoSteps.clear();
        }
    }

    public static final class FakeEditMode {
        final FakeSelector selector;
        final FakeModel model;
        final FakeModelingDoc doc;

        FakeEditMode(final FakeSelector selector, final FakeModel model, final FakeModelingDoc doc) {
            this.selector = selector;
            this.model = model;
            this.doc = doc;
        }

        public FakeSelector getSelector() {
            return FakePartPackageHost.ACTIVE.returnNullSelector ? null : selector;
        }

        public FakeModel getCurrentModel() {
            return model;
        }

        public FakeModelingDoc getDoc() {
            return doc;
        }

        public FakeGroupUndo beginEdit(final String label) {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            host.beginEditCalls++;
            if (host.returnNullBeginEdit) {
                return null;
            }
            host.selectionDuringImport = selector.selected.stream()
                    .filter(FakePart.class::isInstance)
                    .map(p -> ((FakePart) p).id)
                    .toList();
            host.lastGroupUndo = new FakeGroupUndo();
            return host.lastGroupUndo;
        }

        public void endEdit(final boolean cancel, final Object callback) {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            if (cancel) {
                host.endEditCancelCalls++;
            } else {
                host.endEditCommitCalls++;
            }
        }
    }

    public static final class FakeSelector {
        final List<Object> selected = new ArrayList<>();
        Object customSelectedReturn;
        boolean useCustomSelectedReturn;

        public List<Object> getSelectedObjects() {
            return new ArrayList<>(selected);
        }

        public Object getSelectedObjectsRaw() {
            return useCustomSelectedReturn ? customSelectedReturn : new ArrayList<>(selected);
        }

        public void clear() {
            selected.clear();
        }

        public void add(final Object item, final int mode) {
            selected.add(item);
        }
    }

    public abstract static class FakeControllable {
        String id;
        String guid;
        String localName;
        FakePart parent;
        String targetDeformerGuid;
        final List<Object> extensions = new ArrayList<>();
        int getGuidCalls;
        int setupCalls;

        FakeControllable(final String id) {
            this.id = id;
            this.guid = "guid-" + id + "-" + FakePartPackageHost.GUID_SEQ.getAndIncrement();
            this.localName = id;
        }

        public String getId() {
            return id;
        }

        public void setId(final String id) {
            this.id = id;
        }

        public String getGuid() {
            this.getGuidCalls++;
            if (FakePartPackageHost.ACTIVE != null) {
                FakePartPackageHost.ACTIVE.controllableGetGuidCalls++;
            }
            return guid;
        }

        public void setGuid(final String guid) {
            this.guid = guid;
        }

        public FakePart getParent() {
            return parent;
        }

        public void setParent(final FakePart parent) {
            this.parent = parent;
        }

        public void setTargetDeformerGuid(final String guid) {
            this.targetDeformerGuid = guid;
        }

        public void setup(final FakeModelSource modelSource) {
            this.setupCalls++;
            if (FakePartPackageHost.ACTIVE != null) {
                FakePartPackageHost.ACTIVE.objectSetupCalls++;
            }
        }

        public String getLocalName() {
            return localName;
        }

        public void setLocalName(final String localName) {
            this.localName = localName;
        }

        public List<Object> getExtensions() {
            return extensions;
        }
    }

    public static final class FakePart extends FakeControllable {
        final List<FakePart> children;

        FakePart(final String id, final List<FakePart> children) {
            super(id);
            this.children = new ArrayList<>(children);
        }

        public List<FakePart> getAllDescendant(final boolean includeSelf) {
            List<FakePart> result = new ArrayList<>();
            if (includeSelf) result.add(this);
            result.addAll(children);
            return result;
        }

        public int indexOf(final String guid) {
            return -1;
        }

        public void removeAllChildren() {}
    }

    public abstract static class FakeDrawable extends FakeControllable {
        final List<String> clipGuids = new ArrayList<>();

        FakeDrawable(final String id) {
            super(id);
        }

        public List<String> getClipGuidList() {
            return clipGuids;
        }
    }

    public static final class FakeArtMesh extends FakeDrawable {
        final FakeTextureInputExt textureInputExt;

        FakeArtMesh(final String id, final String modelImageGuid) {
            super(id);
            this.textureInputExt = modelImageGuid == null
                    ? null
                    : new FakeTextureInputExt(new FakeTextureInputModelImage(modelImageGuid));
        }

        public FakeTextureInputExt getTextureInputExtension() {
            return textureInputExt;
        }
    }

    public static final class FakeCArrayList extends ArrayList<Object> {
        public FakeCArrayList() {}
    }

    public static final class FakeIdToken {
        final String value;

        public FakeIdToken() {
            this.value = "gen-" + FakePartPackageHost.GUID_SEQ.getAndIncrement();
        }

        public FakeIdToken(final String value) {
            this.value = value;
        }

        @Override
        public String toString() {
            return value;
        }
    }

    public static final class FakeDeformer extends FakeControllable {
        FakeDeformer(final String id) {
            super(id);
        }

        public void setIdToken(final FakeIdToken token) {
            setId(token.value);
        }

        public void setGuidToken(final FakeIdToken token) {
            setGuid(token.value);
        }
    }

    public static final class FakeArtPath extends FakeDrawable {
        FakeArtPath(final String id) {
            super(id);
        }

        public List<FakeArtPathForm> getKeyforms() {
            return List.of();
        }

        public FakeArtPathForm getDefaultKeyForm() {
            return new FakeArtPathForm();
        }
    }

    public static final class FakeArtPathForm {
        public List<FakeArtPathPoint> getPositions() {
            return List.of();
        }
    }

    public static final class FakeArtPathPoint {
        String id;
        String owner;

        public String getCtrlPtId() {
            return id;
        }

        public void setCtrlPtId(final Object id) {
            this.id = id == null ? null : id.toString();
        }

        public String getOwnerGuid() {
            return owner;
        }

        public void setOwnerGuid(final String owner) {
            this.owner = owner;
        }
    }

    public static final class FakeGlue extends FakeControllable {
        String targetA;
        String targetB;

        FakeGlue(final String id, final String targetA, final String targetB) {
            super(id);
            this.targetA = targetA;
            this.targetB = targetB;
        }

        public String getTargetA() {
            return targetA;
        }

        public String getTargetB() {
            return targetB;
        }

        public void setTargetA(final String guid) {
            this.targetA = guid;
        }

        public void setTargetB(final String guid) {
            this.targetB = guid;
        }
    }

    public static final class FakeAlias extends FakeControllable {
        String referenceObjectGuid;

        FakeAlias(final String id, final String referenceObjectGuid) {
            super(id);
            this.referenceObjectGuid = referenceObjectGuid;
        }

        public String getReferenceObjectGuid() {
            return referenceObjectGuid;
        }

        public void setReferenceObjectGuid(final String guid) {
            this.referenceObjectGuid = guid;
        }
    }

    public static final class FakeControllerExt {
        final ArrayList<String> subGuids = new ArrayList<>();
        boolean needBind;

        public ArrayList<String> getSubArtMeshGuids() {
            return subGuids;
        }

        public void setNeedBind(final boolean value) {
            this.needBind = value;
        }
    }

    public static final class FakeArtPathBindingExt {
        final HashMap<Object, Object> map = new HashMap<>();

        public HashMap<Object, Object> getMap() {
            return map;
        }
    }

    public static final class FakeArtPathBindingRemapper {
        public FakeArtPathBindingRemapper(
                final HashMap<Object, Object> pts,
                final FakeRemapper remapper,
                final FakeModel model,
                final FakeArtPathBindingExt ext) {}

        public void apply(final Object k, final Object v) {}
    }

    public static final class FakeTextureInputExt {
        final FakeTextureInputModelImage modelImageInput;

        FakeTextureInputExt(final FakeTextureInputModelImage modelImageInput) {
            this.modelImageInput = modelImageInput;
        }

        public FakeTextureInputModelImage getModelImageInput() {
            return modelImageInput;
        }
    }

    public static final class FakeTextureInputModelImage {
        final String modelImageGuid;

        FakeTextureInputModelImage(final String modelImageGuid) {
            this.modelImageGuid = modelImageGuid;
        }

        public String getModelImageGuid() {
            return modelImageGuid;
        }
    }

    public static final class FakeLayer {
        final String guid;

        FakeLayer(final String guid) {
            this.guid = guid;
        }

        public String getGuid() {
            return guid;
        }
    }

    public static final class FakeLayerInputData {
        final FakeLayer layer;

        FakeLayerInputData(final FakeLayer layer) {
            this.layer = layer;
        }

        public FakeLayer getLayer() {
            return layer;
        }
    }

    public static final class FakeModelImage {
        final String guid;
        final String group;
        final List<FakeLayerInputData> layers;

        FakeModelImage(final String guid, final String group, final String layerGuid) {
            this.guid = guid;
            this.group = group;
            this.layers = List.of(new FakeLayerInputData(new FakeLayer(layerGuid)));
        }

        public String getGuid() {
            return guid;
        }

        public String getGroup() {
            return group;
        }

        public List<FakeLayerInputData> getCurrentLayerInputData() {
            return layers;
        }
    }

    public static final class FakeAtlasEntry {
        String modelImageGuid;

        FakeAtlasEntry(final String modelImageGuid) {
            this.modelImageGuid = modelImageGuid;
        }

        public String getModelImageGuid() {
            return modelImageGuid;
        }

        public void setModelImageGuid(final String guid) {
            this.modelImageGuid = guid;
        }
    }

    public static class FakeTextureAtlas {
        String guid;
        final ArrayList<FakeAtlasEntry> entries;

        FakeTextureAtlas(final String guid, final List<FakeAtlasEntry> entries) {
            this.guid = guid;
            this.entries = new ArrayList<>(entries);
        }

        public void setGuid(final FakeIdToken guid) {
            this.guid = guid == null ? null : guid.value;
        }

        public ArrayList<FakeAtlasEntry> getModelImages() {
            return entries;
        }

        public void setup(final FakeModelSource modelSource) {}
    }

    public static final class FakeTextureManager {
        final Map<String, FakeModelImage> modelImages = new LinkedHashMap<>();
        final FakeTextureManagerHandler handler = new FakeTextureManagerHandler();

        public FakeModelImage getModelImage(final String guid) {
            return modelImages.get(guid);
        }

        public FakeTextureManagerHandler getHandler() {
            return handler;
        }

        public void switchToModelImage() {}
    }

    public static final class FakeTextureManagerHandler {
        public static Runnable addAtlas(
                final FakeTextureManagerHandler self,
                final FakeTextureAtlas atlas,
                final int flags,
                final int mask,
                final Object unused) {
            return () -> {};
        }

        public void rebuildAtlases() {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            host.atlasRebuildCalls++;
            if (host.throwAssertionErrorOnAtlasRebuild) {
                throw new AssertionError("Simulated atlas assertion failure");
            }
            if (host.throwOnAtlasRebuild) {
                throw new IllegalStateException("Simulated atlas rebuild failure");
            }
        }

        public void updateTextures(final boolean flag) {}
    }

    public static final class FakeTextureBinder {
        public static final FakeTextureBinder INSTANCE = new FakeTextureBinder();

        public void apply(final FakeArtMesh mesh, final FakeModelSource modelSource) {}
    }

    public static final class FakeImageGroupRegistrar {
        public FakeImageGroupRegistrar(
                final FakeGroupUndo undo, final FakeModelSource modelSource, final FakePartExportData data) {}

        public void apply(final String group, final List<?> images) {}
    }

    public static final class FakeAtlasEntryFilter {
        public FakeAtlasEntryFilter(
                final List<?> remappedGuids, final FakePartExportData data, final FakeModelSource modelSource) {}

        public Boolean test(final FakeAtlasEntry entry) {
            return Boolean.FALSE;
        }
    }

    public static final class FakeBrushSetting {
        public void replaceCopyPastedBrushGuid(final List<?> brushes, final FakeArtPath artPath) {}
    }

    public static final class FakeMorphTargetOp {
        public FakeMorphTargetOp(final FakeModelSource modelSource) {}

        public void run() {}
    }

    public static final class FakeModelHandler {
        public FakeIdTable getIdTable() {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            if (host.sharedIdTable != null) {
                return host.sharedIdTable;
            }
            FakeIdTable table = new FakeIdTable();
            for (FakeControllable obj : host.objects) {
                table.ids.add(obj.id);
            }
            return table;
        }

        public static Runnable applyDeformers(
                final FakeModelHandler self,
                final List<?> deformers,
                final FakeModel model,
                final boolean flag,
                final int mask,
                final Object unused) {
            return () -> {};
        }

        public Runnable applyParam(final String guid, final Object paramSet, final boolean flag) {
            return () -> {};
        }
    }

    public static final class FakeIdTable {
        final Set<String> ids = new LinkedHashSet<>();

        public void add(final String id) {
            ids.add(id);
        }

        public boolean contains(final String id) {
            return ids.contains(id);
        }

        public static String createUnique(
                final FakeIdTable table,
                final String id,
                final boolean flag,
                final String prefix,
                final int mask,
                final Object unused) {
            String unique = id + "_copy";
            table.ids.add(unique);
            return unique;
        }
    }

    public static final class FakeDeformerGuidCompanion {
        public static final FakeDeformerGuidCompanion INSTANCE = new FakeDeformerGuidCompanion();

        public String none() {
            return "NO_DEFORMER";
        }
    }

    public static final class FakeRemapper {
        final Map<String, String> guidMap = new LinkedHashMap<>();

        public FakeRemapper(final FakeModel model, final FakePartExportData data) {
            if (FakePartPackageHost.ACTIVE.throwOnRemapperCreate) {
                throw new IllegalStateException("Simulated remapper construction failure");
            }
        }

        public Map<String, String> getGuidMap() {
            return guidMap;
        }

        public void recordId(final String oldId, final String newId) {}

        public void recordGuid(final String oldGuid, final String newGuid) {
            guidMap.put(oldGuid, newGuid);
        }

        public void applyId(final FakeControllable obj, final String newId) {
            obj.setId(newId);
        }

        public void regenerateGuid(final FakeControllable obj) {
            String oldGuid = obj.getGuid();
            String newGuid = oldGuid + "_new";
            obj.setGuid(newGuid);
            guidMap.put(oldGuid, newGuid);
        }
    }

    public static final class FakeParam {
        final String id;
        final String guid;

        FakeParam(final String id) {
            this.id = id;
            this.guid = "param-guid-" + id;
        }

        public String getId() {
            return id;
        }

        public String getGuid() {
            return guid;
        }
    }

    public static final class FakeClipboardContext {
        public FakeClipboardContext() {}

        public void begin(final FakeControllable obj) {}

        public void end(final FakeControllable obj, final String reason) {}
    }

    public static final class FakePartExportData {
        public static final FakePartExportCompanion Companion = new FakePartExportCompanion();

        final List<Object> copyObjects;
        final List<FakeParam> paramsCopied;
        final List<Object> targetDeformers;
        final List<FakeParam> paramsDeformers;
        final Map<String, Object> modelImages;
        final Map<String, Object> rawImages;
        final Map<String, Object> textureAtlases;
        final List<Object> brushes;
        final HashMap<String, String> changedImageGuidMap = new HashMap<>();
        String fileContentInstanceGuid = "doc-guid-source";
        boolean consumed;

        FakePartExportData(
                final List<Object> copyObjects,
                final List<FakeParam> paramsCopied,
                final List<Object> targetDeformers,
                final List<FakeParam> paramsDeformers,
                final Map<String, Object> modelImages,
                final Map<String, Object> rawImages,
                final Map<String, Object> textureAtlases,
                final List<Object> brushes) {
            this.copyObjects = copyObjects;
            this.paramsCopied = paramsCopied;
            this.targetDeformers = targetDeformers;
            this.paramsDeformers = paramsDeformers;
            this.modelImages = modelImages;
            this.rawImages = rawImages;
            this.textureAtlases = textureAtlases;
            this.brushes = brushes;
        }

        public String getFileContentInstanceGuid() {
            return fileContentInstanceGuid;
        }

        public boolean isConsumed() {
            return consumed;
        }

        public void setConsumed(final boolean consumed) {
            this.consumed = consumed;
        }

        public HashMap<String, String> getChangedImageGuidMap() {
            return changedImageGuidMap;
        }

        public static void remapImageGuid(
                final FakePartExportData self,
                final String oldGuid,
                final String newGuid,
                final int mask,
                final Object unused) {
            self.changedImageGuidMap.put(oldGuid, newGuid != null ? newGuid : oldGuid + "_remapped");
        }

        public List<Object> getCopyObjects() {
            return copyObjects;
        }

        public List<FakeParam> getParamsCopied() {
            return paramsCopied;
        }

        public List<Object> getTargetDeformers() {
            return targetDeformers;
        }

        public List<FakeParam> getParamsDeformers() {
            return paramsDeformers;
        }

        public Map<String, Object> getModelImages() {
            return modelImages;
        }

        public Map<String, Object> getRawImages() {
            return rawImages;
        }

        public Map<String, Object> getTextureAtlases() {
            return textureAtlases;
        }

        public List<Object> getBrushes() {
            return brushes;
        }
    }

    public static final class FakePartExportCompanion {
        public FakePartExportData create(
                final FakeEditMode editMode, final FakeModelSource modelSource, final List<?> targets) {
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            host.lastCreateRanOnEdt = SwingUtilities.isEventDispatchThread();
            host.lastExportedPartIds = targets.stream()
                    .filter(FakePart.class::isInstance)
                    .map(p -> ((FakePart) p).id)
                    .toList();
            return new FakePartExportData(
                    new ArrayList<>(targets), List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());
        }

        public void importData(
                final FakeEditMode editMode,
                final FakeModelSource modelSource,
                final FakePartExportData data,
                final FakeClipboardContext clipboard) {
            FakePartPackageHost.ACTIVE.legacyCompanionImportCalls++;
        }

        public void importBrushes(
                final FakePartExportData data,
                final FakeModelSource modelSource,
                final FakeEditMode editMode,
                final FakeGroupUndo undo) {}

        public HashMap<Object, Object> collectParentDeformers(
                final FakeModel model, final FakePartExportData data, final FakeClipboardContext ctx) {
            return new HashMap<>();
        }

        public HashMap<Object, Object> collectParentParts(
                final FakeModel model, final FakePartExportData data, final FakeClipboardContext ctx) {
            return new HashMap<>();
        }

        public void importParamGroups(
                final FakePartExportData data,
                final FakeModelSource modelSource,
                final FakeClipboardContext ctx,
                final FakeIdTable idTable,
                final FakeGroupUndo undo) {}

        public ArrayList<FakeParam> importParams(
                final FakePartExportData data,
                final FakeModelSource modelSource,
                final FakeIdTable idTable,
                final FakeClipboardContext ctx,
                final FakeGroupUndo undo) {
            return new ArrayList<>(data.paramsCopied);
        }

        public void insertObject(
                final FakeModelSource modelSource,
                final FakePart parentPart,
                final int index,
                final FakeControllable obj,
                final List<?> copyObjects,
                final FakeGroupUndo undo) {
            modelSource.objects.add(obj);
            if (obj instanceof FakePart part) {
                modelSource.parts.add(part);
            }
            undo.plusAssign(() -> {
                modelSource.objects.remove(obj);
                if (obj instanceof FakePart part) {
                    modelSource.parts.remove(part);
                }
            });
        }

        public void insertTargetDeformers(
                final FakePartExportData data,
                final FakeModelSource modelSource,
                final FakePart parentPart,
                final int index,
                final FakeGroupUndo undo) {}

        public Object wrapRootDeformer(
                final List<?> inserted,
                final FakeModel model,
                final FakeModelSource modelSource,
                final FakeIdTable idTable,
                final FakeGroupUndo undo,
                final FakePart parentPart,
                final int index,
                final FakePartExportData data,
                final FakeClipboardContext ctx) {
            return FakePartPackageHost.ACTIVE.wrapRootDeformerResult;
        }

        public static String resolveDrawableGuid(
                final FakeRemapper remapper, final FakePartExportData data, final FakeModel model, final String guid) {
            if (FakePartPackageHost.ACTIVE.throwOnResolveDrawableGuid) {
                throw new IllegalStateException("Simulated glue reference remapping failure");
            }
            return remapper.guidMap.getOrDefault(guid, guid);
        }
    }

    public static final class FakeConstants {
        public static final FakeConstants INSTANCE = new FakeConstants();

        public String getFileExtension() {
            return "cmp3";
        }

        public int getFormatVersion() {
            return FakePartPackageHost.ACTIVE.hostBuildVersion;
        }
    }

    public enum FakeCompressOption {
        FAST
    }

    public static final class FakeSerializer {
        public static final FakeSerializer INSTANCE = new FakeSerializer();

        public boolean serializeToFile(
                final File file,
                final Object data,
                final boolean xml,
                final FakeCompressOption compress,
                final Object unused,
                final Map<String, Object> opts,
                final boolean encrypt,
                final int buildVersion) {
            FakePartPackageHost.ACTIVE.lastSerializeRanOnEdt = SwingUtilities.isEventDispatchThread();
            try {
                Files.writeString(file.toPath(), "cmp3:" + buildVersion);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        public Object deserializeFromFile(
                final File file, final Map<String, Object> opts, final int buildVersion, final boolean showDialog) {
            assertFalse(showDialog, "Must never pass showDialog=true to deserializeFromFile");
            FakePartPackageHost.ACTIVE.deserializeCalls++;
            return FakePartPackageHost.ACTIVE.nextDeserialized;
        }
    }

    public static final class FakeArchiveFormat {
        public static final FakeArchiveFormat INSTANCE = new FakeArchiveFormat();

        public String getTAG_MAIN_XML() {
            return "main_xml";
        }
    }

    public static final class FakeArchiveReader {
        public FakeArchiveReader(final File file) {
            if (FakePartPackageHost.ACTIVE.throwOnArchiveOpen) {
                throw new IllegalStateException("Simulated corrupt archive");
            }
        }

        public byte[] getFirstFileByTag(final String tag) {
            if (!"main_xml".equals(tag)) {
                return null;
            }
            FakePartPackageHost host = FakePartPackageHost.ACTIVE;
            if (host.useRawXmlBytesOverride) {
                return host.nextXmlBytesOverride;
            }
            String xml = "<PartExportData file_format_version=\"" + host.nextXmlVersion + "\"/>";
            return xml.getBytes(StandardCharsets.UTF_8);
        }

        public void close() {
            FakePartPackageHost.ACTIVE.archiveReaderCloseCalls++;
        }
    }

    public static final class FakeSerializeDef {
        public static final FakeSerializeDef INSTANCE = new FakeSerializeDef();

        public String getVersionKey() {
            return "file_format_version";
        }
    }
}
