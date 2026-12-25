package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Schemas for read-only blend-shape observation and batched blend-shape authoring (geometry + opacity). */
final class McpBlendShapeSchemas {
    private static final int POINT_COMPONENTS = 2;
    private static final int MINIMUM_ITEMS = 1;
    private static final int MINIMUM_WEIGHT = 0;
    private static final int MAX_READ_TARGETS = 32;
    private static final int MAX_APPLY_OPERATIONS = 128;

    private static final String ART_MESH = "art_mesh";
    private static final String ART_PATH = "art_path";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final String GLUE = "glue";
    private static final String PART = "part";
    private static final String ALIAS = "alias";
    private static final List<String> KINDS =
            List.of(ART_MESH, ART_PATH, WARP_DEFORMER, ROTATION_DEFORMER, GLUE, PART, ALIAS);

    private McpBlendShapeSchemas() {}

    static Map<String, Object> readDefinition() {
        final Map<String, Object> targetRef = object(
                properties(entry("kind", enumSchema(KINDS)), entry("objectId", id())), List.of("kind", "objectId"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", id()),
                        entry("targets", nonEmptyBoundedArray(targetRef, MAX_READ_TARGETS)),
                        entry("includeUnbound", booleanSchema()),
                        entry("includeGeometry", booleanSchema())),
                List.of());
        final Map<String, Object> weightLimitOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("parameterGuid", stringSchema()),
                        entry("key", numberSchema()),
                        entry("weight", numberSchema())),
                List.of("key", "weight"));
        final Map<String, Object> color = colorSchema();
        final Map<String, Object> editBaseParamOut = object(
                properties(entry("parameterId", stringSchema()), entry("value", numberSchema())),
                List.of("parameterId", "value"));
        final Map<String, Object> baseOut = object(
                properties(
                        entry("formGuid", stringSchema()),
                        entry("opacity", numberSchema()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("intensity", numberSchema()),
                        entry("multiplyColor", color),
                        entry("screenColor", color),
                        entry("geometry", geometry())),
                List.of("formGuid"));
        final Map<String, Object> keyRowOut = object(
                properties(
                        entry("key", numberSchema()),
                        entry("formGuid", stringSchema()),
                        entry("opacity", numberSchema()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("intensity", numberSchema()),
                        entry("multiplyColor", color),
                        entry("screenColor", color),
                        entry("geometry", geometry()),
                        entry("editBaseParameters", array(editBaseParamOut))),
                List.of("key", "formGuid"));
        final Map<String, Object> paramRowOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("parameterGuid", stringSchema()),
                        entry("minimum", numberSchema()),
                        entry("maximum", numberSchema()),
                        entry("defaultValue", numberSchema()),
                        entry("value", numberSchema()),
                        entry("keys", array(keyRowOut)),
                        entry("weightLimits", array(weightLimitOut)),
                        entry("extendedInterpolationEnabled", booleanSchema()),
                        entry("extendedInterpolationMethod", enumSchema(List.of("LINEAR", "ELLIPSE", "SNS_CURVE"))),
                        entry("extendedInterpolationIllegal", booleanSchema())),
                List.of(
                        "parameterId",
                        "parameterGuid",
                        "minimum",
                        "maximum",
                        "defaultValue",
                        "value",
                        "keys",
                        "weightLimits"));
        final Map<String, Object> objectRowOut = object(
                properties(
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", stringSchema()),
                        entry("sourceGuid", stringSchema()),
                        entry("extendedInterpolationEnabled", booleanSchema()),
                        entry("extendedInterpolationContainsIllegal", booleanSchema()),
                        entry("base", baseOut),
                        entry("parameters", array(paramRowOut))),
                List.of("kind", "objectId", "sourceGuid", "base", "parameters"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("state", authoringState()),
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", stringSchema()),
                        entry("sourceGuid", stringSchema()),
                        entry("extendedInterpolationEnabled", booleanSchema()),
                        entry("extendedInterpolationContainsIllegal", booleanSchema()),
                        entry("objects", array(objectRowOut)),
                        entry("base", baseOut),
                        entry("parameters", array(paramRowOut))),
                List.of("ok"));
        return linked(
                entry("name", McpBlendShapeDomain.READ),
                entry("title", "Read blend shapes"),
                entry(
                        "description",
                        "Reads bound BlendShape parameters, key forms, opacities, draw orders, Glue intensities, multiply/screen colors, edit-base parameter snapshots, weight limits, and base geometry on one or up to 32 objects (ArtMesh, ArtPath, WarpDeformer, RotationDeformer, Glue, Part, and Cubism 5.3+ Alias). Returns only bound parameters by default (set includeUnbound=true to list all BlendShape parameters; set includeGeometry=false for a compact summary)."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    static Map<String, Object> applyDefinition() {
        final Map<String, Object> pointOverride = object(
                properties(
                        entry(
                                "index",
                                Map.of("type", "integer", "minimum", 0, "maximum", McpBlendShapeValues.MAX_POINTS - 1)),
                        entry("x", numberSchema()),
                        entry("y", numberSchema())),
                List.of("index", "x", "y"));
        final Map<String, Object> pointDelta = object(
                properties(
                        entry(
                                "index",
                                Map.of("type", "integer", "minimum", 0, "maximum", McpBlendShapeValues.MAX_POINTS - 1)),
                        entry("dx", numberSchema()),
                        entry("dy", numberSchema())),
                List.of("index", "dx", "dy"));
        final Map<String, Object> weightLimit = object(
                properties(
                        entry("parameterId", id()),
                        entry("key", numberSchema()),
                        entry("weight", Map.of("type", "number", "minimum", MINIMUM_WEIGHT, "maximum", MINIMUM_ITEMS))),
                List.of("parameterId", "key", "weight"));
        final Map<String, Object> color = colorSchema();
        final Map<String, Object> editBaseParam = object(
                properties(entry("parameterId", id()), entry("value", numberSchema())),
                List.of("parameterId", "value"));
        final Map<String, Object> op = object(
                properties(
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", id()),
                        entry("parameterId", id()),
                        entry(
                                "action",
                                enumSchema(List.of(
                                        "upsert",
                                        "delete_key",
                                        "unbind",
                                        "move_key",
                                        "bake_extended_interpolation",
                                        "capture_edit_base_parameters",
                                        "clear_edit_base_parameters"))),
                        entry("keys", array(numberSchema(), POINT_COMPONENTS, McpBlendShapeValues.MAX_KEYS)),
                        entry("key", numberSchema()),
                        entry("fromKey", numberSchema()),
                        entry("toKey", numberSchema()),
                        entry("valueMode", enumSchema(List.of("DELTA", "TARGET"))),
                        entry("geometry", geometry()),
                        entry("transform", McpGeometryTransforms.schema()),
                        entry("pointOverrides", nonEmptyBoundedArray(pointOverride, McpBlendShapeValues.MAX_POINTS)),
                        entry("pointDeltas", nonEmptyBoundedArray(pointDelta, McpBlendShapeValues.MAX_POINTS)),
                        entry("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                        entry(
                                "drawOrder",
                                Map.of(
                                        "type",
                                        "integer",
                                        "minimum",
                                        McpBlendShapeValues.MIN_DRAW_ORDER,
                                        "maximum",
                                        McpBlendShapeValues.MAX_DRAW_ORDER)),
                        entry("intensity", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                        entry("multiplyColor", color),
                        entry("screenColor", color),
                        entry("editBaseParameters", boundedArray(editBaseParam, McpBlendShapeDomain.MAX_PARAMETERS)),
                        entry("weightLimits", boundedArray(weightLimit, McpBlendShapeValues.MAX_KEYS))),
                List.of("kind", "objectId", "parameterId"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("operations", nonEmptyBoundedArray(op, MAX_APPLY_OPERATIONS))),
                List.of("operations"));
        final Map<String, Object> output = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", booleanSchema()),
                                entry("error", stringSchema()),
                                entry("message", stringSchema()),
                                entry("appliedCount", nonNegativeInteger()),
                                entry("transactionOutcome", stringSchema()),
                                entry("state", Map.of("type", "object", "additionalProperties", true)))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        return linked(
                entry("name", McpBlendShapeDomain.APPLY),
                entry("title", "Batch bind and author blend shapes"),
                entry(
                        "description",
                        "Binds, moves, deletes, unbinds, bakes extended interpolation, manages edit-base parameter snapshots, and authors up to 128 BlendShape operations across ArtMeshes, ArtPaths, WarpDeformers, RotationDeformers, Glues, Parts, and Cubism 5.3+ Aliases in one Undo transaction. Supports action 'upsert' (default), 'delete_key', 'unbind', 'move_key' (fromKey -> toKey), 'bake_extended_interpolation', 'capture_edit_base_parameters', and 'clear_edit_base_parameters'. Auto-binds batch keys on upsert, and supports full geometry (DELTA or TARGET), geometric transform, partial pointDeltas/pointOverrides, opacity (0..1), drawOrder (0..1000), Glue intensity (0..1), multiplyColor/screenColor, editBaseParameters, and weightLimits."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> colorSchema() {
        return object(
                properties(
                        entry("red", numberSchema()),
                        entry("green", numberSchema()),
                        entry("blue", numberSchema()),
                        entry("alpha", numberSchema())),
                List.of("red", "green", "blue", "alpha"));
    }

    private static Map<String, Object> geometry() {
        return oneOf(
                object(properties(entry(
                        "positions",
                        array(
                                array(numberSchema(), POINT_COMPONENTS, POINT_COMPONENTS),
                                MINIMUM_ITEMS,
                                McpBlendShapeValues.MAX_POINTS)))),
                object(properties(entry(
                        "rotation",
                        object(properties(
                                entry("angle", numberSchema()),
                                entry("originX", numberSchema()),
                                entry("originY", numberSchema()),
                                entry("scale", numberSchema())))))));
    }
}
