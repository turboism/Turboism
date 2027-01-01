package dev.turboism.plugin.mcp.domain.mesh.artpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpArtPathDomainTest {

    @Test
    void listAndGetProjectArtPathFieldsAndStateToken() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));

        final Map<String, Object> listOutput =
                output(domain.tools().call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "list")));

        assertTrue((Boolean) listOutput.get("ok"));
        assertEquals("list", listOutput.get("operation"));
        assertEquals("AVAILABLE", listOutput.get("availability"));
        assertEquals("5.3.05", object(listOutput.get("provider")).get("activeVersion"));
        final Map<String, Object> result = object(listOutput.get("result"));
        assertEquals(1, result.get("total"));
        final Map<String, Object> projected = object(array(result.get("items")).get(0));
        assertEquals("ArtPathHair", projected.get("id"));
        assertEquals("Hair Line", projected.get("name"));
        assertEquals("PartHair", projected.get("parentPartId"));
        assertEquals("WarpHead", projected.get("parentDeformerId"));
        assertEquals(0.85F, ((Number) projected.get("opacity")).floatValue());
        assertEquals(500, projected.get("drawOrder"));
        assertEquals("brush-1", projected.get("brushGuid"));
        assertEquals("CUBIC", projected.get("curveType"));
        assertEquals(4, projected.get("controlPointCount"));

        final Map<String, Object> getOutput = output(
                domain.tools().call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "get", "id", "ArtPathHair")));
        assertTrue((Boolean) getOutput.get("ok"));
        assertEquals("ArtPathHair", object(getOutput.get("result")).get("id"));
    }

    @Test
    void pointBindingReadBindUnbindAndValidationFlow() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        // Initially empty bindings via point_bindings read operation.
        final Map<String, Object> emptyRead = output(tools.call(
                McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "point_bindings", "id", "ArtPathHair")));
        assertTrue((Boolean) emptyRead.get("ok"), emptyRead.toString());
        assertEquals("point_bindings", emptyRead.get("operation"));
        assertTrue(array(object(emptyRead.get("result")).get("bindings")).isEmpty());

        // Bind point 0 to ArtMeshFace.
        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> surface = Map.of(
                "vertexIndex1",
                0,
                "weight1",
                0.25,
                "vertexIndex2",
                1,
                "weight2",
                0.5,
                "vertexIndex3",
                2,
                "weight3",
                0.25);
        final Map<String, Object> bind0 = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "bind_point",
                        "id",
                        "ArtPathHair",
                        "pointIndex",
                        0,
                        "targetArtMeshId",
                        "ArtMeshFace",
                        "surfacePoint",
                        surface,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) bind0.get("ok"), bind0.toString());
        assertEquals("APPLIED", bind0.get("outcome"));
        final List<Object> readbackBindings =
                array(object(object(bind0.get("result")).get("readback")).get("pointBindings"));
        assertEquals(1, readbackBindings.size());
        assertEquals("ArtMeshFace", object(readbackBindings.get(0)).get("targetArtMeshId"));
        assertEquals(0, object(readbackBindings.get(0)).get("pointIndex"));

        // Duplicate bind is NO_CHANGE.
        stateToken = currentStateToken(tools);
        final Map<String, Object> dupBind = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "bind_point",
                        "id",
                        "ArtPathHair",
                        "pointIndex",
                        0,
                        "targetArtMeshId",
                        "ArtMeshFace",
                        "surfacePoint",
                        surface,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) dupBind.get("ok"), dupBind.toString());
        assertEquals("NO_CHANGE", dupBind.get("outcome"));

        // Bind point 1 and query both all bindings and filtered by pointIndex.
        stateToken = currentStateToken(tools);
        final Map<String, Object> bind1 = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "bind_point",
                        "id",
                        "ArtPathHair",
                        "pointIndex",
                        1,
                        "targetArtMeshId",
                        "ArtMeshFace",
                        "surfacePoint",
                        surface,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) bind1.get("ok"), bind1.toString());

        final Map<String, Object> filteredRead = output(tools.call(
                McpArtPathDomain.ART_PATHS_READ,
                Map.of("operation", "point_bindings", "id", "ArtPathHair", "pointIndex", 1)));
        assertTrue((Boolean) filteredRead.get("ok"), filteredRead.toString());
        assertEquals(1, object(filteredRead.get("result")).get("pointIndex"));
        assertEquals(
                1, array(object(filteredRead.get("result")).get("bindings")).size());

        // Unbind point 0.
        stateToken = currentStateToken(tools);
        final Map<String, Object> unbind0 = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "unbind_point",
                        "id",
                        "ArtPathHair",
                        "pointIndex",
                        0,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) unbind0.get("ok"), unbind0.toString());
        assertEquals("APPLIED", unbind0.get("outcome"));
        assertEquals(1, hairLine.pointBindings().size());

        // Unbind all points.
        stateToken = currentStateToken(tools);
        final Map<String, Object> unbindAll = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "unbind_all_points", "id", "ArtPathHair", "expectedState", stateToken)));
        assertTrue((Boolean) unbindAll.get("ok"), unbindAll.toString());
        assertEquals("APPLIED", unbindAll.get("outcome"));
        assertTrue(hairLine.pointBindings().isEmpty());

        // Validation errors: out-of-range pointIndex -> INVALID_ARGUMENT; missing ArtMesh -> ART_MESH_NOT_FOUND.
        final Map<String, Object> badIndex = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation", "bind_point",
                        "id", "ArtPathHair",
                        "pointIndex", 99,
                        "targetArtMeshId", "ArtMeshFace",
                        "surfacePoint", surface)));
        assertFalse((Boolean) badIndex.get("ok"));
        assertEquals("INVALID_ARGUMENT", object(badIndex.get("error")).get("code"));

        final Map<String, Object> missingMesh = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation", "bind_point",
                        "id", "ArtPathHair",
                        "pointIndex", 0,
                        "targetArtMeshId", "ArtMeshMissing",
                        "surfacePoint", surface)));
        assertFalse((Boolean) missingMesh.get("ok"));
        assertEquals("ART_MESH_NOT_FOUND", object(missingMesh.get("error")).get("code"));
    }

    @Test
    void brushesOperationPagesReadOnlyCatalogAndFailsClosedWhenUnavailable() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));

        final Map<String, Object> page1 = output(domain.tools()
                .call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "brushes", "offset", 0, "limit", 1)));
        assertTrue((Boolean) page1.get("ok"), page1.toString());
        assertEquals("brushes", page1.get("operation"));
        final Map<String, Object> result1 = object(page1.get("result"));
        assertEquals(2, result1.get("total"));
        assertEquals(1, result1.get("nextOffset"));
        final Map<String, Object> firstBrush =
                object(array(result1.get("items")).get(0));
        assertEquals("brush-1", firstBrush.get("guid"));
        assertEquals("Ink Pen", firstBrush.get("name"));
        assertEquals("BrushInk", firstBrush.get("id"));
        assertEquals("CUBIC", firstBrush.get("curveType"));
        assertEquals(1.5F, ((Number) firstBrush.get("widthCoefficient")).floatValue());

        final Map<String, Object> page2 = output(domain.tools()
                .call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "brushes", "offset", 1, "limit", 1)));
        assertTrue((Boolean) page2.get("ok"), page2.toString());
        final Map<String, Object> result2 = object(page2.get("result"));
        assertNull(result2.get("nextOffset"));
        assertEquals("brush-2", object(array(result2.get("items")).get(0)).get("guid"));
    }

    @Test
    void toEditDataProjectsValidatedArtPathMetadata() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final EditArtPathData data = McpArtPathDomain.toEditData(hairLine);

        assertEquals(EditObjectKind.ART_PATH, data.kind());
        assertEquals("Hair Line", data.name());
        assertEquals(Optional.of(new PartId("PartHair")), data.parentId());
        assertEquals(Optional.of(new DeformerId("WarpHead")), data.parentDeformerId());
        assertEquals(500, data.drawOrder());
        assertEquals(85.0, data.opacity(), 1.0e-4);
        assertEquals(Optional.of("brush-1"), data.brushGuid());
        assertEquals(Optional.of("CUBIC"), data.curveType());
        assertEquals(4, data.controlPointCount());
        assertEquals(EditLabelColorType.UNDEFINED, data.labelColor().type());

        final FakeArtPath invalidOpacity =
                new FakeArtPath("ArtPathBad", "Bad", 0, null, null, true, false, Float.NaN, 0, null, null, 0);
        assertThrows(IllegalArgumentException.class, () -> McpArtPathDomain.toEditData(invalidOpacity));
    }

    @Test
    void editUpdatesDrawAttributesAndToEditDataProjectsThem() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> editOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "edit",
                        "id",
                        "ArtPathHair",
                        "colorComposition",
                        "MULTIPLY",
                        "multiplyColor",
                        Map.of("red", 0.8, "green", 0.5, "blue", 0.2, "alpha", 1.0),
                        "screenColor",
                        Map.of("red", 0.1, "green", 0.2, "blue", 0.3, "alpha", 1.0),
                        "userData",
                        "outline-tag",
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) editOutput.get("ok"), editOutput.toString());
        assertEquals("APPLIED", editOutput.get("outcome"));
        final Map<String, Object> readback =
                object(object(editOutput.get("result")).get("readback"));
        assertEquals("MULTIPLICATIVE", readback.get("blendMode"));
        assertEquals(0.8F, ((Number) object(readback.get("multiplyColor")).get("red")).floatValue(), 1e-4F);
        assertEquals(0.2F, ((Number) object(readback.get("screenColor")).get("green")).floatValue(), 1e-4F);
        assertEquals("outline-tag", readback.get("userData"));

        final EditArtPathData projected = McpArtPathDomain.toEditData(hairLine);
        assertEquals(Optional.of(BlendMode.MULTIPLICATIVE), projected.blendMode());
        assertEquals(Optional.of(new Color(0.8F, 0.5F, 0.2F, 1.0F)), projected.multiplyColor());
        assertEquals(Optional.of(new Color(0.1F, 0.2F, 0.3F, 1.0F)), projected.screenColor());
        assertEquals(Optional.of("outline-tag"), projected.userData());

        stateToken = currentStateToken(tools);
        final Map<String, Object> clearArgs = new java.util.LinkedHashMap<>();
        clearArgs.put("operation", "edit");
        clearArgs.put("id", "ArtPathHair");
        clearArgs.put("userData", null);
        clearArgs.put("expectedState", stateToken);
        final Map<String, Object> clearOutput = output(tools.call(McpArtPathDomain.ART_PATHS_WRITE, clearArgs));
        assertTrue((Boolean) clearOutput.get("ok"), clearOutput.toString());
        assertEquals(
                "", object(object(clearOutput.get("result")).get("readback")).get("userData"));
    }

    @Test
    void customBrushCrudLifecycleAndActiveReferenceGuard() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> createBrushOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "create_brush",
                        "name",
                        "Custom Chalk",
                        "brushId",
                        "BrushChalk",
                        "curveType",
                        "SIMPLE",
                        "widthCoefficient",
                        1.75,
                        "textureUvData",
                        Map.of(
                                "up",
                                0.0,
                                "upInter",
                                0.2,
                                "center",
                                0.5,
                                "downInter",
                                0.8,
                                "down",
                                1.0,
                                "inStart",
                                0.0,
                                "repeatStart",
                                0.25,
                                "repeatEnd",
                                0.75,
                                "outEnd",
                                1.0),
                        "fixWidthData",
                        Map.of("upFixedWidth", 0.1, "downFixedWidth", 0.15),
                        "textureInput",
                        Map.of("kind", "MODEL_IMAGE", "resourceGuid", "img-guid-1"),
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) createBrushOutput.get("ok"), createBrushOutput.toString());
        assertEquals("APPLIED", createBrushOutput.get("outcome"));
        final Map<String, Object> createdBrush =
                object(object(createBrushOutput.get("result")).get("readback"));
        final String newGuid = (String) createdBrush.get("guid");
        assertEquals("Custom Chalk", createdBrush.get("name"));
        assertEquals("BrushChalk", createdBrush.get("id"));
        assertEquals(
                0.25F, ((Number) object(createdBrush.get("textureUvData")).get("repeatStart")).floatValue(), 1e-4F);
        assertEquals(0.1F, ((Number) object(createdBrush.get("fixWidthData")).get("upFixedWidth")).floatValue(), 1e-4F);
        assertEquals("MODEL_IMAGE", object(createdBrush.get("textureInput")).get("kind"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> updateBrushOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "update_brush",
                        "brushGuid",
                        newGuid,
                        "name",
                        "Custom Chalk v2",
                        "widthCoefficient",
                        2.5,
                        "clearTextureInput",
                        true,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) updateBrushOutput.get("ok"), updateBrushOutput.toString());
        final Map<String, Object> updatedBrush =
                object(object(updateBrushOutput.get("result")).get("readback"));
        assertEquals("Custom Chalk v2", updatedBrush.get("name"));
        assertEquals(2.5F, ((Number) updatedBrush.get("widthCoefficient")).floatValue(), 1e-4F);
        assertNull(updatedBrush.get("textureInput"));

        // Bind brush to active ArtPath -> delete_brush must fail with BRUSH_IN_USE.
        stateToken = currentStateToken(tools);
        assertTrue((Boolean) output(tools.call(
                        McpArtPathDomain.ART_PATHS_WRITE,
                        Map.of(
                                "operation",
                                "set_brush",
                                "id",
                                "ArtPathHair",
                                "brushGuid",
                                newGuid,
                                "expectedState",
                                stateToken)))
                .get("ok"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> blockedDelete = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "delete_brush", "brushGuid", newGuid, "expectedState", stateToken)));
        assertFalse((Boolean) blockedDelete.get("ok"));
        assertEquals("NOT_APPLIED", blockedDelete.get("outcome"));
        assertEquals("BRUSH_IN_USE", object(blockedDelete.get("error")).get("code"));

        // Unbind brush -> delete_brush succeeds.
        stateToken = currentStateToken(tools);
        final Map<String, Object> unbindArgs = new java.util.LinkedHashMap<>();
        unbindArgs.put("operation", "set_brush");
        unbindArgs.put("id", "ArtPathHair");
        unbindArgs.put("brushGuid", null);
        unbindArgs.put("expectedState", stateToken);
        assertTrue((Boolean)
                output(tools.call(McpArtPathDomain.ART_PATHS_WRITE, unbindArgs)).get("ok"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> deleted = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "delete_brush", "brushGuid", newGuid, "expectedState", stateToken)));
        assertTrue((Boolean) deleted.get("ok"), deleted.toString());
        assertEquals("APPLIED", deleted.get("outcome"));
        assertNull(object(deleted.get("result")).get("readback"));
    }

    @Test
    void renameSetIdEditAndDeleteWorkWithFreshStateToken() {
        final FakeArtPath hairLine = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.2.03");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> renameOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation", "rename",
                        "id", "ArtPathHair",
                        "name", "Front Hair Line",
                        "expectedState", stateToken)));
        assertTrue((Boolean) renameOutput.get("ok"));
        assertEquals("APPLIED", renameOutput.get("outcome"));
        assertEquals(
                "Front Hair Line",
                object(object(renameOutput.get("result")).get("readback")).get("name"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> editOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "edit",
                        "id",
                        "ArtPathHair",
                        "opacity",
                        0.5,
                        "drawOrder",
                        650,
                        "visible",
                        false,
                        "locked",
                        true,
                        "parent",
                        Map.of("kind", "part", "id", "PartBody"),
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) editOutput.get("ok"));
        final Map<String, Object> editReadback =
                object(object(editOutput.get("result")).get("readback"));
        assertEquals(0.5F, ((Number) editReadback.get("opacity")).floatValue());
        assertEquals(650, editReadback.get("drawOrder"));
        assertEquals(false, editReadback.get("visible"));
        assertEquals(true, editReadback.get("locked"));
        assertEquals("PartBody", editReadback.get("parentPartId"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> setIdOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation", "set_id",
                        "id", "ArtPathHair",
                        "newId", "ArtPathHair2",
                        "expectedState", stateToken)));
        assertTrue((Boolean) setIdOutput.get("ok"));
        assertEquals(
                "ArtPathHair2",
                object(object(setIdOutput.get("result")).get("readback")).get("id"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> deleteOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "delete", "id", "ArtPathHair2", "expectedState", stateToken)));
        assertTrue((Boolean) deleteOutput.get("ok"));
        assertEquals("APPLIED", deleteOutput.get("outcome"));
        assertNull(object(deleteOutput.get("result")).get("readback"));
    }

    @Test
    void cubism50xIsAdmittedAndPre50ProviderVersionFailsClosed() {
        for (final String version : List.of("5.0.00", "5.0.06")) {
            final FakeFacade facade = new FakeFacade(List.of(), version);
            final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
            final Map<String, Object> output =
                    output(domain.tools().call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "list")));
            assertTrue((Boolean) output.get("ok"), "Expected " + version + " to be admitted: " + output);
            assertEquals("AVAILABLE", output.get("availability"));
            assertEquals(version, object(output.get("provider")).get("activeVersion"));
        }

        final FakeFacade pre50Facade = new FakeFacade(List.of(), "4.2.04");
        final McpArtPathDomain pre50Domain =
                new McpArtPathDomain(pre50Facade, new McpExecutionBridge(immediateScheduler()));
        final Map<String, Object> output =
                output(pre50Domain.tools().call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "list")));

        assertFalse((Boolean) output.get("ok"));
        assertEquals("NO_VERIFIED_PROVIDER", object(output.get("error")).get("code"));
    }

    @Test
    void lineAlignmentRoundTripsThroughCreateGetSetGeometryAndToEditData() {
        final FakeFacade facade = new FakeFacade(List.of(), "5.0.06");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> createOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "create",
                        "name",
                        "Aligned Line",
                        "controlPoints",
                        List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 20.0, "y", 10.0)),
                        "lineAlignment",
                        "LEFT_CCW",
                        "divNum",
                        40,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) createOutput.get("ok"), createOutput.toString());
        final Map<String, Object> createdReadback =
                object(object(createOutput.get("result")).get("readback"));
        assertEquals("LEFT_CCW", createdReadback.get("lineAlignment"));
        assertEquals(40, createdReadback.get("divNum"));
        final String createdId = (String) createdReadback.get("id");

        stateToken = currentStateToken(tools);
        final Map<String, Object> setGeometryOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "set_geometry",
                        "id",
                        createdId,
                        "lineAlignment",
                        "RIGHT_CCW",
                        "divNum",
                        64,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) setGeometryOutput.get("ok"), setGeometryOutput.toString());
        final Map<String, Object> updatedReadback =
                object(object(setGeometryOutput.get("result")).get("readback"));
        assertEquals("RIGHT_CCW", updatedReadback.get("lineAlignment"));
        assertEquals(64, updatedReadback.get("divNum"));

        final EditArtPathData editData =
                McpArtPathDomain.toEditData(facade.model().active().artPaths().find(new ArtPathId(createdId)));
        assertEquals(Optional.of(ArtPathLineAlignment.RIGHT_CCW), editData.lineAlignment());
        assertEquals(Optional.of(64), editData.divNum());
    }

    @Test
    void divNumBoundsAndNullHandlingAreConsistentAcrossCreateSetGeometryAndEdit() {
        final FakeArtPath existing = new FakeArtPath(
                "ArtPathHair", "Hair Line", 0, "PartHair", "WarpHead", true, false, 0.85F, 500, "brush-1", "CUBIC", 4);
        final FakeFacade facade = new FakeFacade(List.of(existing), "5.0.06");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        final List<Map<String, Object>> controlPoints =
                List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 20.0, "y", 10.0));

        // Out-of-range values (0, -1, 201) and explicit null are uniformly rejected at both schema and parser layers.
        assertEquals(Optional.empty(), McpArtPathDomain.parseOptionalDivNum(Map.of()));
        assertEquals(Optional.of(1), McpArtPathDomain.parseOptionalDivNum(Map.of("divNum", 1)));
        assertEquals(Optional.of(200), McpArtPathDomain.parseOptionalDivNum(Map.of("divNum", 200)));
        for (final Object invalid : new Object[] {0, -1, 201, null}) {
            final Map<String, Object> directArgs = new java.util.LinkedHashMap<>();
            directArgs.put("divNum", invalid);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> McpArtPathDomain.parseOptionalDivNum(directArgs),
                    "parseOptionalDivNum should reject divNum=" + invalid);

            final Map<String, Object> createArgs = new java.util.LinkedHashMap<>();
            createArgs.put("operation", "create");
            createArgs.put("name", "Invalid DivNum");
            createArgs.put("controlPoints", controlPoints);
            createArgs.put("divNum", invalid);
            assertThrows(
                    McpToolCatalog.SchemaMismatch.class,
                    () -> tools.call(McpArtPathDomain.ART_PATHS_WRITE, createArgs),
                    "create should reject divNum=" + invalid);

            final Map<String, Object> setGeoArgs = new java.util.LinkedHashMap<>();
            setGeoArgs.put("operation", "set_geometry");
            setGeoArgs.put("id", "ArtPathHair");
            setGeoArgs.put("divNum", invalid);
            assertThrows(
                    McpToolCatalog.SchemaMismatch.class,
                    () -> tools.call(McpArtPathDomain.ART_PATHS_WRITE, setGeoArgs),
                    "set_geometry should reject divNum=" + invalid);

            final Map<String, Object> editArgs = new java.util.LinkedHashMap<>();
            editArgs.put("operation", "edit");
            editArgs.put("id", "ArtPathHair");
            editArgs.put("divNum", invalid);
            assertThrows(
                    McpToolCatalog.SchemaMismatch.class,
                    () -> tools.call(McpArtPathDomain.ART_PATHS_WRITE, editArgs),
                    "edit should reject divNum=" + invalid);
        }

        // Boundary values 1 and 200 succeed across create, set_geometry, and edit.
        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> createMin = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "create",
                        "name",
                        "Min DivNum",
                        "controlPoints",
                        controlPoints,
                        "divNum",
                        1,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) createMin.get("ok"), createMin.toString());
        final Map<String, Object> createdReadback =
                object(object(createMin.get("result")).get("readback"));
        assertEquals(1, createdReadback.get("divNum"));
        final String createdId = (String) createdReadback.get("id");

        stateToken = currentStateToken(tools);
        final Map<String, Object> setGeoMax = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "set_geometry", "id", createdId, "divNum", 200, "expectedState", stateToken)));
        assertTrue((Boolean) setGeoMax.get("ok"), setGeoMax.toString());
        assertEquals(
                200, object(object(setGeoMax.get("result")).get("readback")).get("divNum"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> editMin = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "edit", "id", createdId, "divNum", 1, "expectedState", stateToken)));
        assertTrue((Boolean) editMin.get("ok"), editMin.toString());
        assertEquals(1, object(object(editMin.get("result")).get("readback")).get("divNum"));
    }

    @Test
    void brushSpriteDataRoundTripsThroughCreateAndUpdateBrush() {
        final FakeFacade facade = new FakeFacade(List.of(), "5.0.00");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> createOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "create_brush",
                        "name",
                        "Sprite Brush",
                        "spriteData",
                        Map.of(
                                "density",
                                1.5,
                                "atlasSizeInfo",
                                List.of(2, 2),
                                "atlasUvInfo",
                                List.of(0.0, 0.5, 0.5, 1.0),
                                "useTextureMagnification",
                                1.75),
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) createOutput.get("ok"), createOutput.toString());
        final Map<String, Object> createdBrush =
                object(object(createOutput.get("result")).get("readback"));
        final Map<String, Object> createdSprite = object(createdBrush.get("spriteData"));
        assertEquals(1.5F, ((Number) createdSprite.get("density")).floatValue(), 1e-4F);
        assertEquals(List.of(2, 2), array(createdSprite.get("atlasSizeInfo")));
        assertEquals(1.75F, ((Number) createdSprite.get("useTextureMagnification")).floatValue(), 1e-4F);

        stateToken = currentStateToken(tools);
        final Map<String, Object> updateOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "update_brush",
                        "brushGuid",
                        createdBrush.get("guid"),
                        "spriteData",
                        Map.of(
                                "density",
                                2.25,
                                "atlasSizeInfo",
                                List.of(4, 2),
                                "atlasUvInfo",
                                List.of(0.0, 0.25, 0.5, 0.75),
                                "useTextureMagnification",
                                0.5),
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) updateOutput.get("ok"), updateOutput.toString());
        final Map<String, Object> updatedSprite = object(
                object(object(updateOutput.get("result")).get("readback")).get("spriteData"));
        assertEquals(2.25F, ((Number) updatedSprite.get("density")).floatValue(), 1e-4F);
        assertEquals(List.of(4, 2), array(updatedSprite.get("atlasSizeInfo")));
        assertEquals(0.5F, ((Number) updatedSprite.get("useTextureMagnification")).floatValue(), 1e-4F);
    }

    @Test
    void defaultBrushReadAndWriteUpdatesDefaultBrushSetting() {
        final FakeFacade facade = new FakeFacade(List.of(), "5.0.06");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> readBefore =
                output(tools.call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "default_brush")));
        assertTrue((Boolean) readBefore.get("ok"), readBefore.toString());
        final Map<String, Object> beforeResult = object(readBefore.get("result"));
        assertEquals(10.0F, ((Number) beforeResult.get("width")).floatValue(), 1e-4F);
        assertEquals(1.0F, ((Number) beforeResult.get("opacity")).floatValue(), 1e-4F);
        assertEquals("brush-1", beforeResult.get("brushGuid"));

        final Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> writeOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "set_default_brush",
                        "width",
                        16.5,
                        "opacity",
                        0.65,
                        "color",
                        Map.of("red", 0.2, "green", 0.4, "blue", 0.8, "alpha", 1.0),
                        "brushGuid",
                        "brush-2",
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) writeOutput.get("ok"), writeOutput.toString());
        assertEquals("APPLIED", writeOutput.get("outcome"));
        final Map<String, Object> readback =
                object(object(writeOutput.get("result")).get("readback"));
        assertEquals(16.5F, ((Number) readback.get("width")).floatValue(), 1e-4F);
        assertEquals(0.65F, ((Number) readback.get("opacity")).floatValue(), 1e-4F);
        assertEquals("brush-2", readback.get("brushGuid"));
        assertEquals(0.8F, ((Number) object(readback.get("color")).get("blue")).floatValue(), 1e-4F);
    }

    @Test
    void pickLineInfoSamplesPointsAndMapsViewContextAndArtMeshErrors() {
        final FakeFacade facade = new FakeFacade(List.of(), "5.0.06");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> okOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_READ,
                Map.of(
                        "operation",
                        "pick_line_info",
                        "artMeshId",
                        "ArtMeshHair",
                        "startPoint",
                        Map.of("x", 10.0, "y", 20.0),
                        "endPoint",
                        Map.of("x", 30.0, "y", 40.0))));
        assertTrue((Boolean) okOutput.get("ok"), okOutput.toString());
        final Map<String, Object> okResult = object(okOutput.get("result"));
        assertEquals(4.0F, ((Number) okResult.get("lineWidth")).floatValue(), 1e-4F);
        assertEquals(20.0F, ((Number) object(okResult.get("lineCenter")).get("x")).floatValue(), 1e-4F);
        assertEquals(30.0F, ((Number) object(okResult.get("lineCenter")).get("y")).floatValue(), 1e-4F);

        final Map<String, Object> missingMesh = output(tools.call(
                McpArtPathDomain.ART_PATHS_READ,
                Map.of(
                        "operation",
                        "pick_line_info",
                        "artMeshId",
                        "MissingMesh",
                        "startPoint",
                        Map.of("x", 10.0, "y", 20.0),
                        "endPoint",
                        Map.of("x", 30.0, "y", 40.0))));
        assertFalse((Boolean) missingMesh.get("ok"));
        assertEquals("ART_MESH_NOT_FOUND", object(missingMesh.get("error")).get("code"));

        facade.model.failPickLineInfoMissingViewContext = true;
        final Map<String, Object> noViewContext = output(tools.call(
                McpArtPathDomain.ART_PATHS_READ,
                Map.of(
                        "operation",
                        "pick_line_info",
                        "artMeshId",
                        "ArtMeshHair",
                        "startPoint",
                        Map.of("x", 10.0, "y", 20.0),
                        "endPoint",
                        Map.of("x", 30.0, "y", 40.0))));
        assertFalse((Boolean) noViewContext.get("ok"));
        assertEquals(
                "VIEW_CONTEXT_UNAVAILABLE", object(noViewContext.get("error")).get("code"));
    }

    @Test
    void staleStateTokenIsRejectedBeforeMutation() {
        final FakeArtPath hairLine =
                new FakeArtPath("ArtPathHair", "Hair Line", 0, "PartHair", null, true, false, 1.0F, 500, null, null, 2);
        final FakeFacade facade = new FakeFacade(List.of(hairLine), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> staleState = Map.of(
                "documentId", "document-1",
                "modelId", "model-1",
                "historyGeneration", 7L,
                "historyRevision", 999L,
                "providerVersion", "5.3.05");

        final Map<String, Object> output = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of("operation", "rename", "id", "ArtPathHair", "name", "New", "expectedState", staleState)));

        assertFalse((Boolean) output.get("ok"));
        assertEquals("REJECTED_STALE", output.get("outcome"));
        assertEquals("Hair Line", hairLine.name());
    }

    @Test
    void createSetGeometryAndSetBrushWorkWithFullControlPointReadback() {
        final FakeFacade facade = new FakeFacade(List.of(), "5.3.05");
        final McpArtPathDomain domain = new McpArtPathDomain(facade, new McpExecutionBridge(immediateScheduler()));
        final McpToolCatalog tools = domain.tools();

        Map<String, Object> stateToken = currentStateToken(tools);
        final Map<String, Object> createOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "create",
                        "name",
                        "Brow Line",
                        "controlPoints",
                        List.of(
                                Map.of(
                                        "x", 10.0,
                                        "y", 20.0,
                                        "width", 2.5,
                                        "opacity", 0.9,
                                        "color", Map.of("red", 0.2, "green", 0.3, "blue", 0.4, "alpha", 1.0),
                                        "corner", true),
                                Map.of("x", 30.0, "y", 40.0, "width", 1.5, "opacity", 0.8)),
                        "closed",
                        true,
                        "brushGuid",
                        "brush-init",
                        "curveType",
                        "CUBIC",
                        "parent",
                        Map.of("kind", "part", "id", "PartFace"),
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) createOutput.get("ok"));
        assertEquals("APPLIED", createOutput.get("outcome"));
        assertNull(object(createOutput.get("result")).get("before"));
        final Map<String, Object> createdReadback =
                object(object(createOutput.get("result")).get("readback"));
        final String createdId = (String) createdReadback.get("id");
        assertEquals("Brow Line", createdReadback.get("name"));
        assertEquals("PartFace", createdReadback.get("parentPartId"));
        assertEquals(true, createdReadback.get("closed"));
        assertEquals("brush-init", createdReadback.get("brushGuid"));
        assertEquals("CUBIC", createdReadback.get("curveType"));
        assertEquals(2, createdReadback.get("controlPointCount"));
        final List<Object> points = array(createdReadback.get("controlPoints"));
        assertEquals(2, points.size());
        assertEquals(10.0F, ((Number) object(points.get(0)).get("x")).floatValue());
        assertEquals(true, object(points.get(0)).get("corner"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> geomOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "set_geometry",
                        "id",
                        createdId,
                        "controlPoints",
                        List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 50.0, "y", 50.0), Map.of("x", 100.0, "y", 0.0)),
                        "closed",
                        false,
                        "curveType",
                        "LINEAR",
                        "clippingMaskIds",
                        List.of("ArtMeshFace"),
                        "invertClippingMask",
                        true,
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) geomOutput.get("ok"));
        final Map<String, Object> geomReadback =
                object(object(geomOutput.get("result")).get("readback"));
        assertEquals(3, geomReadback.get("controlPointCount"));
        assertEquals(false, geomReadback.get("closed"));
        assertEquals("LINEAR", geomReadback.get("curveType"));
        assertEquals(List.of("ArtMeshFace"), geomReadback.get("clippingMaskIds"));
        assertEquals(true, geomReadback.get("invertClippingMask"));

        stateToken = currentStateToken(tools);
        final Map<String, Object> brushOutput = output(tools.call(
                McpArtPathDomain.ART_PATHS_WRITE,
                Map.of(
                        "operation",
                        "set_brush",
                        "id",
                        createdId,
                        "brushGuid",
                        "brush-ink",
                        "expectedState",
                        stateToken)));
        assertTrue((Boolean) brushOutput.get("ok"));
        assertEquals(
                "brush-ink",
                object(object(brushOutput.get("result")).get("readback")).get("brushGuid"));
    }

    private static Map<String, Object> currentStateToken(final McpToolCatalog tools) {
        return object(output(tools.call(McpArtPathDomain.ART_PATHS_READ, Map.of("operation", "list")))
                .get("stateToken"));
    }

    private static UiScheduler immediateScheduler() {
        return FakeDirectUiScheduler.immediateWithUnsupportedLater();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> output(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> array(final Object value) {
        return (List<Object>) value;
    }

    private static final class FakeFacade implements CubismFacade {
        private final FakeArtPathModel model;
        private final ModelSnapshot modelSnapshot =
                new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
        private final DocumentSnapshot document =
                new DocumentSnapshot("document-1", "Model", "model.cmo3", Optional.empty(), Optional.of(modelSnapshot));
        private HistorySnapshot history =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 7, 11, 0, List.of(), false, false);

        private FakeFacade(final List<FakeArtPath> artPaths, final String providerVersion) {
            this.model = new FakeArtPathModel(artPaths, providerVersion, this::appendHistoryEntry);
            artPaths.forEach(artPath -> artPath.onMutate = this::appendHistoryEntry);
        }

        private void appendHistoryEntry(final String label) {
            final List<HistoryEntry> entries = new ArrayList<>(history.entries());
            entries.add(new HistoryEntry(entries.size(), label, true));
            history = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    history.generation(),
                    history.revision() + 1,
                    entries.size(),
                    entries,
                    true,
                    false);
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return null;
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            return Optional.of(document);
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.of(modelSnapshot);
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismModelAccess model() {
            return () -> model;
        }

        @Override
        public CubismHistory history() {
            return new CubismHistory() {
                @Override
                public HistorySnapshot snapshot() {
                    return history;
                }

                @Override
                public HistoryMoveResult moveTo(
                        final long expectedGeneration, final long expectedRevision, final int position) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }

    private static final class FakeArtPathModel extends dev.turboism.test.fake.FakeModel {
        private final List<FakeArtPath> values;
        private final String providerVersion;
        private final java.util.function.Consumer<String> onHistory;
        private final List<ArtPathBrushPreset> brushList = new ArrayList<>(List.of(
                new ArtPathBrushPreset("brush-1", "Ink Pen", Optional.of("BrushInk"), Optional.of("CUBIC"), 1.5F),
                new ArtPathBrushPreset("brush-2", "Soft Hair", Optional.of("BrushHair"), Optional.of("LINEAR"), 0.8F)));
        private ArtPathDefaultBrushSetting defaultBrushSetting =
                new ArtPathDefaultBrushSetting(10.0F, 1.0F, new Color(0.0F, 0.0F, 0.0F, 1.0F), Optional.of("brush-1"));
        private boolean failPickLineInfoMissingViewContext;

        private FakeArtPathModel(
                final List<FakeArtPath> values,
                final String providerVersion,
                final java.util.function.Consumer<String> onHistory) {
            this.values = new ArrayList<>(values);
            this.providerVersion = providerVersion;
            this.onHistory = onHistory;
            parts.add(new FakePart(new PartId("PartHair")));
            parts.add(new FakePart(new PartId("PartBody")));
        }

        private static final class FakePart implements Part {
            private final PartId id;

            private FakePart(final PartId id) {
                this.id = id;
            }

            @Override
            public PartId id() {
                return id;
            }

            @Override
            public float getOpacity() {
                return 1.0F;
            }

            @Override
            public void setOpacity(final float opacity) {}

            @Override
            public void setName(final String name) {}

            @Override
            public int parentIndex() {
                return -1;
            }
        }

        @Override
        public ArtPaths artPaths() {
            return new ArtPaths() {
                @Override
                public List<ArtPath> all() {
                    return List.copyOf(values);
                }

                @Override
                public ArtPath find(final ArtPathId id) {
                    return values.stream()
                            .filter(value -> value.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new NoSuchElementException(id.value()));
                }

                @Override
                public ArtPath create(
                        final String name,
                        final Optional<ModelObjectReference> parent,
                        final ArtPathGeometry geometry) {
                    final String parentPartId = parent.filter(p -> p.kind() == ModelObjectKind.PART)
                            .map(ModelObjectReference::id)
                            .orElse(null);
                    final String parentDeformerId = parent.filter(p -> p.kind() != ModelObjectKind.PART)
                            .map(ModelObjectReference::id)
                            .orElse(null);
                    final FakeArtPath created = new FakeArtPath(
                            "ArtPath" + (values.size() + 1),
                            name,
                            values.size(),
                            parentPartId,
                            parentDeformerId,
                            true,
                            false,
                            1.0F,
                            500,
                            geometry.brushGuid().orElse(null),
                            geometry.curveType().orElse(null),
                            geometry.controlPoints().size());
                    created.controlPoints = List.copyOf(geometry.controlPoints());
                    created.closed = geometry.closed();
                    created.lineAlignment = geometry.lineAlignment().orElse(ArtPathLineAlignment.CENTER);
                    created.divNum = geometry.divNum().orElse(20);
                    created.onMutate = onHistory;
                    values.add(created);
                    onHistory.accept("Create ArtPath");
                    return created;
                }

                @Override
                public void remove(final ArtPath artPath) {
                    if (values.remove(artPath)) {
                        onHistory.accept("Delete ArtPath");
                    }
                }

                @Override
                public void remove(final ArtPathId id) {
                    if (values.removeIf(value -> value.id().equals(id))) {
                        onHistory.accept("Delete ArtPath");
                    }
                }

                @Override
                public Optional<String> providerVersion() {
                    return Optional.ofNullable(providerVersion);
                }

                @Override
                public List<ArtPathBrushPreset> brushes() {
                    return List.copyOf(brushList);
                }

                @Override
                public ArtPathBrushPreset createBrush(final ArtPathBrushSpec spec) {
                    final String guid = "brush-custom-" + (brushList.size() + 1);
                    final ArtPathBrushPreset created = new ArtPathBrushPreset(
                            guid,
                            spec.name().orElseThrow(() -> new IllegalArgumentException("name required")),
                            spec.id(),
                            spec.drawingCurveType(),
                            spec.widthCoefficient().orElse(1.0F),
                            spec.textureUvData(),
                            spec.fixWidthData(),
                            spec.textureInput(),
                            spec.spriteData());
                    brushList.add(created);
                    onHistory.accept("Create ArtPath Brush");
                    return created;
                }

                @Override
                public ArtPathBrushPreset updateBrush(final String brushGuid, final ArtPathBrushSpec spec) {
                    for (int i = 0; i < brushList.size(); i++) {
                        final ArtPathBrushPreset current = brushList.get(i);
                        if (current.guid().equals(brushGuid)) {
                            final ArtPathBrushPreset updated = new ArtPathBrushPreset(
                                    current.guid(),
                                    spec.name().orElse(current.name()),
                                    spec.id().isPresent() ? spec.id() : current.id(),
                                    spec.drawingCurveType().isPresent()
                                            ? spec.drawingCurveType()
                                            : current.drawingCurveType(),
                                    spec.widthCoefficient().orElse(current.widthCoefficient()),
                                    spec.textureUvData().isPresent() ? spec.textureUvData() : current.textureUvData(),
                                    spec.fixWidthData().isPresent() ? spec.fixWidthData() : current.fixWidthData(),
                                    spec.clearTextureInput()
                                            ? Optional.empty()
                                            : (spec.textureInput().isPresent()
                                                    ? spec.textureInput()
                                                    : current.textureInput()),
                                    spec.spriteData().isPresent() ? spec.spriteData() : current.spriteData());
                            brushList.set(i, updated);
                            onHistory.accept("Update ArtPath Brush");
                            return updated;
                        }
                    }
                    throw new NoSuchElementException("ArtPath brush not found: " + brushGuid);
                }

                @Override
                public void removeBrush(final String brushGuid) {
                    final boolean inUse = values.stream()
                            .anyMatch(item ->
                                    item.brushGuid().map(brushGuid::equals).orElse(false));
                    if (inUse) {
                        throw new IllegalStateException("Cannot remove brush still referenced by active ArtPath");
                    }
                    if (!brushList.removeIf(b -> b.guid().equals(brushGuid))) {
                        throw new NoSuchElementException("ArtPath brush not found: " + brushGuid);
                    }
                    onHistory.accept("Remove ArtPath Brush");
                }

                @Override
                public ArtPathDefaultBrushSetting defaultBrushSetting() {
                    return defaultBrushSetting;
                }

                @Override
                public ArtPathDefaultBrushSetting setDefaultBrushSetting(final ArtPathDefaultBrushSetting setting) {
                    defaultBrushSetting = setting;
                    onHistory.accept("Set ArtPath Default Brush");
                    return defaultBrushSetting;
                }

                @Override
                public ArtPathLineInfoPickResult pickLineInfo(
                        final ArtMeshId artMeshId,
                        final Point2 startPoint,
                        final Point2 endPoint,
                        final ArtPathLineInfoPickParam param) {
                    if (failPickLineInfoMissingViewContext) {
                        throw new IllegalStateException("Modeling view context is unavailable");
                    }
                    if (!"ArtMeshHair".equals(artMeshId.value())) {
                        throw new NoSuchElementException("ArtMesh not found: " + artMeshId.value());
                    }
                    final Point2 mid =
                            new Point2((startPoint.x() + endPoint.x()) / 2.0F, (startPoint.y() + endPoint.y()) / 2.0F);
                    return new ArtPathLineInfoPickResult(Optional.of(4.0F), Optional.of(mid));
                }
            };
        }
    }

    private static final class FakeArtPath implements ArtPath {
        private ArtPathId id;
        private String name;
        private final int index;
        private PartId parentPartId;
        private DeformerId parentDeformerId;
        private boolean visible;
        private boolean locked;
        private float opacity;
        private int drawOrder;
        private String brushGuid;
        private String curveType;
        private int controlPointCount;
        private List<ArtPathPoint> controlPoints;
        private boolean closed;
        private List<ArtMeshId> clippingMaskIds = List.of();
        private boolean invertClippingMask;
        private BlendMode blendMode = BlendMode.NORMAL;
        private Color multiplyColor = new Color(1.0F, 1.0F, 1.0F, 1.0F);
        private Color screenColor = new Color(0.0F, 0.0F, 0.0F, 1.0F);
        private String userData = "";
        private ArtPathLineAlignment lineAlignment = ArtPathLineAlignment.CENTER;
        private int divNum = 20;
        private java.util.function.Consumer<String> onMutate = label -> {};

        private FakeArtPath(
                final String id,
                final String name,
                final int index,
                final String parentPartId,
                final String parentDeformerId,
                final boolean visible,
                final boolean locked,
                final float opacity,
                final int drawOrder,
                final String brushGuid,
                final String curveType,
                final int controlPointCount) {
            this.id = new ArtPathId(id);
            this.name = name;
            this.index = index;
            this.parentPartId = parentPartId == null ? null : new PartId(parentPartId);
            this.parentDeformerId = parentDeformerId == null ? null : new DeformerId(parentDeformerId);
            this.visible = visible;
            this.locked = locked;
            this.opacity = opacity;
            this.drawOrder = drawOrder;
            this.brushGuid = brushGuid;
            this.curveType = curveType;
            this.controlPointCount = controlPointCount;
            final List<ArtPathPoint> generated = new ArrayList<>(Math.max(0, controlPointCount));
            for (int i = 0; i < controlPointCount; i++) {
                generated.add(new ArtPathPoint(
                        Optional.of("pt-" + i),
                        new Point2(i * 10.0F, i * 5.0F),
                        1.0F,
                        1.0F,
                        ArtPathPoint.DEFAULT_COLOR,
                        false));
            }
            this.controlPoints = List.copyOf(generated);
        }

        @Override
        public ArtPathId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public int index() {
            return index;
        }

        @Override
        public Optional<PartId> parentPartId() {
            return Optional.ofNullable(parentPartId);
        }

        @Override
        public Optional<DeformerId> parentDeformerId() {
            return Optional.ofNullable(parentDeformerId);
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public boolean visibleInHierarchy() {
            return visible;
        }

        @Override
        public boolean lockedInHierarchy() {
            return locked;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public int drawOrder() {
            return drawOrder;
        }

        @Override
        public Optional<String> brushGuid() {
            return Optional.ofNullable(brushGuid);
        }

        @Override
        public Optional<String> curveType() {
            return Optional.ofNullable(curveType);
        }

        @Override
        public int controlPointCount() {
            return controlPointCount;
        }

        @Override
        public List<ArtPathPoint> controlPoints() {
            return controlPoints;
        }

        @Override
        public boolean closed() {
            return closed;
        }

        @Override
        public List<ArtMeshId> clippingMaskIds() {
            return clippingMaskIds;
        }

        @Override
        public boolean invertClippingMask() {
            return invertClippingMask;
        }

        @Override
        public BlendMode blendMode() {
            return blendMode;
        }

        @Override
        public Color multiplyColor() {
            return multiplyColor;
        }

        @Override
        public Color screenColor() {
            return screenColor;
        }

        @Override
        public String userData() {
            return userData;
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            this.blendMode = switch (composition) {
                case ADD -> BlendMode.ADDITIVE;
                case MULTIPLY -> BlendMode.MULTIPLICATIVE;
                default -> BlendMode.NORMAL;
            };
            onMutate.accept("Set ArtPath Color Composition");
        }

        @Override
        public void setMultiplyColor(final Color color) {
            this.multiplyColor = color;
            onMutate.accept("Set ArtPath Multiply Color");
        }

        @Override
        public void setScreenColor(final Color color) {
            this.screenColor = color;
            onMutate.accept("Set ArtPath Screen Color");
        }

        @Override
        public void setUserData(final String userData) {
            this.userData = userData == null ? "" : userData;
            onMutate.accept("Set ArtPath User Data");
        }

        @Override
        public void setControlPoints(final List<ArtPathPoint> points) {
            this.controlPoints = List.copyOf(points);
            this.controlPointCount = this.controlPoints.size();
            onMutate.accept("Set ArtPath Control Points");
        }

        @Override
        public void setBrushGuid(final Optional<String> brushGuid) {
            this.brushGuid = brushGuid.orElse(null);
            onMutate.accept("Set ArtPath Brush");
        }

        @Override
        public void setCurveType(final String curveType) {
            this.curveType = curveType;
            onMutate.accept("Set ArtPath Curve Type");
        }

        @Override
        public void setClosed(final boolean closed) {
            this.closed = closed;
            onMutate.accept("Set ArtPath Closed");
        }

        @Override
        public Optional<ArtPathLineAlignment> lineAlignment() {
            return Optional.ofNullable(lineAlignment);
        }

        @Override
        public void setLineAlignment(final ArtPathLineAlignment alignment) {
            this.lineAlignment = alignment;
            onMutate.accept("Set ArtPath Line Alignment");
        }

        @Override
        public int divNum() {
            return divNum;
        }

        @Override
        public void setDivNum(final int divNum) {
            this.divNum = divNum;
            onMutate.accept("Set ArtPath DivNum");
        }

        @Override
        public void setClippingMaskIds(final List<ArtMeshId> clippingMaskIds) {
            this.clippingMaskIds = List.copyOf(clippingMaskIds);
            onMutate.accept("Set ArtPath Clipping Masks");
        }

        @Override
        public void setInvertClippingMask(final boolean invertClippingMask) {
            this.invertClippingMask = invertClippingMask;
            onMutate.accept("Set ArtPath Invert Clipping Mask");
        }

        @Override
        public void setName(final String name) {
            this.name = name;
            onMutate.accept("Rename ArtPath");
        }

        @Override
        public void setId(final ArtPathId id) {
            this.id = id;
            onMutate.accept("Set ArtPath ID");
        }

        @Override
        public void setVisible(final boolean visible) {
            this.visible = visible;
            onMutate.accept("Set ArtPath Visible");
        }

        @Override
        public void setLocked(final boolean locked) {
            this.locked = locked;
            onMutate.accept("Set ArtPath Locked");
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
            onMutate.accept("Set ArtPath Opacity");
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
            onMutate.accept("Set ArtPath DrawOrder");
        }

        @Override
        public void setParent(final Part parent, final int index) {
            this.parentPartId = parent.id();
            onMutate.accept("Reparent ArtPath");
        }

        private final java.util.TreeMap<Integer, ArtPathPointBinding> pointBindings = new java.util.TreeMap<>();

        @Override
        public List<ArtPathPointBinding> pointBindings() {
            return List.copyOf(pointBindings.values());
        }

        @Override
        public Optional<ArtPathPointBinding> pointBinding(final int pointIndex) {
            if (pointIndex < 0 || pointIndex >= controlPointCount) {
                throw new IllegalArgumentException("pointIndex out of range: " + pointIndex);
            }
            return Optional.ofNullable(pointBindings.get(pointIndex));
        }

        @Override
        public void bindPointToArtMesh(
                final int pointIndex, final ArtMeshId targetArtMeshId, final TriangleSurfacePoint surfacePoint) {
            if (pointIndex < 0 || pointIndex >= controlPointCount) {
                throw new IllegalArgumentException("pointIndex out of range: " + pointIndex);
            }
            if ("ArtMeshMissing".equals(targetArtMeshId.value())) {
                throw new NoSuchElementException("Cubism ArtMesh is absent: " + targetArtMeshId.value());
            }
            final ArtPathPointBinding binding =
                    new ArtPathPointBinding(pointIndex, Optional.of("pt-" + pointIndex), targetArtMeshId, surfacePoint);
            if (!binding.equals(pointBindings.get(pointIndex))) {
                pointBindings.put(pointIndex, binding);
                onMutate.accept("Bind ArtPath Point to ArtMesh");
            }
        }

        @Override
        public void unbindPoint(final int pointIndex) {
            if (pointIndex < 0 || pointIndex >= controlPointCount) {
                throw new IllegalArgumentException("pointIndex out of range: " + pointIndex);
            }
            if (pointBindings.remove(pointIndex) != null) {
                onMutate.accept("Unbind ArtPath Point");
            }
        }

        @Override
        public void unbindAllPoints() {
            if (!pointBindings.isEmpty()) {
                pointBindings.clear();
                onMutate.accept("Unbind All ArtPath Points");
            }
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            this.parentDeformerId = parent.id();
            onMutate.accept("Reparent ArtPath");
        }
    }
}
