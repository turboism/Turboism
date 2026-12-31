package dev.turboism.plugin.mcp.domain.mesh.artpath;

import static dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import java.util.List;
import java.util.Map;

public final class McpArtPathSchemas {
    private McpArtPathSchemas() {}

    static Map<String, Object> readDefinition() {
        return linked(
                entry("name", ART_PATHS_READ),
                entry("title", "Read Cubism ArtPaths"),
                entry(
                        "description",
                        "Reads Cubism 5.0+ ArtPath objects, brush presets, stored keyforms, control-point-to-ArtMesh "
                                + "surface bindings, default brush settings, and headless ArtMesh line-info sampling "
                                + "from the active modeling document (operation: list, get, brushes, keyform, "
                                + "point_bindings, default_brush, or pick_line_info). Exposes ID, name, parent "
                                + "part/deformer, visibility/lock flags, opacity, draw order, brush GUID, curve type, "
                                + "line alignment, control points, closed flag, clipping mask metadata, point bindings, "
                                + "brush catalog presets (including spriteData), default brush settings, and headless "
                                + "line-width/center picks."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry(
                                                "operation",
                                                enumSchema(
                                                        "Read operation.",
                                                        List.of(
                                                                "list",
                                                                "get",
                                                                "brushes",
                                                                "keyform",
                                                                "point_bindings",
                                                                "default_brush",
                                                                "pick_line_info"))),
                                        entry(
                                                "id",
                                                stringSchema(
                                                        "ArtPath ID (required for get, keyform, and point_bindings).",
                                                        1,
                                                        256)),
                                        entry(
                                                "pointIndex",
                                                integerSchema(
                                                        "Optional zero-based control point index filter (point_bindings only).",
                                                        0,
                                                        MAX_CONTROL_POINTS - 1)),
                                        entry(
                                                "artMeshId",
                                                stringSchema(
                                                        "Target ArtMesh ID (required for pick_line_info).", 1, 256)),
                                        entry(
                                                "startPoint",
                                                point2Schema("Sampling segment start point (pick_line_info).")),
                                        entry("endPoint", point2Schema("Sampling segment end point (pick_line_info).")),
                                        entry("param", lineInfoPickParamSchema()),
                                        entry(
                                                "coordinates",
                                                linked(
                                                        entry("type", "array"),
                                                        entry(
                                                                "description",
                                                                "Complete parameter-GUID coordinate tuple (required for keyform)."),
                                                        entry("minItems", 1),
                                                        entry("maxItems", 32),
                                                        entry(
                                                                "items",
                                                                object(
                                                                        properties(
                                                                                entry(
                                                                                        "parameterGuid",
                                                                                        stringSchema(
                                                                                                "Parameter GUID.",
                                                                                                1,
                                                                                                256)),
                                                                                entry(
                                                                                        "value",
                                                                                        Map.of("type", "number"))),
                                                                        List.of("parameterGuid", "value"))))),
                                        entry(
                                                "offset",
                                                integerSchema(
                                                        "Zero-based list offset (list or brushes).",
                                                        0,
                                                        Integer.MAX_VALUE)),
                                        entry(
                                                "limit",
                                                integerSchema(
                                                        "Maximum items to return (list or brushes, 1..200).",
                                                        1,
                                                        MAX_LIMIT)),
                                        entry(
                                                McpListQuery.EXPECTED_STATE,
                                                oneOf(McpExpectedState.schema(), SUPPORT.stateTokenSchema()))),
                                List.of("operation"))),
                entry(
                        "outputSchema",
                        SUPPORT.readOutputSchema(List.of(
                                Map.entry("brushes", brushPageSchema()),
                                Map.entry("keyform", keyformResultSchema()),
                                Map.entry("point_bindings", pointBindingsResultSchema()),
                                Map.entry("default_brush", defaultBrushSettingSchema()),
                                Map.entry("pick_line_info", lineInfoPickResultSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    static Map<String, Object> writeDefinition() {
        return linked(
                entry("name", ART_PATHS_WRITE),
                entry("title", "Edit Cubism ArtPaths"),
                entry(
                        "description",
                        "Performs undoable Cubism 5.0+ ArtPath authoring, draw-attribute, control-point-to-ArtMesh "
                                + "surface binding, custom brush lifecycle, and default brush setting edits (operation: "
                                + "create, rename, set_id, edit, set_geometry, set_brush, delete, bind_point, "
                                + "unbind_point, unbind_all_points, create_brush, update_brush, delete_brush, or "
                                + "set_default_brush). "
                                + "All mutations run inside the native Editor Undo envelope with palette refresh."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("operation", enumSchema("Write operation.", WRITE_OPERATIONS)),
                                        entry(
                                                "id",
                                                stringSchema(
                                                        "Target ArtPath ID (required for ArtPath mutations except create).",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                stringSchema(
                                                        "Display name (create, rename, create_brush, or update_brush).",
                                                        1,
                                                        1024)),
                                        entry("newId", stringSchema("New Cubism ID (set_id only).", 1, 256)),
                                        entry(
                                                "brushId",
                                                stringSchema(
                                                        "Custom brush Cubism ID (create_brush or update_brush).",
                                                        1,
                                                        256)),
                                        entry(
                                                "opacity",
                                                linked(
                                                        entry("type", "number"),
                                                        entry(
                                                                "description",
                                                                "Opacity within [0, 1] (edit or set_default_brush)."),
                                                        entry("minimum", 0.0),
                                                        entry("maximum", 1.0))),
                                        entry(
                                                "width",
                                                linked(
                                                        entry("type", "number"),
                                                        entry(
                                                                "description",
                                                                "Default brush width >= 0 (set_default_brush only)."),
                                                        entry("minimum", 0.0))),
                                        entry("color", colorSchema()),
                                        entry(
                                                "drawOrder",
                                                integerSchema("Draw order within [0, 1000] (edit only).", 0, 1000)),
                                        entry(
                                                "visible",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry("description", "Visibility flag (edit only)."))),
                                        entry(
                                                "locked",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry("description", "Lock flag (edit only)."))),
                                        entry(
                                                "colorComposition",
                                                enumSchema(
                                                        "Color composition / blend mode (edit only).",
                                                        COLOR_COMPOSITION_NAMES)),
                                        entry("multiplyColor", colorSchema()),
                                        entry("screenColor", colorSchema()),
                                        entry(
                                                "userData",
                                                linked(
                                                        entry("type", List.of("string", "null")),
                                                        entry("maxLength", MAX_USER_DATA_LENGTH),
                                                        entry(
                                                                "description",
                                                                "ArtPath user data string, or null/empty to clear (edit only)."))),
                                        entry(
                                                "controlPoints",
                                                linked(
                                                        entry("type", "array"),
                                                        entry(
                                                                "description",
                                                                "Ordered ArtPath control points (create or set_geometry; >= 2 points)."),
                                                        entry("minItems", 2),
                                                        entry("maxItems", MAX_CONTROL_POINTS),
                                                        entry("items", controlPointInputSchema()))),
                                        entry(
                                                "closed",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry(
                                                                "description",
                                                                "Whether the ArtPath curve is closed (create or set_geometry)."))),
                                        entry(
                                                "brushGuid",
                                                linked(
                                                        entry("type", List.of("string", "null")),
                                                        entry(
                                                                "description",
                                                                "Brush GUID (create, set_brush, update_brush, or delete_brush)."))),
                                        entry(
                                                "curveType",
                                                stringSchema(
                                                        "Line algorithm / curve type (create, set_geometry, create_brush, or update_brush).",
                                                        1,
                                                        64)),
                                        entry(
                                                "lineAlignment",
                                                enumSchema(
                                                        "ArtPath line alignment (create, set_geometry, or edit).",
                                                        LINE_ALIGNMENT_NAMES)),
                                        entry(
                                                "divNum",
                                                linked(
                                                        entry("type", "integer"),
                                                        entry("minimum", 1),
                                                        entry("maximum", 200),
                                                        entry(
                                                                "description",
                                                                "ArtPath curve subdivision density in [1, 200] (create, set_geometry, or edit)."))),
                                        entry(
                                                "widthCoefficient",
                                                linked(
                                                        entry("type", "number"),
                                                        entry("minimum", 0.0),
                                                        entry(
                                                                "description",
                                                                "Non-negative brush stroke width coefficient (create_brush or update_brush)."))),
                                        entry("textureUvData", textureUvDataSchema()),
                                        entry("fixWidthData", fixWidthDataSchema()),
                                        entry("textureInput", textureInputSchema()),
                                        entry("spriteData", spriteDataSchema()),
                                        entry(
                                                "clearTextureInput",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry(
                                                                "description",
                                                                "Clear active texture input on update_brush."))),
                                        entry(
                                                "clippingMaskIds",
                                                linked(
                                                        entry("type", "array"),
                                                        entry(
                                                                "description",
                                                                "Clipping mask ArtMesh IDs (set_geometry only)."),
                                                        entry("maxItems", MAX_CLIPPING_MASKS),
                                                        entry("items", stringSchema()))),
                                        entry(
                                                "invertClippingMask",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry(
                                                                "description",
                                                                "Invert clipping mask flag (set_geometry only)."))),
                                        entry(
                                                "parent",
                                                object(
                                                        properties(
                                                                entry(
                                                                        "kind",
                                                                        enumSchema(
                                                                                "Parent kind.",
                                                                                List.of(
                                                                                        "part",
                                                                                        "warp_deformer",
                                                                                        "rotation_deformer",
                                                                                        "deformer"))),
                                                                entry("id", stringSchema("Parent object ID.", 1, 256))),
                                                        List.of("kind", "id"))),
                                        entry(
                                                "parentIndex",
                                                integerSchema(
                                                        "Sibling index under parent; -1 appends (edit only).",
                                                        -1,
                                                        Integer.MAX_VALUE)),
                                        entry(
                                                "pointIndex",
                                                integerSchema(
                                                        "Zero-based control point index (bind_point or unbind_point).",
                                                        0,
                                                        MAX_CONTROL_POINTS - 1)),
                                        entry(
                                                "targetArtMeshId",
                                                stringSchema(
                                                        "Target ArtMesh ID to bind the control point to (bind_point only).",
                                                        1,
                                                        256)),
                                        entry("surfacePoint", triangleSurfacePointSchema()),
                                        entry(
                                                "expectedState",
                                                object(
                                                        properties(
                                                                entry("documentId", Map.of("type", "string")),
                                                                entry("modelId", Map.of("type", "string")),
                                                                entry("historyAvailability", Map.of("type", "string")),
                                                                entry("historyGeneration", Map.of("type", "integer")),
                                                                entry("historyRevision", Map.of("type", "integer")),
                                                                entry("providerVersion", Map.of("type", "string"))),
                                                        List.of()))),
                                List.of("operation"))),
                entry(
                        "outputSchema",
                        SUPPORT.writeOutputSchema(
                                ART_PATH_WRITE_OPERATIONS,
                                List.of(
                                        new McpArtPathGlueSupport.ExtraWriteBranch(
                                                BRUSH_WRITE_OPERATIONS, BRUSH_TARGET_KIND, brushPresetSchema()),
                                        new McpArtPathGlueSupport.ExtraWriteBranch(
                                                DEFAULT_BRUSH_WRITE_OPERATIONS,
                                                DEFAULT_BRUSH_TARGET_KIND,
                                                defaultBrushSettingSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> keyformResultSchema() {
        return object(
                linked(
                        entry(
                                "coordinates",
                                linked(
                                        entry("type", "array"),
                                        entry(
                                                "items",
                                                object(
                                                        linked(
                                                                entry("parameterGuid", Map.of("type", "string")),
                                                                entry("value", Map.of("type", "number"))),
                                                        List.of("parameterGuid", "value"))))),
                        entry("defaultKeyform", Map.of("type", "boolean")),
                        entry("formGuid", Map.of("type", "string")),
                        entry("drawOrder", Map.of("type", "integer")),
                        entry("opacity", Map.of("type", "number")),
                        entry("multiplyColor", nullable(colorSchema())),
                        entry("screenColor", nullable(colorSchema())),
                        entry("controlPoints", linked(entry("type", "array"), entry("items", controlPointSchema())))),
                List.of(
                        "coordinates",
                        "defaultKeyform",
                        "formGuid",
                        "drawOrder",
                        "opacity",
                        "multiplyColor",
                        "screenColor",
                        "controlPoints"));
    }

    static Map<String, Object> pointBindingsResultSchema() {
        return object(
                linked(
                        entry("id", stringSchema()),
                        entry("pointIndex", nullable(nonNegativeInteger())),
                        entry("bindings", array(pointBindingSchema()))),
                List.of("id", "pointIndex", "bindings"));
    }

    static Map<String, Object> pointBindingSchema() {
        return object(
                linked(
                        entry("pointIndex", nonNegativeInteger()),
                        entry("pointId", nullableString()),
                        entry("targetArtMeshId", stringSchema()),
                        entry("surfacePoint", triangleSurfacePointSchema())),
                List.of("pointIndex", "pointId", "targetArtMeshId", "surfacePoint"));
    }

    static Map<String, Object> triangleSurfacePointSchema() {
        final Map<String, Object> weight = numberSchema();
        return object(
                linked(
                        entry("vertexIndex1", nonNegativeInteger()),
                        entry("weight1", weight),
                        entry("vertexIndex2", nonNegativeInteger()),
                        entry("weight2", weight),
                        entry("vertexIndex3", nonNegativeInteger()),
                        entry("weight3", weight)),
                List.of("vertexIndex1", "weight1", "vertexIndex2", "weight2", "vertexIndex3", "weight3"));
    }

    static Map<String, Object> brushPageSchema() {
        return SUPPORT.pageSchema(brushPresetSchema());
    }

    static Map<String, Object> brushPresetSchema() {
        return object(
                linked(
                        entry("guid", stringSchema()),
                        entry("name", stringSchema()),
                        entry("id", nullableString()),
                        entry("curveType", nullableString()),
                        entry("widthCoefficient", numberSchema()),
                        entry("textureUvData", nullable(textureUvDataSchema())),
                        entry("fixWidthData", nullable(fixWidthDataSchema())),
                        entry("textureInput", nullable(textureInputSchema())),
                        entry("spriteData", nullable(spriteDataSchema()))),
                List.of(
                        "guid",
                        "name",
                        "id",
                        "curveType",
                        "widthCoefficient",
                        "textureUvData",
                        "fixWidthData",
                        "textureInput",
                        "spriteData"));
    }

    static Map<String, Object> spriteDataSchema() {
        return object(
                linked(
                        entry("density", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("atlasSizeInfo", array(integerSchema())),
                        entry("atlasUvInfo", array(numberSchema())),
                        entry("useTextureMagnification", linked(entry("type", "number"), entry("minimum", 0.0)))),
                List.of("density", "atlasSizeInfo", "atlasUvInfo", "useTextureMagnification"));
    }

    static Map<String, Object> defaultBrushSettingSchema() {
        return object(
                linked(
                        entry("width", numberSchema()),
                        entry("opacity", numberSchema()),
                        entry("color", colorSchema()),
                        entry("brushGuid", nullableString())),
                List.of("width", "opacity", "color", "brushGuid"));
    }

    static Map<String, Object> point2Schema(final String description) {
        return linked(
                entry("type", "object"),
                entry("description", description),
                entry("properties", linked(entry("x", numberSchema()), entry("y", numberSchema()))),
                entry("required", List.of("x", "y")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> lineInfoPickParamSchema() {
        return object(
                linked(
                        entry("colorDiffThreshold", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("maxLineWidth", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("lineStep", linked(entry("type", "number"), entry("exclusiveMinimum", 0.0))),
                        entry(
                                "alphaThreshold",
                                linked(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0))),
                        entry("searchRange", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("ignoreInvisiblePoint", booleanSchema())),
                List.of());
    }

    static Map<String, Object> lineInfoPickResultSchema() {
        return object(
                linked(
                        entry("lineWidth", nullable(numberSchema())),
                        entry(
                                "lineCenter",
                                nullable(object(
                                        linked(entry("x", numberSchema()), entry("y", numberSchema())),
                                        List.of("x", "y"))))),
                List.of("lineWidth", "lineCenter"));
    }

    static Map<String, Object> textureUvDataSchema() {
        return object(
                linked(
                        entry("up", numberSchema()),
                        entry("upInter", numberSchema()),
                        entry("center", numberSchema()),
                        entry("downInter", numberSchema()),
                        entry("down", numberSchema()),
                        entry("inStart", numberSchema()),
                        entry("repeatStart", numberSchema()),
                        entry("repeatEnd", numberSchema()),
                        entry("outEnd", numberSchema())),
                List.of(
                        "up",
                        "upInter",
                        "center",
                        "downInter",
                        "down",
                        "inStart",
                        "repeatStart",
                        "repeatEnd",
                        "outEnd"));
    }

    static Map<String, Object> fixWidthDataSchema() {
        return object(
                linked(entry("upFixedWidth", numberSchema()), entry("downFixedWidth", numberSchema())),
                List.of("upFixedWidth", "downFixedWidth"));
    }

    static Map<String, Object> textureInputSchema() {
        return object(
                linked(
                        entry(
                                "kind",
                                enumSchema(List.of(
                                        ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE,
                                        ArtPathBrushPreset.TextureInput.KIND_TEXTURE_ATLAS_REGION))),
                        entry("resourceGuid", stringSchema())),
                List.of("kind", "resourceGuid"));
    }

    static Map<String, Object> artPathSchema() {
        return object(
                linked(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("index", nonNegativeInteger()),
                        entry("parentPartId", nullableString()),
                        entry("parentDeformerId", nullableString()),
                        entry("visible", booleanSchema()),
                        entry("locked", booleanSchema()),
                        entry("visibleInHierarchy", booleanSchema()),
                        entry("lockedInHierarchy", booleanSchema()),
                        entry("opacity", numberSchema()),
                        entry("drawOrder", integerSchema()),
                        entry("blendMode", nullableString()),
                        entry("multiplyColor", nullable(colorSchema())),
                        entry("screenColor", nullable(colorSchema())),
                        entry("userData", nullableString()),
                        entry("brushGuid", nullableString()),
                        entry("curveType", nullableString()),
                        entry("lineAlignment", nullable(enumSchema(LINE_ALIGNMENT_NAMES))),
                        entry("divNum", nullable(integerSchema())),
                        entry("controlPointCount", nonNegativeInteger()),
                        entry("controlPoints", array(controlPointSchema())),
                        entry("closed", booleanSchema()),
                        entry("clippingMaskIds", array(stringSchema())),
                        entry("invertClippingMask", booleanSchema()),
                        entry("pointBindings", array(pointBindingSchema())),
                        entry("availability", constant("AVAILABLE"))),
                List.of(
                        "id",
                        "name",
                        "index",
                        "parentPartId",
                        "parentDeformerId",
                        "visible",
                        "locked",
                        "visibleInHierarchy",
                        "lockedInHierarchy",
                        "opacity",
                        "drawOrder",
                        "blendMode",
                        "multiplyColor",
                        "screenColor",
                        "userData",
                        "brushGuid",
                        "curveType",
                        "lineAlignment",
                        "divNum",
                        "controlPointCount",
                        "controlPoints",
                        "closed",
                        "clippingMaskIds",
                        "invertClippingMask",
                        "pointBindings",
                        "availability"));
    }

    static Map<String, Object> controlPointSchema() {
        return object(
                linked(
                        entry("pointId", nullableString()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("width", numberSchema()),
                        entry("opacity", numberSchema()),
                        entry("color", colorSchema()),
                        entry("corner", booleanSchema())),
                List.of("pointId", "x", "y", "width", "opacity", "color", "corner"));
    }

    static Map<String, Object> controlPointInputSchema() {
        return object(
                linked(
                        entry("pointId", nullableString()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("width", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("opacity", linked(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0))),
                        entry("color", colorSchema()),
                        entry("corner", booleanSchema())),
                List.of("x", "y"));
    }

    static Map<String, Object> colorSchema() {
        final Map<String, Object> channel =
                linked(entry("type", "number"), entry("minimum", 0.0), entry("maximum", 1.0));
        return object(
                linked(entry("red", channel), entry("green", channel), entry("blue", channel), entry("alpha", channel)),
                List.of("red", "green", "blue", "alpha"));
    }
}
