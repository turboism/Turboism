package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.csv.CsvParameterReplaceSupport;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.command.EditorCsvModelIdsExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvModelIdsImportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification tests for the non-modal native Cubism CSV engine bridge across 5.0–5.3
 * version stages, object-type filtering, UTF-8 / Shift_JIS encoding, GUID-driven ID conversion,
 * parameter groups, non-modal validation, and single native Undo group rollback.
 */
class NativeCsvEngineBridgeTest {

    @TempDir
    Path tempDir;

    @Test
    void exportsAndImportsNative5ColumnModelIdsWithGuidConversionAndFiltering() throws Exception {
        NativeCsvFakeHost host = new NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);

        // Default export (no options) exports all 7 native types including Alias in UTF-8
        Path allCsv = tempDir.resolve("all-objects.csv");
        EditorCommandResult exportAll = ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS, allCsv, null));
        assertEquals(EditorCommandResult.Status.EXECUTED, exportAll.status(), exportAll.toString());
        List<String[]> exported = CsvWireCodec.read(allCsv, StandardCharsets.UTF_8);
        assertEquals(4, exported.size());
        assertEquals("GUID", exported.get(0)[0]);
        assertEquals("Types", exported.get(0)[1]);
        assertEquals("ID", exported.get(0)[2]);
        assertEquals("Name", exported.get(0)[3]);
        assertEquals("Label color", exported.get(0)[4]);
        assertEquals("PART", exported.get(1)[1]);
        assertEquals("ARTMESH", exported.get(2)[1]);
        assertEquals("ALIAS", exported.get(3)[1]);

        // Filtered export: only ArtMesh (exclude Part & Alias)
        Path filteredCsv = tempDir.resolve("artmesh-only.csv");
        EditorCsvModelIdsExportOptions meshOnly = new EditorCsvModelIdsExportOptions(
                false, true, false, false, false, false, false, EditorCsvEncoding.UTF_8);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS, filteredCsv, meshOnly))
                        .status());
        List<String[]> meshRows = CsvWireCodec.read(filteredCsv, StandardCharsets.UTF_8);
        assertEquals(2, meshRows.size());
        assertEquals("ARTMESH", meshRows.get(1)[1]);
        assertEquals(host.artMesh.guid.uuid, meshRows.get(1)[0]);

        // GUID-driven import: convert ID, Name, and LabelColor in a single native Undo group
        Path importCsv = tempDir.resolve("import-objects.csv");
        Files.writeString(
                importCsv,
                "GUID,Types,ID,Name,Label color\n"
                        + host.artMesh.guid.uuid
                        + ",ARTMESH,ArtMeshFaceNew,Face Updated,PRESET:#FF0000\n"
                        + host.aliasObj.guid.uuid
                        + ",ALIAS,AliasHeadNew,Head Alias Updated,PRESET:#00FF00\n",
                StandardCharsets.UTF_8);
        EditorCommandResult importRes = ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, importCsv, null));
        assertEquals(EditorCommandResult.Status.EXECUTED, importRes.status());
        assertEquals("ArtMeshFaceNew", host.artMesh.id);
        assertEquals("Face Updated", host.artMesh.localName);
        assertEquals("PRESET:#FF0000", host.artMesh.labelColor);
        assertEquals("AliasHeadNew", host.aliasObj.id);
        assertEquals("Head Alias Updated", host.aliasObj.localName);
        assertEquals(1, host.editMode.beginLabels.size());
        assertEquals(VerifiedEditorFileCommandOperations.CSV_NATIVE_UNDO_LABEL, host.editMode.beginLabels.get(0));
        assertEquals(1, host.editMode.committedCount);
        assertEquals(1, host.csvEngine.refreshCount);
    }

    @Test
    void exportsAndImportsNative11ColumnParametersWithGroupsMultilineDescriptionAndShiftJis() throws Exception {
        NativeCsvFakeHost host = new NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);

        // Export in Shift_JIS (supported on 5.2.00+)
        Path sjisCsv = tempDir.resolve("params-sjis.csv");
        EditorCsvParameterExportOptions exportOpts = new EditorCsvParameterExportOptions(EditorCsvEncoding.SHIFT_JIS);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER, sjisCsv, exportOpts))
                        .status());
        Charset sjis = Charset.forName("Shift_JIS");
        List<String[]> rows = CsvWireCodec.read(sjisCsv, sjis);
        assertEquals(3, rows.size());
        assertEquals(11, rows.get(0).length);
        assertEquals("PARAMETER_GROUP", rows.get(1)[1]);
        assertEquals("ParamGroupHead", rows.get(1)[2]);
        assertEquals("PRESET:#112233", rows.get(1)[10]);
        assertEquals("PARAMETER", rows.get(2)[1]);
        assertEquals("ParamAngleX", rows.get(2)[2]);
        assertEquals("ParamGroupHead", rows.get(2)[4]);

        // Import Shift_JIS CSV with Japanese names, multiline description, ID conversion, and new label color
        Path importSjis = tempDir.resolve("import-params-sjis.csv");
        String content = "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n"
                + host.paramGroup.guid.uuid
                + ",PARAMETER_GROUP,ParamGroupFace,顔のグループ,,,,,, ,PRESET:#AABBCC\n"
                + host.param.guid.uuid
                + ",PARAMETER,ParamHeadX,角度 X,ParamGroupFace,-45.0,5.0,45.0,true,\"1行目\n2行目,カンマ\", \n";
        Files.write(importSjis, content.getBytes(sjis));
        EditorCsvParameterImportOptions importOpts = new EditorCsvParameterImportOptions(EditorCsvEncoding.SHIFT_JIS);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, importSjis, importOpts))
                        .status());

        assertEquals("ParamGroupFace", host.paramGroup.id.idString);
        assertEquals("顔のグループ", host.paramGroup.name);
        assertEquals("PRESET:#AABBCC", host.paramGroup.labelColorText);
        assertEquals("ParamHeadX", host.param.id.idString);
        assertEquals("角度 X", host.param.name);
        assertEquals(-45f, host.param.min);
        assertEquals(5f, host.param.def);
        assertEquals(45f, host.param.max);
        assertTrue(host.param.repeat);
        assertEquals("1行目\n2行目,カンマ", host.param.description);
        assertEquals(1, host.completePack.updateParameterCount);
        assertEquals(1, host.csvEngine.refreshCount);
        assertEquals(1, host.editMode.committedCount);
        assertEquals(VerifiedEditorFileCommandOperations.CSV_NATIVE_UNDO_LABEL, host.editMode.beginLabels.get(0));
    }

    @Test
    void enforcesVersionGatingForShiftJisAndAliasFilterAcrossCubismVersions() throws Exception {
        NativeCsvFakeHost host = new NativeCsvFakeHost();

        // 5.1.03: Shift_JIS is unsupported -> UNSUPPORTED_VERSION across all 4 commands
        VerifiedTypedEditorCommandOperations ops51 = host.ops("5.1.03", false);
        Path csv = tempDir.resolve("gated.csv");
        Files.writeString(csv, "GUID,Types,ID,Name,Label color\n", StandardCharsets.UTF_8);

        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                ops51.execute(resolved(
                                EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                                csv,
                                new EditorCsvModelIdsExportOptions(
                                        true, true, true, true, true, true, false, EditorCsvEncoding.SHIFT_JIS)))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                ops51.execute(resolved(
                                EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                                csv,
                                new EditorCsvModelIdsImportOptions(EditorCsvEncoding.SHIFT_JIS)))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                ops51.execute(resolved(
                                EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                                csv,
                                new EditorCsvParameterExportOptions(EditorCsvEncoding.SHIFT_JIS)))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                ops51.execute(resolved(
                                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                                csv,
                                new EditorCsvParameterImportOptions(EditorCsvEncoding.SHIFT_JIS)))
                        .status());

        // 5.2.03: Shift_JIS works, default 6-arg export works, but explicit includeAliases=true -> UNSUPPORTED_VERSION
        VerifiedTypedEditorCommandOperations ops52 = host.ops("5.2.03", false);
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                ops52.execute(resolved(
                                EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                                csv,
                                EditorCsvModelIdsExportOptions.allTypesIncludingAliases()))
                        .status());
        Path exported52 = tempDir.resolve("export-52.csv");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops52.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS, exported52, null))
                        .status());
        List<String[]> rows52 = CsvWireCodec.read(exported52, StandardCharsets.UTF_8);
        assertEquals(3, rows52.size(), "5.2.03 6-arg filter must export Part + ArtMesh without Alias");
    }

    @Test
    void rejectsInvalidCsvRowsNonModallyWithoutMutatingModelAndRollsBackOnMidBatchFailure() throws Exception {
        NativeCsvFakeHost host = new NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);

        // 1. Invalid Cubism 3.0 ID (contains spaces/illegal chars)
        Path invalidIdCsv = tempDir.resolve("invalid-id.csv");
        Files.writeString(
                invalidIdCsv, "GUID,Types,ID,Name,Label color\n" + host.artMesh.guid.uuid + ",ARTMESH,Bad ID!,Face,\n");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, invalidIdCsv, null))
                        .status());
        assertEquals("ArtMesh1", host.artMesh.id);
        assertEquals(0, host.editMode.beginLabels.size());

        // 2. Duplicate ID colliding with untouched existing Part ID
        Path dupIdCsv = tempDir.resolve("dup-id.csv");
        Files.writeString(
                dupIdCsv, "GUID,Types,ID,Name,Label color\n" + host.artMesh.guid.uuid + ",ARTMESH,PartRoot,Face,\n");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, dupIdCsv, null))
                        .status());
        assertEquals("ArtMesh1", host.artMesh.id);
        assertEquals(0, host.editMode.beginLabels.size());

        // 3. Unknown GUID rejected
        Path unknownGuidCsv = tempDir.resolve("unknown-guid.csv");
        Files.writeString(
                unknownGuidCsv, "GUID,Types,ID,Name,Label color\n" + UUID.randomUUID() + ",ARTMESH,ArtMeshX,Face,\n");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, unknownGuidCsv, null))
                        .status());

        // 4. Invalid parameter bounds (min >= max) rejected before edit begins
        Path badBoundsCsv = tempDir.resolve("bad-bounds.csv");
        Files.writeString(
                badBoundsCsv,
                "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n"
                        + host.param.guid.uuid
                        + ",PARAMETER,ParamAngleX,Angle X,ParamGroupHead,30.0,0.0,-30.0,false,Desc,\n");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, badBoundsCsv, null))
                        .status());
        assertEquals(0, host.editMode.beginLabels.size());

        // 5. Mid-batch apply failure rolls back via GroupUndo.undo() and cancels editMode
        host.aliasObj.failOnApply = true;
        Path failingBatch = tempDir.resolve("mid-batch-fail.csv");
        Files.writeString(
                failingBatch,
                "GUID,Types,ID,Name,Label color\n"
                        + host.artMesh.guid.uuid
                        + ",ARTMESH,ArtMeshTransient,TransientName,\n"
                        + host.aliasObj.guid.uuid
                        + ",ALIAS,AliasBoom,BoomName,\n");
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, failingBatch, null))
                        .status());
        assertEquals("ArtMesh1", host.artMesh.id, "first object ID must roll back via GroupUndo.undo()");
        assertEquals("Face", host.artMesh.localName, "first object name must roll back via GroupUndo.undo()");
        assertEquals(1, host.editMode.abortedCount);
        assertEquals(0, host.editMode.committedCount);
    }

    @Test
    void replaceExistingAtomicallyReplacesParametersAndNestedGroupsAndRollsBackOnFailure() throws Exception {
        NativeCsvFakeHost host = new NativeCsvFakeHost();
        // Add a nested child group under paramGroup to verify child-first deletion order
        NativeCsvFakeHost.FakeParamGroup childGroup = new NativeCsvFakeHost.FakeParamGroup(
                new NativeCsvFakeHost.FakeGuid(UUID.randomUUID()),
                "ParamGroupEyes",
                "Eyes",
                "PRESET:#445566",
                host.paramGroup,
                host.modelSource);
        host.modelSource.groups.add(childGroup);
        NativeCsvFakeHost.FakeParam secondParam = new NativeCsvFakeHost.FakeParam(
                UUID.randomUUID(), "ParamEyeLOpen", "Eye L", childGroup, 0f, 1f, 1f, false, "Eye");
        host.modelSource.params.add(secondParam);

        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05", true);

        // 1. Pre-validation failure (invalid ID / bounds / Part ID collision) must NOT open GroupUndo or delete
        Path badCsv = tempDir.resolve("replace-invalid.csv");
        Files.writeString(
                badCsv,
                "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n"
                        + ",PARAMETER,PartRoot,Collides With Part,,0.0,0.0,1.0,false,,\n",
                StandardCharsets.UTF_8);
        EditorCsvParameterImportOptions replaceOpts =
                new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, true);
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, badCsv, replaceOpts))
                        .status());
        assertEquals(0, host.editMode.beginLabels.size());
        assertEquals(2, host.modelSource.params.size());
        assertEquals(3, host.modelSource.groups.size());

        // 2. Mid-batch failure during replaceExisting rolls back all deletions and creations via single GroupUndo
        host.csvEngine.failOnApplyParamId = "ParamBoom";
        Path failingReplaceCsv = tempDir.resolve("replace-mid-fail.csv");
        Files.writeString(
                failingReplaceCsv,
                "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n"
                        + ",PARAMETER_GROUP,ParamGroupNew,New Group,,,,,,,PRESET:#00FF00\n"
                        + ",PARAMETER,ParamGood,Good,ParamGroupNew,-10.0,0.0,10.0,false,ok,\n"
                        + ",PARAMETER,ParamBoom,Boom,ParamGroupNew,-10.0,0.0,10.0,false,boom,\n",
                StandardCharsets.UTF_8);
        assertEquals(
                EditorCommandResult.Status.FAILED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, failingReplaceCsv, replaceOpts))
                        .status());
        assertEquals(1, host.editMode.abortedCount);
        assertEquals(0, host.editMode.committedCount);
        assertEquals(2, host.modelSource.params.size(), "deleted params must be restored on rollback");
        assertEquals(3, host.modelSource.groups.size(), "deleted groups must be restored on rollback");
        assertTrue(host.modelSource.groups.contains(host.rootGroup));

        // 3. Successful replaceExisting with empty + foreign GUIDs clears old params & non-root groups child-first
        host.csvEngine.failOnApplyParamId = null;
        host.deletedGroupIds.clear();
        Path validReplaceCsv = tempDir.resolve("replace-valid.csv");
        Files.writeString(
                validReplaceCsv,
                "GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color\n"
                        + UUID.randomUUID()
                        + ",PARAMETER_GROUP,ParamGroupBody,Body Group,,,,,,,PRESET:#123456\n"
                        + ",PARAMETER,ParamBodyX,Body X,ParamGroupBody,-15.0,0.0,15.0,false,Replaced X,\n"
                        + UUID.randomUUID()
                        + ",PARAMETER,ParamAngleX,Reused Old ID,,-30.0,0.0,30.0,false,Reused ID,\n",
                StandardCharsets.UTF_8);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, validReplaceCsv, replaceOpts))
                        .status());
        assertEquals(1, host.editMode.committedCount);
        assertEquals(
                List.of("ParamGroupEyes", "ParamGroupHead"),
                host.deletedGroupIds,
                "child group must be deleted before parent group");
        assertTrue(host.modelSource.groups.contains(host.rootGroup), "root parameter group must be preserved");
        assertEquals(2, host.modelSource.groups.size(), "root + 1 new group");
        assertEquals(2, host.modelSource.params.size(), "exactly 2 new params");
        assertEquals("ParamGroupBody", host.modelSource.groups.get(1).id.idString);
        assertEquals("ParamBodyX", host.modelSource.params.get(0).id.idString);
        assertEquals("ParamAngleX", host.modelSource.params.get(1).id.idString);
        assertEquals(1, host.completePack.updateParameterCount);
        assertEquals(1, host.csvEngine.refreshCount);
    }

    @Test
    void emptyGuidExportProducesIdentical11ColumnTemplateAcrossVersionsAndImportsIntoAnotherModel() throws Exception {
        // Export from model A on 5.0.00 (legacy path) and 5.3.05 (native 5.3.04+ helper present)
        NativeCsvFakeHost host50 = new NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops50 = host50.ops("5.0.00", false);
        Path template50 = tempDir.resolve("template-50.csv");
        EditorCsvParameterExportOptions emptyGuidOpts =
                new EditorCsvParameterExportOptions(EditorCsvEncoding.UTF_8, true);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops50.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER, template50, emptyGuidOpts))
                        .status());

        NativeCsvFakeHost host535 = new NativeCsvFakeHost();
        VerifiedTypedEditorCommandOperations ops535 = host535.ops("5.3.05", true);
        Path template535 = tempDir.resolve("template-535.csv");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops535.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER, template535, emptyGuidOpts))
                        .status());

        List<String[]> rows50 = CsvWireCodec.read(template50, StandardCharsets.UTF_8);
        List<String[]> rows535 = CsvWireCodec.read(template535, StandardCharsets.UTF_8);
        assertEquals(3, rows50.size());
        assertEquals(3, rows535.size());
        for (int i = 0; i < rows50.size(); i++) {
            assertEquals(11, rows50.get(i).length);
            assertEquals(11, rows535.get(i).length);
            assertEquals(List.of(rows50.get(i)), List.of(rows535.get(i)));
        }
        assertEquals("", rows50.get(1)[0], "parameter group GUID column must be empty");
        assertEquals("PARAMETER_GROUP", rows50.get(1)[1]);
        assertEquals("", rows50.get(2)[0], "parameter GUID column must be empty");
        assertEquals("PARAMETER", rows50.get(2)[1]);

        // Import the empty-GUID template directly into another model B with replaceExisting = true
        NativeCsvFakeHost targetModel = new NativeCsvFakeHost();
        targetModel.paramGroup.id.idString = "OldGroup";
        targetModel.paramGroup.name = "Old Group";
        targetModel.param.id.idString = "OldParam";
        targetModel.param.name = "Old Param";
        VerifiedTypedEditorCommandOperations targetOps = targetModel.ops("5.1.02", false);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                targetOps
                        .execute(resolved(
                                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                                template535,
                                new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, true)))
                        .status());
        assertEquals(2, targetModel.modelSource.groups.size());
        assertEquals("ParamGroupHead", targetModel.modelSource.groups.get(1).id.idString);
        assertEquals(1, targetModel.modelSource.params.size());
        assertEquals("ParamAngleX", targetModel.modelSource.params.get(0).id.idString);
        assertEquals("ParamGroupHead", targetModel.modelSource.params.get(0).parentGroup.id.idString);
    }

    @Test
    void csvWireCodecHandlesMultilineQuotedFieldsBomAndErrors() {
        List<String[]> input =
                List.of(new String[] {"GUID", "Description"}, new String[] {"abc", "Line 1\n\"Quoted\", Line 2"});
        byte[] encoded = CsvWireCodec.encode(input, StandardCharsets.UTF_8);
        List<String[]> decoded = CsvWireCodec.parse("\uFEFF" + new String(encoded, StandardCharsets.UTF_8));
        assertEquals(2, decoded.size());
        assertEquals("GUID", decoded.get(0)[0]);
        assertEquals("Line 1\n\"Quoted\", Line 2", decoded.get(1)[1]);
        assertThrows(IllegalArgumentException.class, () -> CsvWireCodec.parse("a,\"unterminated"));
        assertFalse(decoded.isEmpty());
    }

    private static ResolvedEditorFileCommand resolved(
            final EditorFileCommand command, final Path file, final EditorFileCommandOptions options) {
        return new ResolvedEditorFileCommand(
                command,
                file,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                options == null ? Optional.empty() : Optional.of(options));
    }

    // -------------------------------------------------------------------------
    // Minimal faithful fake host matching Cubism's native CSV engine contract
    // -------------------------------------------------------------------------

    public static final class NativeCsvFakeHost {
        private static final Pattern VALID_CUBISM_ID = Pattern.compile("^[A-Za-z0-9_]+$");

        public static FakeApp activeApp;
        public static FakeCsvEngine activeCsvEngine;
        public static String[] objectHeader = {"GUID", "Types", "ID", "Name", "Label color"};
        public static String[] paramHeader = {
            "GUID", "Types", "ID", "Name", "Group", "Min", "Default", "Max", "Repeat", "Description", "Label color"
        };
        public static Map<String, FakeObjectHandler> typeHandlers;
        public static FakeIdValidator idValidator = new FakeIdValidator();
        public static FakeParamSetCompanion paramSetCompanion = new FakeParamSetCompanion();
        public static FakeParamGroupGuidCompanion paramGroupGuidCompanion = new FakeParamGroupGuidCompanion();

        final FakeObject partObj = new FakeObject(UUID.randomUUID(), "PART", "PartRoot", "Root Part", "NONE:#FFFFFF");
        final FakeObject artMesh = new FakeObject(UUID.randomUUID(), "ARTMESH", "ArtMesh1", "Face", "NONE:#FFFFFF");
        final FakeObject aliasObj = new FakeObject(UUID.randomUUID(), "ALIAS", "Alias1", "Head Alias", "NONE:#FFFFFF");
        final List<String> deletedGroupIds = new ArrayList<>();
        final FakeParamGroup rootGroup;
        final FakeParamGroup paramGroup;
        final FakeParam param;
        final FakeRootPart rootPart = new FakeRootPart(List.of(partObj, artMesh, aliasObj));
        final FakeModelSource modelSource;
        final FakeParameterSet parameterSet = new FakeParameterSet();
        final FakeModel model = new FakeModel(parameterSet);
        final FakeEditMode editMode = new FakeEditMode();
        final FakeCompletePack completePack = new FakeCompletePack();
        final FakeModelingDoc modelingDoc;
        final FakeModelingView view;
        final FakeApp app;
        final FakeCsvEngine csvEngine = new FakeCsvEngine();

        NativeCsvFakeHost() {
            this.modelSource = new FakeModelSource(
                    rootPart, List.of(partObj, artMesh, aliasObj), List.of(), List.of(), deletedGroupIds);
            this.rootGroup = new FakeParamGroup(
                    FakeParamGroupGuidCompanion.ROOT_GUID, "", "Root", "NONE:#FFFFFF", null, modelSource);
            this.paramGroup = new FakeParamGroup(
                    new FakeGuid(UUID.randomUUID()),
                    "ParamGroupHead",
                    "Head",
                    "PRESET:#112233",
                    rootGroup,
                    modelSource);
            this.param = new FakeParam(
                    UUID.randomUUID(), "ParamAngleX", "Angle X", paramGroup, -30f, 0f, 30f, false, "Head X");
            this.modelSource.groups.add(rootGroup);
            this.modelSource.groups.add(paramGroup);
            this.modelSource.params.add(param);
            this.modelingDoc = new FakeModelingDoc(modelSource, editMode, completePack);
            this.view = new FakeModelingView(modelingDoc, model);
            this.app = new FakeApp(view);
            activeApp = app;
            activeCsvEngine = csvEngine;
            typeHandlers = Map.of(
                    "PART", new FakeObjectHandler("PART"),
                    "ARTMESH", new FakeObjectHandler("ARTMESH"),
                    "ALIAS", new FakeObjectHandler("ALIAS"));
        }

        VerifiedTypedEditorCommandOperations ops(final String cubismVersion, final boolean supportsV53Filter) {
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
                    "currentView",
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

            // Native CSV engine selectors
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.CSV_INSTANCE,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "activeCsvEngine",
                    EditorTestFixtures.type(FakeCsvEngine.class),
                    9));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.CSV_OBJECT_HEADER,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "objectHeader",
                    "[Ljava/lang/String;",
                    9));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_HEADER,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "paramHeader",
                    "[Ljava/lang/String;",
                    9));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.CSV_TYPE_HANDLERS,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "typeHandlers",
                    "Ljava/util/Map;",
                    9));
            if (supportsV53Filter) {
                s.add(StaticSelector.constructor(
                        VerifiedEditorFileCommandOperations.CSV_FILTER_CREATE_V53,
                        EditorTestFixtures.internal(FakeFilter.class),
                        "(ZZZZZZZ)V",
                        1));
            } else {
                s.add(StaticSelector.constructor(
                        VerifiedEditorFileCommandOperations.CSV_FILTER_CREATE_V50,
                        EditorTestFixtures.internal(FakeFilter.class),
                        "(ZZZZZZ)V",
                        1));
            }
            if ("5.3.04".equals(cubismVersion) || "5.3.05".equals(cubismVersion)) {
                s.add(StaticSelector.staticMethod(
                        CsvParameterReplaceSupport.CSV_FORMAT_PARAM_GUID_V534,
                        EditorTestFixtures.internal(FakeCsvEngine.class),
                        "formatParamGuidV534",
                        "(Ljava/lang/Object;" + EditorTestFixtures.type(FakeGuid.class) + ")Ljava/lang/String;",
                        9));
            }
            s.add(StaticSelector.staticMethod(
                    VerifiedEditorFileCommandOperations.CSV_COLLECT_OBJECT_ROWS,
                    EditorTestFixtures.internal(FakeCsvEngine.class),
                    "collectObjectRows",
                    "(" + EditorTestFixtures.type(FakeFilter.class) + "Ljava/util/ArrayList;Ljava/util/List;)V",
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARSE_OBJECT_ROW,
                    FakeCsvEngine.class,
                    "parseObjectRow",
                    "(I[Ljava/lang/String;)L" + FakeObjectRow.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARSE_PARAM_ROW,
                    FakeCsvEngine.class,
                    "parseParamRow",
                    "(I[Ljava/lang/String;Z)L" + FakeParamRow.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_APPLY_PARAM_GROUP,
                    FakeCsvEngine.class,
                    "applyParamGroup",
                    "(L" + FakeParamRow.class.getName().replace('.', '/') + ";L"
                            + FakeModelSource.class.getName().replace('.', '/') + ";L"
                            + FakeGroupUndo.class.getName().replace('.', '/') + ";)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_APPLY_PARAM,
                    FakeCsvEngine.class,
                    "applyParam",
                    "(L" + FakeParamRow.class.getName().replace('.', '/') + ";L"
                            + FakeModelSource.class.getName().replace('.', '/') + ";L"
                            + FakeGroupUndo.class.getName().replace('.', '/') + ";)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_REFRESH_DOCUMENT,
                    FakeCsvEngine.class,
                    "refreshDocument",
                    "(L" + FakeModelingDoc.class.getName().replace('.', '/') + ";L"
                            + FakeModelingView.class.getName().replace('.', '/') + ";)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_OBJECT_ROW_GUID,
                    FakeObjectRow.class,
                    "guid",
                    "()Ljava/util/UUID;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_OBJECT_ROW_TYPE,
                    FakeObjectRow.class,
                    "type",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_OBJECT_ROW_ID,
                    FakeObjectRow.class,
                    "id",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_OBJECT_ROW_NAME,
                    FakeObjectRow.class,
                    "name",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_GUID,
                    FakeParamRow.class,
                    "guid",
                    "()Ljava/util/UUID;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_TYPE,
                    FakeParamRow.class,
                    "type",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_ID,
                    FakeParamRow.class,
                    "id",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_NAME,
                    FakeParamRow.class,
                    "name",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_MIN, FakeParamRow.class, "min", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_DEFAULT, FakeParamRow.class, "def", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_PARAM_ROW_MAX, FakeParamRow.class, "max", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.CSV_HANDLER_APPLY,
                    FakeObjectHandler.class,
                    "apply",
                    "(L" + FakeModelSource.class.getName().replace('.', '/') + ";L"
                            + FakeObjectRow.class.getName().replace('.', '/') + ";L"
                            + FakeGroupUndo.class.getName().replace('.', '/') + ";)V"));

            // Supporting selectors
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_ROOT_PART,
                    FakeModelSource.class,
                    "getRootPart",
                    "()L" + FakeRootPart.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PART_CHILDREN,
                    FakeRootPart.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_OBJECTS,
                    FakeModelSource.class,
                    "allObjects",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_ID,
                    FakeObject.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_NAME,
                    FakeObject.class,
                    "getName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_GUID,
                    FakeObject.class,
                    "getGuid",
                    "()L" + FakeGuid.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_GUID_VALUE,
                    FakeGuid.class,
                    "getUuidString",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_HANDLER,
                    FakeModelSource.class,
                    "getHandler",
                    "()L" + FakeModelHandler.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_HANDLER_ID_TABLE,
                    FakeModelHandler.class,
                    "idTable",
                    "()L" + FakeIdTable.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    CsvParameterReplaceSupport.MODEL_HANDLER_REMOVE_PARAM,
                    FakeModelHandler.class,
                    "removeParam",
                    "("
                            + EditorTestFixtures.type(FakeGuid.class)
                            + EditorTestFixtures.type(FakeParameterSet.class)
                            + "Z)"
                            + EditorTestFixtures.type(FakeUndoable.class)));
            s.add(EditorTestFixtures.method(
                    CsvParameterReplaceSupport.MODELING_VIEW_MODEL,
                    FakeModelingView.class,
                    "getModel",
                    "()" + EditorTestFixtures.type(FakeModel.class)));
            s.add(EditorTestFixtures.method(
                    CsvParameterReplaceSupport.MODEL_PARAMETER_SET,
                    FakeModel.class,
                    "getParameterSet",
                    "()" + EditorTestFixtures.type(FakeParameterSet.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ID_TABLE_ALL_IDS,
                    FakeIdTable.class,
                    "allIds",
                    "()Ljava/util/List;"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.ID_VALIDATOR_INSTANCE,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "idValidator",
                    EditorTestFixtures.type(FakeIdValidator.class),
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ID_VALIDATOR_IS_VALID,
                    FakeIdValidator.class,
                    "isValid",
                    "(Ljava/lang/String;Z)Z"));

            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.PARAM_SET_COMPANION,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "paramSetCompanion",
                    EditorTestFixtures.type(FakeParamSetCompanion.class),
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_GROUPS,
                    FakeParamSetCompanion.class,
                    "groups",
                    "(L" + FakeModelSource.class.getName().replace('.', '/') + ";)Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_PARAMS,
                    FakeParamSetCompanion.class,
                    "params",
                    "(L" + FakeModelSource.class.getName().replace('.', '/') + ";)Ljava/util/List;"));
            s.add(StaticSelector.field(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_GUID_COMPANION,
                    EditorTestFixtures.internal(NativeCsvFakeHost.class),
                    "paramGroupGuidCompanion",
                    EditorTestFixtures.type(FakeParamGroupGuidCompanion.class),
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_GUID_ROOT,
                    FakeParamGroupGuidCompanion.class,
                    "root",
                    "()L" + FakeGuid.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_GUID,
                    FakeParamGroup.class,
                    "getGuid",
                    "()L" + FakeGuid.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_ID,
                    FakeParamGroup.class,
                    "getId",
                    "()L" + FakeIdObj.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_ID_STRING,
                    FakeIdObj.class,
                    "getIdString",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_NAME,
                    FakeParamGroup.class,
                    "getName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_LABEL_COLOR,
                    FakeParamGroup.class,
                    "getLabelColor",
                    "()L" + FakeLabelColor.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GROUP_VISIBILITY_COLOR,
                    FakeParamGroup.class,
                    "getVisibilityColor",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    CsvParameterReplaceSupport.PARAM_GROUP_PARENT_GROUP,
                    FakeParamGroup.class,
                    "getParentGroup",
                    "()" + EditorTestFixtures.type(FakeParamGroup.class)));
            s.add(EditorTestFixtures.method(
                    CsvParameterReplaceSupport.PARAM_GROUP_HANDLER,
                    FakeParamGroup.class,
                    "getHandler",
                    "()" + EditorTestFixtures.type(FakeParamGroupHandler.class)));
            s.add(EditorTestFixtures.method(
                    CsvParameterReplaceSupport.PARAM_GROUP_HANDLER_REMOVE_GROUP,
                    FakeParamGroupHandler.class,
                    "removeGroup",
                    "("
                            + EditorTestFixtures.type(FakeParamGroup.class)
                            + EditorTestFixtures.type(FakeParameterSet.class)
                            + "ZZ)"
                            + EditorTestFixtures.type(FakeUndoable.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.LABEL_COLOR_TYPE,
                    FakeLabelColor.class,
                    "getLabelType",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GUID,
                    FakeParam.class,
                    "getGuid",
                    "()L" + FakeGuid.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_ID,
                    FakeParam.class,
                    "getId",
                    "()L" + FakeIdObj.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_ID_STRING,
                    FakeIdObj.class,
                    "getIdString",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_NAME,
                    FakeParam.class,
                    "getName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_PARENT_GROUP,
                    FakeParam.class,
                    "getParentGroup",
                    "()L" + FakeParamGroup.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_MIN, FakeParam.class, "getMinValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_DEFAULT, FakeParam.class, "getDefaultValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_MAX, FakeParam.class, "getMaxValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_IS_REPEAT, FakeParam.class, "isRepeat", "()Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_DESCRIPTION,
                    FakeParam.class,
                    "getDescription",
                    "()Ljava/lang/String;"));

            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODELING_DOC_EDIT_MODE,
                    FakeModelingDoc.class,
                    "getCurrentEditMode",
                    "()L" + FakeEditMode.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODELING_DOC_COMPLETE_PACK,
                    FakeModelingDoc.class,
                    "getCompletePack",
                    "()L" + FakeCompletePack.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.COMPLETE_PACK_UPDATE_PARAMETER,
                    FakeCompletePack.class,
                    "updateParameter",
                    "(Z)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_EDIT_MODE_IS_EDITING,
                    FakeEditMode.class,
                    "isEditing",
                    "()Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_EDIT_MODE_BEGIN_EDIT,
                    FakeEditMode.class,
                    "beginEdit",
                    "(Ljava/lang/String;)L" + FakeGroupUndo.class.getName().replace('.', '/') + ";"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_SCENE_EDIT_MODE_END_EDIT,
                    FakeEditMode.class,
                    "endEdit",
                    "(ZLjava/lang/Object;)Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.FILE_GROUP_UNDO_ADD_EDIT,
                    FakeGroupUndo.class,
                    "addEdit",
                    "(" + EditorTestFixtures.type(FakeUndoable.class) + "Z)Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.GROUP_UNDO_UNDO, FakeGroupUndo.class, "undo", "()V"));

            VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    cubismVersion,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    s,
                    NativeCsvFakeHost.class.getClassLoader());
            final EditorAuthoringWriter fakeAuthoringWriter = new EditorAuthoringWriter() {
                @Override
                public EditorAuthoringTransactionCoordinator coordinator() {
                    return null;
                }

                @Override
                public void apply(final EditorAuthoringWrite write) {
                    if (editMode.isEditing()) {
                        throw new IllegalStateException("Already editing");
                    }
                    final FakeGroupUndo groupUndo = editMode.beginEdit(write.label());
                    final EditorUndoContribution contribution = write.contribution(() -> true);
                    try {
                        contribution.undoAdmission().admit(groupUndo, contribution.standaloneLabel());
                        contribution.mutation().run();
                        if (!contribution.applied().getAsBoolean()) {
                            throw new IllegalStateException("Postcondition readback failed");
                        }
                        editMode.endEdit(true, null);
                        contribution.afterCommit().run();
                    } catch (RuntimeException failure) {
                        groupUndo.undo();
                        editMode.endEdit(false, null);
                        throw failure;
                    }
                }
            };
            return new VerifiedTypedEditorCommandOperations(
                    resolver,
                    null,
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    null,
                    null,
                    null,
                    null,
                    null,
                    fakeAuthoringWriter,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        public static final class FakeApp {
            final FakeModelingView view;

            FakeApp(FakeModelingView view) {
                this.view = view;
            }

            public static FakeApp instance() {
                return activeApp;
            }

            public Object currentView() {
                return view;
            }
        }

        public static final class FakeModelingView {
            final FakeModelingDoc doc;
            final FakeModel model;

            FakeModelingView(FakeModelingDoc doc, FakeModel model) {
                this.doc = doc;
                this.model = model;
            }

            public FakeModelingDoc doc() {
                return doc;
            }

            public FakeModel getModel() {
                return model;
            }
        }

        public static final class FakeModel {
            final FakeParameterSet parameterSet;

            FakeModel(FakeParameterSet parameterSet) {
                this.parameterSet = parameterSet;
            }

            public FakeParameterSet getParameterSet() {
                return parameterSet;
            }
        }

        public static final class FakeParameterSet {}

        public static final class FakeUndoable {
            final Runnable undoAction;

            FakeUndoable(Runnable undoAction) {
                this.undoAction = undoAction;
            }
        }

        public static final class FakeModelingDoc {
            final FakeModelSource source;
            final FakeEditMode editMode;
            final FakeCompletePack completePack;

            FakeModelingDoc(FakeModelSource source, FakeEditMode editMode, FakeCompletePack completePack) {
                this.source = source;
                this.editMode = editMode;
                this.completePack = completePack;
            }

            public FakeModelSource modelSource() {
                return source;
            }

            public FakeEditMode getCurrentEditMode() {
                return editMode;
            }

            public FakeCompletePack getCompletePack() {
                return completePack;
            }
        }

        public static final class FakeCompletePack {
            int updateParameterCount;

            public void updateParameter(boolean flag) {
                updateParameterCount++;
            }
        }

        public static final class FakeEditMode {
            boolean editing;
            final List<String> beginLabels = new ArrayList<>();
            int committedCount;
            int abortedCount;

            public boolean isEditing() {
                return editing;
            }

            public FakeGroupUndo beginEdit(String label) {
                editing = true;
                beginLabels.add(label);
                return new FakeGroupUndo();
            }

            public boolean endEdit(boolean commit, Object ignored) {
                editing = false;
                if (commit) {
                    committedCount++;
                } else {
                    abortedCount++;
                }
                return true;
            }
        }

        public static final class FakeGroupUndo {
            final List<Runnable> undos = new ArrayList<>();

            void add(Runnable undo) {
                undos.add(undo);
            }

            public boolean addEdit(FakeUndoable undoable, boolean flag) {
                if (undoable != null) {
                    undos.add(undoable.undoAction);
                }
                return true;
            }

            public void undo() {
                for (int i = undos.size() - 1; i >= 0; i--) {
                    undos.get(i).run();
                }
            }
        }

        public static final class FakeGuid {
            final String uuid;

            FakeGuid(UUID uuid) {
                this.uuid = uuid.toString();
            }

            public String getUuidString() {
                return uuid;
            }
        }

        public static final class FakeIdObj {
            String idString;

            FakeIdObj(String idString) {
                this.idString = idString;
            }

            public String getIdString() {
                return idString;
            }
        }

        public static final class FakeLabelColor {
            String type;

            FakeLabelColor(String type) {
                this.type = type;
            }

            public String getLabelType() {
                return type;
            }
        }

        public static final class FakeRootPart {
            final List<FakeObject> children;

            FakeRootPart(List<FakeObject> children) {
                this.children = children;
            }

            public List<FakeObject> getChildren() {
                return children;
            }
        }

        public static final class FakeModelSource {
            final FakeRootPart rootPart;
            final List<FakeObject> objects;
            final List<FakeParamGroup> groups;
            final List<FakeParam> params;
            final List<String> deletedGroupIds;
            final FakeModelHandler handler;

            FakeModelSource(
                    FakeRootPart rootPart,
                    List<FakeObject> objects,
                    List<FakeParamGroup> groups,
                    List<FakeParam> params,
                    List<String> deletedGroupIds) {
                this.rootPart = rootPart;
                this.objects = new ArrayList<>(objects);
                this.groups = new ArrayList<>(groups);
                this.params = new ArrayList<>(params);
                this.deletedGroupIds = deletedGroupIds;
                this.handler = new FakeModelHandler(this);
            }

            public FakeRootPart getRootPart() {
                return rootPart;
            }

            public List<FakeObject> allObjects() {
                return objects;
            }

            public FakeModelHandler getHandler() {
                return handler;
            }
        }

        public static final class FakeModelHandler {
            final FakeModelSource source;
            final FakeIdTable table;

            FakeModelHandler(FakeModelSource source) {
                this.source = source;
                this.table = new FakeIdTable(source);
            }

            public FakeIdTable idTable() {
                return table;
            }

            public FakeUndoable removeParam(FakeGuid paramGuid, FakeParameterSet paramSet, boolean flag) {
                for (int i = 0; i < source.params.size(); i++) {
                    FakeParam p = source.params.get(i);
                    if (p.guid.uuid.equals(paramGuid.uuid)) {
                        int idx = i;
                        source.params.remove(i);
                        return new FakeUndoable(() -> source.params.add(Math.min(idx, source.params.size()), p));
                    }
                }
                return null;
            }
        }

        public static final class FakeIdTable {
            final FakeModelSource source;

            FakeIdTable(FakeModelSource source) {
                this.source = source;
            }

            public List<String> allIds() {
                List<String> ids = new ArrayList<>();
                for (FakeObject o : source.objects) ids.add(o.id);
                for (FakeParamGroup g : source.groups) {
                    if (!g.id.idString.isEmpty()) ids.add(g.id.idString);
                }
                for (FakeParam p : source.params) ids.add(p.id.idString);
                return ids;
            }
        }

        public static final class FakeIdValidator {
            public boolean isValid(String id, boolean cubism3) {
                return id != null && VALID_CUBISM_ID.matcher(id).matches();
            }
        }

        public static final class FakeObject {
            final FakeGuid guid;
            final String type;
            String id;
            String localName;
            String labelColor;
            boolean failOnApply;

            FakeObject(UUID uuid, String type, String id, String localName, String labelColor) {
                this.guid = new FakeGuid(uuid);
                this.type = type;
                this.id = id;
                this.localName = localName;
                this.labelColor = labelColor;
            }

            public FakeGuid getGuid() {
                return guid;
            }

            public String getId() {
                return id;
            }

            public String getName() {
                return localName;
            }
        }

        public static final class FakeParamGroup {
            final FakeGuid guid;
            final FakeIdObj id;
            String name;
            String labelColorText;
            FakeParamGroup parentGroup;
            final FakeParamGroupHandler handler;

            FakeParamGroup(
                    FakeGuid guid,
                    String id,
                    String name,
                    String labelColorText,
                    FakeParamGroup parentGroup,
                    FakeModelSource source) {
                this.guid = guid;
                this.id = new FakeIdObj(id);
                this.name = name;
                this.labelColorText = labelColorText;
                this.parentGroup = parentGroup;
                this.handler = new FakeParamGroupHandler(source);
            }

            public FakeGuid getGuid() {
                return guid;
            }

            public FakeIdObj getId() {
                return id;
            }

            public String getName() {
                return name;
            }

            public FakeParamGroup getParentGroup() {
                return parentGroup;
            }

            public FakeParamGroupHandler getHandler() {
                return handler;
            }

            public FakeLabelColor getLabelColor() {
                int colon = labelColorText.indexOf(':');
                return new FakeLabelColor(colon >= 0 ? labelColorText.substring(0, colon) : "NONE");
            }

            public String getVisibilityColor() {
                int colon = labelColorText.indexOf(':');
                return colon >= 0 ? labelColorText.substring(colon + 1) : "#FFFFFF";
            }
        }

        public static final class FakeParamGroupHandler {
            final FakeModelSource source;

            FakeParamGroupHandler(FakeModelSource source) {
                this.source = source;
            }

            public FakeUndoable removeGroup(
                    FakeParamGroup group, FakeParameterSet paramSet, boolean flag1, boolean flag2) {
                int idx = source.groups.indexOf(group);
                if (idx >= 0) {
                    source.groups.remove(idx);
                    source.deletedGroupIds.add(group.id.idString);
                    return new FakeUndoable(() -> source.groups.add(Math.min(idx, source.groups.size()), group));
                }
                return null;
            }
        }

        public static final class FakeParam {
            final FakeGuid guid;
            final FakeIdObj id;
            String name;
            FakeParamGroup parentGroup;
            float min;
            float def;
            float max;
            boolean repeat;
            String description;

            FakeParam(
                    UUID uuid,
                    String id,
                    String name,
                    FakeParamGroup parentGroup,
                    float min,
                    float def,
                    float max,
                    boolean repeat,
                    String description) {
                this.guid = new FakeGuid(uuid);
                this.id = new FakeIdObj(id);
                this.name = name;
                this.parentGroup = parentGroup;
                this.min = min;
                this.def = def;
                this.max = max;
                this.repeat = repeat;
                this.description = description;
            }

            public FakeGuid getGuid() {
                return guid;
            }

            public FakeIdObj getId() {
                return id;
            }

            public String getName() {
                return name;
            }

            public FakeParamGroup getParentGroup() {
                return parentGroup;
            }

            public float getMinValue() {
                return min;
            }

            public float getDefaultValue() {
                return def;
            }

            public float getMaxValue() {
                return max;
            }

            public boolean isRepeat() {
                return repeat;
            }

            public String getDescription() {
                return description;
            }
        }

        public static final class FakeParamSetCompanion {
            public List<FakeParamGroup> groups(FakeModelSource source) {
                return source.groups;
            }

            public List<FakeParam> params(FakeModelSource source) {
                return source.params;
            }
        }

        public static final class FakeParamGroupGuidCompanion {
            static final FakeGuid ROOT_GUID = new FakeGuid(new UUID(0L, 0L));

            public FakeGuid root() {
                return ROOT_GUID;
            }
        }

        public static final class FakeFilter {
            final boolean parts;
            final boolean artMeshes;
            final boolean artPaths;
            final boolean warpDeformers;
            final boolean rotationDeformers;
            final boolean glues;
            final boolean aliases;

            public FakeFilter(
                    boolean parts,
                    boolean artMeshes,
                    boolean artPaths,
                    boolean warpDeformers,
                    boolean rotationDeformers,
                    boolean glues) {
                this(parts, artMeshes, artPaths, warpDeformers, rotationDeformers, glues, false);
            }

            public FakeFilter(
                    boolean parts,
                    boolean artMeshes,
                    boolean artPaths,
                    boolean warpDeformers,
                    boolean rotationDeformers,
                    boolean glues,
                    boolean aliases) {
                this.parts = parts;
                this.artMeshes = artMeshes;
                this.artPaths = artPaths;
                this.warpDeformers = warpDeformers;
                this.rotationDeformers = rotationDeformers;
                this.glues = glues;
                this.aliases = aliases;
            }

            boolean allows(String type) {
                return switch (type) {
                    case "PART" -> parts;
                    case "ARTMESH" -> artMeshes;
                    case "ARTPATH" -> artPaths;
                    case "WARPDEFORMER" -> warpDeformers;
                    case "ROTATIONDEFORMER" -> rotationDeformers;
                    case "GLUE" -> glues;
                    case "ALIAS" -> aliases;
                    default -> false;
                };
            }
        }

        public static final class FakeObjectRow {
            final UUID guid;
            final String type;
            final String id;
            final String name;
            final String labelColor;

            FakeObjectRow(UUID guid, String type, String id, String name, String labelColor) {
                this.guid = guid;
                this.type = type;
                this.id = id;
                this.name = name;
                this.labelColor = labelColor;
            }

            public UUID guid() {
                return guid;
            }

            public String type() {
                return type;
            }

            public String id() {
                return id;
            }

            public String name() {
                return name;
            }
        }

        public static final class FakeParamRow {
            final UUID guid;
            final String type;
            final String id;
            final String name;
            final String group;
            final float min;
            final float def;
            final float max;
            final boolean repeat;
            final String desc;
            final String labelColor;

            FakeParamRow(
                    UUID guid,
                    String type,
                    String id,
                    String name,
                    String group,
                    float min,
                    float def,
                    float max,
                    boolean repeat,
                    String desc,
                    String labelColor) {
                this.guid = guid;
                this.type = type;
                this.id = id;
                this.name = name;
                this.group = group;
                this.min = min;
                this.def = def;
                this.max = max;
                this.repeat = repeat;
                this.desc = desc;
                this.labelColor = labelColor;
            }

            public UUID guid() {
                return guid;
            }

            public String type() {
                return type;
            }

            public String id() {
                return id;
            }

            public String name() {
                return name;
            }

            public float min() {
                return min;
            }

            public float def() {
                return def;
            }

            public float max() {
                return max;
            }
        }

        public static final class FakeObjectHandler {
            final String expectedType;

            FakeObjectHandler(String expectedType) {
                this.expectedType = expectedType;
            }

            public void apply(FakeModelSource source, FakeObjectRow row, FakeGroupUndo groupUndo) {
                for (FakeObject obj : source.objects) {
                    if (obj.guid.uuid.equals(row.guid.toString())) {
                        if (obj.failOnApply) {
                            throw new IllegalStateException("injected apply failure");
                        }
                        String prevId = obj.id;
                        String prevName = obj.localName;
                        String prevColor = obj.labelColor;
                        groupUndo.add(() -> {
                            obj.id = prevId;
                            obj.localName = prevName;
                            obj.labelColor = prevColor;
                        });
                        obj.id = row.id;
                        obj.localName = row.name;
                        if (row.labelColor != null && !row.labelColor.isBlank()) {
                            obj.labelColor = row.labelColor;
                        }
                        return;
                    }
                }
            }
        }

        public static final class FakeCsvEngine {
            int refreshCount;
            String failOnApplyParamId;

            public static String formatParamGuidV534(Object dialog, FakeGuid guid) {
                return dialog == null ? "" : guid.getUuidString();
            }

            public static void collectObjectRows(FakeFilter filter, ArrayList<String[]> out, List<?> children) {
                for (Object item : children) {
                    FakeObject obj = (FakeObject) item;
                    if (filter.allows(obj.type)) {
                        out.add(new String[] {obj.guid.uuid, obj.type, obj.id, obj.localName, obj.labelColor});
                    }
                }
            }

            public FakeObjectRow parseObjectRow(int lineIndex, String[] row) {
                UUID guid = UUID.fromString(row[0].trim());
                String labelColor = row.length > 4 ? row[4] : "";
                return new FakeObjectRow(guid, row[1], row[2], row[3], labelColor);
            }

            public FakeParamRow parseParamRow(int lineIndex, String[] row, boolean isNew) {
                UUID guid = isNew || row[0].isBlank() ? null : UUID.fromString(row[0].trim());
                String type = row[1];
                boolean isParam = "PARAMETER".equals(type);
                float min = isParam ? Float.parseFloat(row[5]) : 0f;
                float def = isParam ? Float.parseFloat(row[6]) : 0f;
                float max = isParam ? Float.parseFloat(row[7]) : 0f;
                boolean repeat = isParam && Boolean.parseBoolean(row[8]);
                String desc = isParam && row.length > 9 ? row[9] : "";
                String labelColor = "PARAMETER_GROUP".equals(type) && row.length > 10 ? row[10] : "";
                return new FakeParamRow(guid, type, row[2], row[3], row[4], min, def, max, repeat, desc, labelColor);
            }

            public void applyParamGroup(FakeParamRow row, FakeModelSource source, FakeGroupUndo groupUndo) {
                for (FakeParamGroup g : source.groups) {
                    if (row.guid != null && g.guid.uuid.equals(row.guid.toString())) {
                        String prevId = g.id.idString;
                        String prevName = g.name;
                        String prevColor = g.labelColorText;
                        groupUndo.add(() -> {
                            g.id.idString = prevId;
                            g.name = prevName;
                            g.labelColorText = prevColor;
                        });
                        g.id.idString = row.id;
                        g.name = row.name;
                        if (!row.labelColor.isBlank()) {
                            g.labelColorText = row.labelColor;
                        }
                        return;
                    }
                }
                FakeParamGroup root = source.groups.isEmpty() ? null : source.groups.get(0);
                FakeParamGroup created = new FakeParamGroup(
                        new FakeGuid(UUID.randomUUID()),
                        row.id,
                        row.name,
                        row.labelColor.isBlank() ? "NONE:#FFFFFF" : row.labelColor,
                        root,
                        source);
                source.groups.add(created);
                groupUndo.add(() -> source.groups.remove(created));
            }

            public void applyParam(FakeParamRow row, FakeModelSource source, FakeGroupUndo groupUndo) {
                if (failOnApplyParamId != null && failOnApplyParamId.equals(row.id)) {
                    throw new IllegalStateException("injected param apply failure: " + row.id);
                }
                Map<String, FakeParamGroup> groupsById = new LinkedHashMap<>();
                for (FakeParamGroup g : source.groups) {
                    groupsById.put(g.id.idString, g);
                }
                for (FakeParam p : source.params) {
                    if (row.guid != null && p.guid.uuid.equals(row.guid.toString())) {
                        String prevId = p.id.idString;
                        String prevName = p.name;
                        FakeParamGroup prevGroup = p.parentGroup;
                        float prevMin = p.min;
                        float prevDef = p.def;
                        float prevMax = p.max;
                        boolean prevRepeat = p.repeat;
                        String prevDesc = p.description;
                        groupUndo.add(() -> {
                            p.id.idString = prevId;
                            p.name = prevName;
                            p.parentGroup = prevGroup;
                            p.min = prevMin;
                            p.def = prevDef;
                            p.max = prevMax;
                            p.repeat = prevRepeat;
                            p.description = prevDesc;
                        });
                        p.id.idString = row.id;
                        p.name = row.name;
                        if (groupsById.containsKey(row.group)) {
                            p.parentGroup = groupsById.get(row.group);
                        }
                        p.min = row.min;
                        p.def = row.def;
                        p.max = row.max;
                        p.repeat = row.repeat;
                        p.description = row.desc;
                        return;
                    }
                }
                FakeParamGroup parent =
                        groupsById.getOrDefault(row.group, source.groups.isEmpty() ? null : source.groups.get(0));
                FakeParam created = new FakeParam(
                        UUID.randomUUID(), row.id, row.name, parent, row.min, row.def, row.max, row.repeat, row.desc);
                source.params.add(created);
                groupUndo.add(() -> source.params.remove(created));
            }

            public void refreshDocument(FakeModelingDoc doc, FakeModelingView view) {
                refreshCount++;
            }
        }
    }
}
