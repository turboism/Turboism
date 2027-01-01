package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.domain.session.parameter.McpParameterControllerDomain.*;
import static dev.turboism.plugin.mcp.support.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.List;
import java.util.Map;

/** Tool schemas extracted from {@link McpParameterControllerDomain}. */
public final class McpParameterControllerSchemas {
    private McpParameterControllerSchemas() {}

    private static Map<String, Object> colorSchema() {
        final Map<String, Object> channel = Map.of("type", "number");
        return object(
                linked(entry("red", channel), entry("green", channel), entry("blue", channel), entry("alpha", channel)),
                List.of("red", "green", "blue", "alpha"));
    }

    private static Map<String, Object> targetTrackingSchema() {
        return object(
                linked(
                        entry("targetControllerGuid", text(MAX_ID_LENGTH)),
                        entry("weight", Map.of("type", "number", "minimum", 0, "maximum", 100)),
                        entry("mode", Map.of("type", "string", "enum", ASSESSOR_MODES)),
                        entry("enablePreStartContact", Map.of("type", "boolean")),
                        entry("enablePostEndContact", Map.of("type", "boolean")),
                        entry("targetTrackGuid", text(MAX_ID_LENGTH))),
                List.of("targetControllerGuid", "weight"));
    }

    private static Map<String, Object> controllerSchema() {
        return object(
                linked(
                        entry("guid", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("pointGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("targetTracking", targetTrackingSchema()),
                        entry("pointColor", colorSchema()),
                        entry("selectLock", Map.of("type", "boolean"))),
                List.of("guid", "name", "kind", "standAlone", "controlParameterIds", "pointGuids"));
    }

    private static Map<String, Object> calculationOrderEntrySchema() {
        return object(
                linked(
                        entry("trackGuid", text(MAX_ID_LENGTH)),
                        entry("headControllerGuid", text(MAX_ID_LENGTH)),
                        entry("controllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("enabled", Map.of("type", "boolean"))),
                List.of("trackGuid", "headControllerGuid", "controllerGuids", "enabled"));
    }

    private static Map<String, Object> calculationOrderUpdateSchema() {
        return object(
                linked(entry("headControllerGuid", text(MAX_ID_LENGTH)), entry("enabled", Map.of("type", "boolean"))),
                List.of("headControllerGuid", "enabled"));
    }

    private static Map<String, Object> previewBakeSchema() {
        return object(
                linked(
                        entry("bakedGroupCount", nonNegativeInteger()),
                        entry("bakedHeadControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("succeeded", Map.of("type", "boolean"))),
                List.of("bakedGroupCount", "bakedHeadControllerGuids", "succeeded"));
    }

    private static Map<String, Object> point2Schema() {
        return object(
                linked(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))), List.of("x", "y"));
    }

    private static Map<String, Object> triangleSchema() {
        return object(
                linked(
                        entry("vertexIndex1", nonNegativeInteger()),
                        entry("weight1", Map.of("type", "number")),
                        entry("vertexIndex2", nonNegativeInteger()),
                        entry("weight2", Map.of("type", "number")),
                        entry("vertexIndex3", nonNegativeInteger()),
                        entry("weight3", Map.of("type", "number"))),
                List.of("vertexIndex1", "weight1", "vertexIndex2", "weight2", "vertexIndex3", "weight3"));
    }

    private static Map<String, Object> pointOutputSchema() {
        return object(
                linked(
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", POINT_KINDS)),
                        entry("canUseEffector", Map.of("type", "boolean")),
                        entry("drawableId", text(MAX_ID_LENGTH)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of("pointGuid", "kind", "canUseEffector"));
    }

    private static Map<String, Object> pointSpecSchema() {
        return object(
                linked(
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", WRITABLE_POINT_KINDS)),
                        entry("drawableId", text(MAX_ID_LENGTH)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of("kind"));
    }

    private static Map<String, Object> pointPositionSchema() {
        return object(
                linked(
                        entry("drawableId", text(MAX_ID_LENGTH)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of());
    }

    private static Map<String, Object> previewCacheRangeSchema() {
        return object(
                linked(entry("startFrame", nonNegativeInteger()), entry("endFrame", nonNegativeInteger())),
                List.of("startFrame", "endFrame"));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", strictWave1Schema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema())),
                        entry("pointCount", nonNegativeInteger()),
                        entry("points", Map.of("type", "array", "items", pointOutputSchema())),
                        entry("json", Map.of("type", "string")),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderEntrySchema())),
                        entry("hasPreviewCacheForFrame", Map.of("type", "boolean")),
                        entry("previewCachedFrameCount", nonNegativeInteger()),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("controllerGuid", text(MAX_ID_LENGTH)),
                        entry("createdControllerGuid", text(MAX_ID_LENGTH)),
                        entry("createdControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("bake", previewBakeSchema()),
                        entry("previewBake", previewBakeSchema()),
                        entry("previewCacheRefreshed", Map.of("type", "boolean")),
                        entry("previewCacheCleared", Map.of("type", "boolean")),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", strictWave1Schema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema())),
                        entry("pointCount", nonNegativeInteger()),
                        entry("points", Map.of("type", "array", "items", pointOutputSchema())),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderEntrySchema())),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    static Map<String, Object> readDefinition() {
        return readToolDefinition(
                READ,
                "Read Parameter Controllers",
                "Reads Cubism 5.2+ Animation Parameter Controllers (Single-point and Direction) on Cubism "
                        + "5.2.00–5.3.05, optionally exports .paramctrl3.json, reads calculation order, or "
                        + "queries non-destructive PreviewSceneCache frame/range status headlessly, and returns "
                        + "a fresh state token for turboism.parameter_controller.apply.",
                object(
                        linked(
                                entry("includeJson", Map.of("type", "boolean")),
                                entry("includeCalculationOrder", Map.of("type", "boolean")),
                                entry("previewCacheFrame", nonNegativeInteger()),
                                entry("previewCacheRange", previewCacheRangeSchema())),
                        List.of()),
                readOutputSchema());
    }

    static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("controllerGuid", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("targetTracking", targetTrackingSchema()),
                        entry("pointGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("points", Map.of("type", "array", "items", pointSpecSchema())),
                        entry("pointColor", colorSchema()),
                        entry("selectLock", Map.of("type", "boolean")),
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("point", pointSpecSchema()),
                        entry("position", pointPositionSchema()),
                        entry("json", text(MAX_JSON_LENGTH)),
                        entry("startControllerGuid", text(MAX_ID_LENGTH)),
                        entry("endControllerGuid", text(MAX_ID_LENGTH)),
                        entry("lineControllerGuid", text(MAX_ID_LENGTH)),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderUpdateSchema())),
                        entry("headControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH)))),
                List.of("expectedState", "operation"));

        return writeToolDefinition(
                APPLY,
                "Mutate, Reorder, Import, Bake, or Manage Preview Cache for Parameter Controllers",
                "Creates, updates, removes, converts/splits/reverses line controllers, reorders calculation "
                        + "groups, or headlessly imports (.paramctrl3.json) Cubism 5.2+ Animation Parameter "
                        + "Controllers on Cubism 5.2.00–5.3.05 with native Undo admission (joining active "
                        + "turboism.transaction.execute envelopes), runs standalone synchronous headless permanent "
                        + "bake (with optional headControllerGuids filtering; not modeling-transaction eligible), "
                        + "or refreshes/clears the non-destructive PreviewSceneCache. Requires a fresh "
                        + "expectedState token from turboism.parameter_controller.read.",
                inputSchema,
                applyOutputSchema());
    }
}
