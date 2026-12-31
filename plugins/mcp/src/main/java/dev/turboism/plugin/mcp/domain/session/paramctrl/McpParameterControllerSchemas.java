package dev.turboism.plugin.mcp.domain.session.paramctrl;

import static dev.turboism.plugin.mcp.support.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.List;
import java.util.Map;

/** JSON schema definitions for MCP Parameter Controller read and apply tools. */
public final class McpParameterControllerSchemas {

    private static final List<String> CONTROLLER_KINDS = List.of("SINGLE_POINT", "DIRECTION");
    private static final List<String> ASSESSOR_MODES =
            List.of("SINGLE_POINT_POSITION", "DIRECTION", "AIM", "AREA_POSITION");
    private static final List<String> POINT_KINDS = List.of("ART_MESH", "INSTANT_DRAG", "OTHER");
    private static final List<String> WRITABLE_POINT_KINDS = List.of("ART_MESH", "INSTANT_DRAG");

    private McpParameterControllerSchemas() {}

    /**
     * Builds the MCP tool definition for reading Parameter Controllers and preview cache status.
     *
     * @param readToolName the MCP tool name
     * @param maxIdLength maximum allowed identifier length
     * @return immutable tool definition map
     */
    public static Map<String, Object> readDefinition(final String readToolName, final int maxIdLength) {
        return readToolDefinition(
                readToolName,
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
                readOutputSchema(maxIdLength));
    }

