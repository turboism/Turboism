package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void enforcesQueryDiagnosticAndHighlightInvariants() {
        final HostConflictPolygonQuery countsOnly = HostConflictPolygonQuery.countsOnly();
        assertFalse(countsOnly.includeVertices());
        assertTrue(countsOnly.includeZeroCounts());
        assertTrue(countsOnly.drawableIds().isEmpty());

        final HostConflictPolygonQuery withVertices = HostConflictPolygonQuery.withVertices();
        assertTrue(withVertices.includeVertices());
        assertFalse(withVertices.includeZeroCounts());
        assertEquals(HostConflictPolygonQuery.DEFAULT_MAX_VERTICES_PER_DRAWABLE, withVertices.maxVerticesPerDrawable());
        assertEquals(HostConflictPolygonQuery.DEFAULT_MAX_TOTAL_VERTICES, withVertices.maxTotalVertices());

        assertThrows(IllegalArgumentException.class, () -> new HostConflictPolygonQuery(true, true, List.of(), 0, 100));
        assertThrows(IllegalArgumentException.class, () -> new HostConflictPolygonQuery(true, true, List.of(), 100, 0));
        assertThrows(IllegalArgumentException.class, () -> new HostConflictPolygonQuery(false, true, List.of(), -1, 0));

        final List<Point2> tri = List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f));
        final DrawableConflictPolygonDiagnostic truncated =
                new DrawableConflictPolygonDiagnostic(new ArtMeshId("ArtMesh1"), 2, tri, 6, true);
        final HostConflictPolygonDiagnosticReport report =
                HostConflictPolygonDiagnosticReport.fromDrawables(List.of(truncated));
        assertTrue(report.hasConflictPolygons());
        assertEquals(2, report.totalConflictPolygonCount());
        assertTrue(report.verticesTruncated());
        assertThrows(
                IllegalArgumentException.class,
                () -> new DrawableConflictPolygonDiagnostic(new ArtMeshId("A"), 1, tri, 6, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DrawableConflictPolygonDiagnostic(new ArtMeshId("A"), 1, tri, 2, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HostConflictPolygonDiagnosticReport(true, 2, false, List.of(truncated)));

        final HostConflictPolygonHighlightState highlight =
                new HostConflictPolygonHighlightState(true, new Color(1.0f, 0.0f, 1.0f, 0.8f));
        assertTrue(highlight.enabled());
        assertEquals(0.8f, highlight.color().alpha());
        assertThrows(
                IllegalArgumentException.class,
                () -> new HostConflictPolygonHighlightState(true, new Color(1.1f, 0.0f, 0.0f, 1.0f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new HostConflictPolygonHighlightState(true, new Color(0.0f, -0.1f, 0.0f, 1.0f)));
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

        final EditorParameterGroupSettingRequest legacyGroupRequest =
                new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "Eye parameters");
        assertEquals(EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING, legacyGroupRequest.command());
        assertNull(legacyGroupRequest.newGroupId());
        final EditorParameterGroupSettingRequest renameGroupRequest =
                new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "Eye parameters", "ParamGroupEyes");
        assertEquals("ParamGroupEyes", renameGroupRequest.newGroupId());
        assertThrows(IllegalArgumentException.class, () -> new EditorParameterGroupSettingRequest(" ", "Eyes", ""));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "", "   "));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "", ""));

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
        final EditorConvertIdModelRequest defaultConvert = new EditorConvertIdModelRequest();
        assertEquals(EditorParameterizedCommand.CONVERT_ID_MODEL, defaultConvert.command());
        assertEquals(EditorConvertIdModelRequest.Direction.TO_30, defaultConvert.direction());
        assertEquals(java.util.EnumSet.allOf(EditorConvertIdModelRequest.TargetScope.class), defaultConvert.scopes());
        final EditorConvertIdModelRequest to21Convert =
                new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_21);
        assertEquals(EditorConvertIdModelRequest.Direction.TO_21, to21Convert.direction());
        assertEquals(java.util.EnumSet.allOf(EditorConvertIdModelRequest.TargetScope.class), to21Convert.scopes());
        final EditorConvertIdModelRequest scopedConvert = new EditorConvertIdModelRequest(
                EditorConvertIdModelRequest.Direction.TO_21,
                java.util.Set.of(
                        EditorConvertIdModelRequest.TargetScope.PARAMETER,
                        EditorConvertIdModelRequest.TargetScope.PART));
        assertEquals(2, scopedConvert.scopes().size());
        assertThrows(
                NullPointerException.class,
                () -> new EditorConvertIdModelRequest(
                        null, java.util.Set.of(EditorConvertIdModelRequest.TargetScope.PART)));
        assertThrows(
                NullPointerException.class,
                () -> new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_30, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorConvertIdModelRequest(EditorConvertIdModelRequest.Direction.TO_30, java.util.Set.of()));
    }
}
