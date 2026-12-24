package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class HostConflictPolygonReportTest {

    @Test
    void enforcesDrawableAndReportInvariants() {
        final DrawableConflictPolygonCount zero = new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh0"), 0);
        final DrawableConflictPolygonCount two = new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh1"), 2);
        final List<DrawableConflictPolygonCount> mutable = new ArrayList<>(List.of(zero, two));
        final HostConflictPolygonReport report = new HostConflictPolygonReport(true, 2, mutable);
        mutable.clear();

        assertTrue(report.hasConflictPolygons());
        assertEquals(2, report.totalConflictPolygonCount());
        assertEquals(2, report.drawables().size());
        assertThrows(
                UnsupportedOperationException.class, () -> report.drawables().add(zero));

        final HostConflictPolygonReport clean = new HostConflictPolygonReport(false, 0, List.of(zero));
        assertFalse(clean.hasConflictPolygons());
        assertEquals(0, clean.totalConflictPolygonCount());

        assertThrows(IllegalArgumentException.class, () -> new DrawableConflictPolygonCount(new ArtMeshId("A"), -1));
        assertThrows(NullPointerException.class, () -> new DrawableConflictPolygonCount(null, 0));
        assertThrows(IllegalArgumentException.class, () -> new HostConflictPolygonReport(true, -1, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new HostConflictPolygonReport(false, 2, List.of(two)));
        assertThrows(IllegalArgumentException.class, () -> new HostConflictPolygonReport(true, 0, List.of(zero)));
    }

    @Test
    void validatesAllThirteenNewWave2Wave3AndResolvedParameterizedRequests() {
        assertEquals(EditorParameterizedCommand.CREATE_YURE, new EditorCreateYureRequest(true, "TOP", false).command());
        assertThrows(IllegalArgumentException.class, () -> new EditorCreateYureRequest(true, " ", false));

        assertEquals(EditorParameterizedCommand.BLEND_SHAPE, new EditorBlendShapeRequest().command());

        assertEquals(
                EditorParameterizedCommand.TEXTURE_ATLAS,
                new EditorTextureAtlasRequest(2048, 2048, "Atlas0").command());
        assertThrows(IllegalArgumentException.class, () -> new EditorTextureAtlasRequest(0, 1024, "A"));
        assertThrows(IllegalArgumentException.class, () -> new EditorTextureAtlasRequest(1024, 1024, " "));

        assertEquals(
                EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                new EditorDisplayMultiPasteShapeDialogRequest(true).command());
        assertEquals(
                EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
                new EditorPasteBlendSettingRequest(true, 0.5f).command());
        assertThrows(IllegalArgumentException.class, () -> new EditorPasteBlendSettingRequest(true, 1.5f));

        assertEquals(
                EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
                new EditorParameterBookmarkSettingRequest(true, false, true, 80, 90, 100, false).command());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterBookmarkSettingRequest(true, false, true, -1, 50, 100, false));

        assertEquals(
                EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING,
                new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "Eye parameters").command());
        assertThrows(IllegalArgumentException.class, () -> new EditorParameterGroupSettingRequest(" ", "Eyes", ""));

        assertEquals(
                EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
                new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false).command());
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterSettingRequest("ParamAngleX", "Angle X", 30.0f, 0.0f, -30.0f, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 50.0f, 30.0f, false));

        assertEquals(
                EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                new EditorMorphTargetConstraintEditRequest(
                                EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f)
                        .command());
        assertThrows(
                NullPointerException.class,
                () -> new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.ADD, null, "ParamA", 0.0f, 0.5f));

        assertEquals(EditorParameterizedCommand.SHOW_VIEWER, new EditorShowViewerRequest(true).command());
        assertEquals(
                EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG,
                new EditorValidateDeformerDialogRequest().command());
        assertEquals(
                EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG,
                new EditorValidateParameterMappingDialogRequest().command());
        assertEquals(EditorParameterizedCommand.CONVERT_ID_MODEL, new EditorConvertIdModelRequest().command());
    }
}