    /**
     * Builds the MCP tool definition for mutating, baking, or managing PreviewSceneCache for Parameter Controllers.
     *
     * @param applyToolName the MCP tool name
     * @param operations supported operation names
     * @param maxIdLength maximum allowed identifier length
     * @param maxJsonLength maximum allowed JSON payload length
     * @return immutable tool definition map
     */
    public static Map<String, Object> applyDefinition(
            final String applyToolName, final List<String> operations, final int maxIdLength, final int maxJsonLength) {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", operations)),
                        entry("controllerGuid", text(maxIdLength)),
                        entry("name", text(maxIdLength)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(maxIdLength))),
                        entry("targetTracking", targetTrackingSchema(maxIdLength)),
                        entry("pointGuids", Map.of("type", "array", "items", text(maxIdLength))),
                        entry("points", Map.of("type", "array", "items", pointSpecSchema(maxIdLength))),
                        entry("pointColor", colorSchema()),
                        entry("selectLock", Map.of("type", "boolean")),
                        entry("pointGuid", text(maxIdLength)),
                        entry("point", pointSpecSchema(maxIdLength)),
                        entry("position", pointPositionSchema(maxIdLength)),
                        entry("json", text(maxJsonLength)),
                        entry("startControllerGuid", text(maxIdLength)),
                        entry("endControllerGuid", text(maxIdLength)),
                        entry("lineControllerGuid", text(maxIdLength)),
                        entry(
                                "calculationOrder",
                                Map.of("type", "array", "items", calculationOrderUpdateSchema(maxIdLength))),
                        entry("headControllerGuids", Map.of("type", "array", "items", text(maxIdLength)))),
                List.of("expectedState", "operation"));

        return writeToolDefinition(
                applyToolName,
                "Mutate, Reorder, Import, Bake, or Manage Preview Cache for Parameter Controllers",
                "Creates, updates, removes, converts/splits/reverses line controllers, reorders calculation "
                        + "groups, or headlessly imports (.paramctrl3.json) Cubism 5.2+ Animation Parameter "
                        + "Controllers on Cubism 5.2.00–5.3.05 with native Undo admission (joining active "
                        + "turboism.transaction.execute envelopes), runs standalone synchronous headless permanent "
                        + "bake (with optional headControllerGuids filtering; not modeling-transaction eligible), "
                        + "or refreshes/clears the non-destructive PreviewSceneCache. Requires a fresh "
                        + "expectedState token from turboism.parameter_controller.read.",
                inputSchema,
                applyOutputSchema(operations, maxIdLength));
    }

    private static Map<String, Object> colorSchema() {
        final Map<String, Object> channel = Map.of("type", "number");
        return object(
                linked(entry("red", channel), entry("green", channel), entry("blue", channel), entry("alpha", channel)),
                List.of("red", "green", "blue", "alpha"));
    }

    private static Map<String, Object> targetTrackingSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("targetControllerGuid", text(maxIdLength)),
                        entry("weight", Map.of("type", "number", "minimum", 0, "maximum", 100)),
                        entry("mode", Map.of("type", "string", "enum", ASSESSOR_MODES)),
                        entry("enablePreStartContact", Map.of("type", "boolean")),
                        entry("enablePostEndContact", Map.of("type", "boolean")),
                        entry("targetTrackGuid", text(maxIdLength))),
                List.of("targetControllerGuid", "weight"));
    }

    private static Map<String, Object> controllerSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("guid", text(maxIdLength)),
                        entry("name", text(maxIdLength)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(maxIdLength))),
                        entry("pointGuids", Map.of("type", "array", "items", text(maxIdLength))),
                        entry("targetTracking", targetTrackingSchema(maxIdLength)),
                        entry("pointColor", colorSchema()),
                        entry("selectLock", Map.of("type", "boolean"))),
                List.of("guid", "name", "kind", "standAlone", "controlParameterIds", "pointGuids"));
    }

    private static Map<String, Object> calculationOrderEntrySchema(final int maxIdLength) {
        return object(
                linked(
                        entry("trackGuid", text(maxIdLength)),
                        entry("headControllerGuid", text(maxIdLength)),
                        entry("controllerGuids", Map.of("type", "array", "items", text(maxIdLength))),
                        entry("enabled", Map.of("type", "boolean"))),
                List.of("trackGuid", "headControllerGuid", "controllerGuids", "enabled"));
    }

    private static Map<String, Object> calculationOrderUpdateSchema(final int maxIdLength) {
        return object(
                linked(entry("headControllerGuid", text(maxIdLength)), entry("enabled", Map.of("type", "boolean"))),
                List.of("headControllerGuid", "enabled"));
    }

    private static Map<String, Object> previewBakeSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("bakedGroupCount", nonNegativeInteger()),
                        entry("bakedHeadControllerGuids", Map.of("type", "array", "items", text(maxIdLength))),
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

    private static Map<String, Object> pointOutputSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("pointGuid", text(maxIdLength)),
                        entry("kind", Map.of("type", "string", "enum", POINT_KINDS)),
                        entry("canUseEffector", Map.of("type", "boolean")),
                        entry("drawableId", text(maxIdLength)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of("pointGuid", "kind", "canUseEffector"));
    }

    private static Map<String, Object> pointSpecSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("pointGuid", text(maxIdLength)),
                        entry("kind", Map.of("type", "string", "enum", WRITABLE_POINT_KINDS)),
                        entry("drawableId", text(maxIdLength)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of("kind"));
    }

    private static Map<String, Object> pointPositionSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("drawableId", text(maxIdLength)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of());
    }

    private static Map<String, Object> previewCacheRangeSchema() {
        return object(
                linked(entry("startFrame", nonNegativeInteger()), entry("endFrame", nonNegativeInteger())),
                List.of("startFrame", "endFrame"));
    }

    private static Map<String, Object> readOutputSchema(final int maxIdLength) {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", strictWave1Schema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema(maxIdLength))),
                        entry("pointCount", nonNegativeInteger()),
                        entry("points", Map.of("type", "array", "items", pointOutputSchema(maxIdLength))),
                        entry("json", Map.of("type", "string")),
                        entry(
                                "calculationOrder",
                                Map.of("type", "array", "items", calculationOrderEntrySchema(maxIdLength))),
                        entry("hasPreviewCacheForFrame", Map.of("type", "boolean")),
                        entry("previewCachedFrameCount", nonNegativeInteger()),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema(final List<String> operations, final int maxIdLength) {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", operations)),
                        entry("controllerGuid", text(maxIdLength)),
                        entry("createdControllerGuid", text(maxIdLength)),
                        entry("createdControllerGuids", Map.of("type", "array", "items", text(maxIdLength))),
                        entry("pointGuid", text(maxIdLength)),
                        entry("bake", previewBakeSchema(maxIdLength)),
                        entry("previewBake", previewBakeSchema(maxIdLength)),
                        entry("previewCacheRefreshed", Map.of("type", "boolean")),
                        entry("previewCacheCleared", Map.of("type", "boolean")),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", strictWave1Schema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema(maxIdLength))),
                        entry("pointCount", nonNegativeInteger()),
                        entry("points", Map.of("type", "array", "items", pointOutputSchema(maxIdLength))),
                        entry(
                                "calculationOrder",
                                Map.of("type", "array", "items", calculationOrderEntrySchema(maxIdLength))),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }
}
