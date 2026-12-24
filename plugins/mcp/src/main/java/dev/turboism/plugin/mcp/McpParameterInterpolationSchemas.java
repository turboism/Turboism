package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Schemas for read-only parameter interpolation inspection and batched interpolation authoring. */
final class McpParameterInterpolationSchemas {
    private static final int MAX_READ_TARGETS = 32;
    private static final int MAX_FILTER_PARAMETERS = 128;
    private static final int MAX_APPLY_OPERATIONS = 128;
    private static final int MAX_AXES_PER_OPERATION = 32;
    private static final int MAX_INSERT_POINTS = 64;

    private static final String ART_MESH = "art_mesh";
    private static final String ART_PATH = "art_path";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final List<String> KINDS = List.of(ART_MESH, ART_PATH, WARP_DEFORMER, ROTATION_DEFORMER);
    private static final List<String> METHODS = List.of("LINEAR", "ELLIPSE", "SNS_CURVE");
    private static final List<String> PARAMETER_TYPES = List.of("NORMAL", "BLEND_SHAPE");

    private McpParameterInterpolationSchemas() {}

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
                        entry("parameterIds", nonEmptyBoundedArray(id(), MAX_FILTER_PARAMETERS))),
                List.of());
        final Map<String, Object> paramRowOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("parameterType", enumSchema(PARAMETER_TYPES)),
                        entry("keyCount", nonNegativeInteger()),
                        entry("method", enumSchema(METHODS)),
                        entry("insertPointCount", nonNegativeInteger()),
                        entry("angleScale", numberSchema()),
                        entry("enabled", booleanSchema()),
                        entry("illegal", booleanSchema()),
                        entry("containsIllegal", booleanSchema()),
                        entry("extendedKeys", array(numberSchema()))),
                List.of(
                        "parameterId",
                        "parameterType",
                        "keyCount",
                        "method",
                        "insertPointCount",
                        "angleScale",
                        "enabled",
                        "illegal",
                        "containsIllegal",
                        "extendedKeys"));
        final Map<String, Object> objectRowOut = object(
                properties(
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", stringSchema()),
                        entry("parameters", array(paramRowOut))),
                List.of("kind", "objectId", "parameters"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("state", authoringState()),
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", stringSchema()),
                        entry("objects", array(objectRowOut)),
                        entry("parameters", array(paramRowOut))),
                List.of("ok"));
        return linked(
                entry("name", McpParameterInterpolationDomain.READ),
                entry("title", "Read parameter interpolation"),
                entry(
                        "description",
                        "Reads native extended interpolation settings (LINEAR, ELLIPSE, SNS_CURVE, insertPointCount, angleScale) and diagnostics (parameterType, enabled, illegal, containsIllegal, extendedKeys) for ordinary and BlendShape parameters bound to one or up to 32 ArtMeshes, ArtPaths, WarpDeformers, or RotationDeformers."),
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
        final Map<String, Object> insertPointCount =
                Map.of("type", "integer", "minimum", 0, "maximum", MAX_INSERT_POINTS);
        final Map<String, Object> angleScale = Map.of("type", "number", "exclusiveMinimum", 0);
        final Map<String, Object> axisSpec = object(
                properties(
                        entry("parameterId", id()),
                        entry("remove", booleanSchema()),
                        entry("method", enumSchema(METHODS)),
                        entry("insertPointCount", insertPointCount),
                        entry("angleScale", angleScale)),
                List.of("parameterId"));
        final Map<String, Object> op = object(
                properties(
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", id()),
                        entry("parameterId", id()),
                        entry("remove", booleanSchema()),
                        entry("method", enumSchema(METHODS)),
                        entry("insertPointCount", insertPointCount),
                        entry("angleScale", angleScale),
                        entry("axes", nonEmptyBoundedArray(axisSpec, MAX_AXES_PER_OPERATION))),
                List.of("kind", "objectId"));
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
                entry("name", McpParameterInterpolationDomain.APPLY),
                entry("title", "Batch author parameter interpolation"),
                entry(
                        "description",
                        "Applies up to 128 single-axis or multi-axis extended interpolation updates (LINEAR, ELLIPSE, SNS_CURVE) or removals (remove=true) on ordinary and BlendShape parameters across ArtMeshes, ArtPaths, WarpDeformers, and RotationDeformers in one Undo transaction. Supply either (parameterId + method/remove) or axes=[{parameterId, method, insertPointCount, angleScale, remove}] per target."),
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
}
