package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.*;

/** Schemas for direct batched object appearance and source-property reads and writes. */
final class McpSourcePropertiesSchemas {
    private static final int MAX_TARGETS = 64;
    private static final List<String> KINDS =
            List.of("art_mesh", "warp_deformer", "rotation_deformer", "part", "parameter_group", "parameter");
    private static final List<String> COLOR_COMPOSITIONS =
            Arrays.stream(ColorComposition.values()).map(Enum::name).toList();

    private McpSourcePropertiesSchemas() {}

    static Map<String, Object> readDefinition() {
        final Map<String, Object> targetRef = object(
                properties(entry("kind", enumSchema(KINDS)), entry("objectId", id())), List.of("kind", "objectId"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", id()),
                        entry("targets", nonEmptyBoundedArray(targetRef, MAX_TARGETS))),
                List.of());
        final Map<String, Object> output = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", booleanSchema()),
                                entry("error", stringSchema()),
                                entry("message", stringSchema()),
                                entry("state", Map.of("type", "object", "additionalProperties", true)),
                                entry("properties", Map.of("type", "object", "additionalProperties", true)),
                                entry("objects", Map.of("type", "array")))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        return linked(
                entry("name", McpSourcePropertiesDomain.READ),
                entry("title", "Read object properties"),
                entry(
                        "description",
                        "Reads name, visibility, lock, culling, opacity, drawOrder, invertedMask, blendMode, "
                                + "multiplyColor, screenColor, native labelColor, and optional palette labelTextColor "
                                + "for one or up to 64 ArtMeshes, Deformers, Parts, ParameterGroups, or Parameters."),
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

    static Map<String, Object> writeDefinition() {
        final Map<String, Object> colorSchema = object(
                properties(
                        entry("red", numberSchema()),
                        entry("green", numberSchema()),
                        entry("blue", numberSchema()),
                        entry("alpha", numberSchema())),
                List.of("red", "green", "blue", "alpha"));
        final Map<String, Object> propsPatch = object(
                properties(
                        entry("name", stringSchema()),
                        entry("id", id()),
                        entry("visible", booleanSchema()),
                        entry("locked", booleanSchema()),
                        entry("culling", booleanSchema()),
                        entry("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                        entry("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000)),
                        entry("invertedMask", booleanSchema()),
                        entry("colorComposition", enumSchema(COLOR_COMPOSITIONS)),
                        entry("multiplyColor", colorSchema),
                        entry("screenColor", colorSchema),
                        entry(McpLabelStyleSupport.FIELD_LABEL_COLOR, McpLabelStyleSupport.labelColorInputSchema()),
                        entry(
                                McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                McpLabelStyleSupport.labelTextColorInputSchema())),
                List.of());
        final Map<String, Object> target = object(
                properties(entry("kind", enumSchema(KINDS)), entry("objectId", id()), entry("properties", propsPatch)),
                List.of("kind", "objectId", "properties"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("targets", nonEmptyBoundedArray(target, MAX_TARGETS))),
                List.of("targets"));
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
                entry("name", McpSourcePropertiesDomain.WRITE),
                entry("title", "Batch write object properties"),
                entry(
                        "description",
                        "Updates name, id (ArtMesh, Deformer, Part), visibility, lock, culling, opacity, drawOrder, "
                                + "invertedMask, colorComposition, multiplyColor, screenColor, native labelColor "
                                + "(ParameterGroup, Part, Deformer, ArtMesh), or optional palette labelTextColor on up "
                                + "to 64 objects in one batch."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }
}
