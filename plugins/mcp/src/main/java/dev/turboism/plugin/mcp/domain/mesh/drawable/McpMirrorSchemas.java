package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Schemas for stateless Warp Deformer, Object Mirror Relation, and ArtMesh mirror tools. */
public final class McpMirrorSchemas {
    private static final int MAX_RULES = 256;
    private static final int MAX_VERTICES = 65536;
    private static final List<String> WARP_DIRECTIONS =
            Arrays.stream(WarpMirrorDirection.values()).map(Enum::name).toList();
    private static final List<String> OBJECT_KINDS =
            Arrays.stream(MirrorObjectKind.values()).map(Enum::name).toList();
    private static final List<String> AXIS_MODES =
            Arrays.stream(MirrorAxisMode.values()).map(Enum::name).toList();
    private static final List<String> PARAM_MODES =
            Arrays.stream(MirrorParameterMode.values()).map(Enum::name).toList();
    private static final List<String> DEFAULT_PARAM_POLICIES =
            Arrays.stream(MirrorDefaultParamPolicy.values()).map(Enum::name).toList();
    private static final List<String> SYNC_DIRECTIONS =
            Arrays.stream(MirrorDirection.values()).map(Enum::name).toList();

    private McpMirrorSchemas() {}

    static Map<String, Object> warpDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("deformerId", id()),
                        entry("direction", enumSchema(WARP_DIRECTIONS)),
                        entry("preserveDescendants", booleanSchema())),
                List.of("deformerId", "direction"));
        final Map<String, Object> blockerOut = object(
                properties(entry("code", stringSchema()), entry("reason", stringSchema())), List.of("code", "reason"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("outcome", stringSchema()),
                        entry("changedPointCount", nonNegativeInteger()),
                        entry("compensatedDescendantCount", nonNegativeInteger()),
                        entry("blockers", array(blockerOut)),
                        entry("state", stateSchema())),
                List.of("ok"));
        return linked(
                entry("name", McpMirrorDomain.WARP),
                entry("title", "Mirror Warp Deformer"),
                entry(
                        "description",
                        "Mirrors one whole Warp Deformer's current keyform across its control-point bounding-box "
                                + "center axis in one native Undo entry. Set preserveDescendants:true to compensate "
                                + "descendants atomically or reject without writing if compensation cannot be proven."),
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

    static Map<String, Object> inspectDefinition() {
        final Map<String, Object> targetIn = targetInputSchema();
        final Map<String, Object> axisIn = axisInputSchema();
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry(
                                "operation",
                                enumSchema(List.of(
                                        McpMirrorDomain.OP_RESOLVE_TARGET,
                                        McpMirrorDomain.OP_LIST_MODEL_PARAMETERS,
                                        McpMirrorDomain.OP_INSPECT_BOUND_PARAMETERS,
                                        McpMirrorDomain.OP_VALIDATE_TOPOLOGY))),
                        entry("kind", enumSchema(OBJECT_KINDS)),
                        entry("objectIdOrGuid", id()),
                        entry("objectGuid", id()),
                        entry("left", targetIn),
                        entry("right", targetIn),
                        entry("axis", axisIn)),
                List.of("operation"));
        final Map<String, Object> output = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", booleanSchema()),
                                entry("error", stringSchema()),
                                entry("message", stringSchema()),
                                entry("operation", stringSchema()),
                                entry("found", booleanSchema()),
                                entry("target", nullable(targetOutputSchema())),
                                entry("parameters", array(boundParameterOutputSchema())),
                                entry("compatible", booleanSchema()),
                                entry("summary", stringSchema()),
                                entry("details", stringSchema()),
                                entry("leftVertexCount", nonNegativeInteger()),
                                entry("rightVertexCount", nonNegativeInteger()),
                                entry("leftEdgeCount", nonNegativeInteger()),
                                entry("rightEdgeCount", nonNegativeInteger()),
                                entry("leftTriangleCount", nonNegativeInteger()),
                                entry("rightTriangleCount", nonNegativeInteger()),
                                entry("unmatchedVertexCount", nonNegativeInteger()),
                                entry("unmatchedEdgeCount", nonNegativeInteger()),
                                entry("vertexMapAtoB", array(nonNegativeInteger())),
                                entry("state", Map.of("type", "object", "additionalProperties", true)))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        return linked(
                entry("name", McpMirrorDomain.INSPECT),
                entry("title", "Inspect mirror targets, parameters, and topology"),
                entry(
                        "description",
                        "Stateless mirror inspection backed by ObjectMirrorRelationService: resolve_target, "
                                + "list_model_parameters, inspect_bound_parameters, or validate_topology across two "
                                + "objects and a reflection axis."),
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
        final Map<String, Object> axisIn = axisInputSchema();
        final Map<String, Object> ruleIn = parameterRuleSchema();
        final Map<String, Object> channelsIn = channelsSchema();
        final Map<String, Object> relationIn = object(
                properties(
                        entry("relationId", id()),
                        entry("displayName", id()),
                        entry("kind", enumSchema(OBJECT_KINDS)),
                        entry("leftGuid", id()),
                        entry("rightGuid", id()),
                        entry("leftId", stringSchema()),
                        entry("rightId", stringSchema()),
                        entry("parentPartId", nullableString()),
                        entry("axis", axisIn),
                        entry("vertexMapAtoB", boundedArray(nonNegativeInteger(), MAX_VERTICES)),
                        entry("parameterRules", boundedArray(ruleIn, MAX_RULES)),
                        entry("defaultParamPolicy", enumSchema(DEFAULT_PARAM_POLICIES)),
                        entry("defaultInvertNewParams", booleanSchema()),
                        entry("channels", channelsIn)),
                List.of("relationId", "displayName", "kind", "leftGuid", "rightGuid"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry(
                                "operation",
                                enumSchema(
                                        List.of(McpMirrorDomain.OP_DUPLICATE_MIRRORED, McpMirrorDomain.OP_SYNC_NOW))),
                        entry("kind", enumSchema(OBJECT_KINDS)),
                        entry("sourceGuid", id()),
                        entry("mirroredName", id()),
                        entry("targetPartId", nullableString()),
                        entry("axis", axisIn),
                        entry("parameterRules", boundedArray(ruleIn, MAX_RULES)),
                        entry("channels", channelsIn),
                        entry("relation", relationIn),
                        entry("direction", enumSchema(SYNC_DIRECTIONS))),
                List.of("operation"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("operation", stringSchema()),
                        entry("createdGuid", stringSchema()),
                        entry("createdId", stringSchema()),
                        entry("createdName", stringSchema()),
                        entry("resolvedParameterRules", array(parameterRuleSchema())),
                        entry("vertexMapAtoB", array(nonNegativeInteger())),
                        entry("syncedKeyforms", nonNegativeInteger()),
                        entry("updatedRules", array(parameterRuleSchema())),
                        entry("state", stateSchema())),
                List.of("ok"));
        return linked(
                entry("name", McpMirrorDomain.APPLY),
                entry("title", "Duplicate mirrored object or run one-shot mirror sync"),
                entry(
                        "description",
                        "Stateless native-Undo mirror authoring backed by ObjectMirrorRelationService: "
                                + "duplicate_mirrored creates a mirrored counterpart with mapped parameters, and "
                                + "sync_now performs a one-shot full synchronization in the requested direction."),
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

    private static Map<String, Object> stateSchema() {
        return object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", id()),
                        entry("historyManagerBinding", id())),
                List.of(
                        "documentId",
                        "modelId",
                        "historyGeneration",
                        "historyRevision",
                        "historyDocumentBinding",
                        "historyManagerBinding"));
    }

    static Map<String, Object> artMeshReadDefinition() {
        final Map<String, Object> input = object(properties(), List.of());
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("enabled", booleanSchema()),
                        entry("nativeMirrorActive", booleanSchema())),
                List.of("ok"));
        return linked(
                entry("name", McpMirrorDomain.ART_MESH_READ),
                entry("title", "Read ArtMesh mirror mode state"),
                entry(
                        "description",
                        "Reads whether independent ArtMesh vertex mirroring is enabled and whether the native mirror "
                                + "hook is active."),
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

    static Map<String, Object> artMeshControlDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(
                                "operation",
                                enumSchema(List.of(McpMirrorDomain.OP_SET_ENABLED, McpMirrorDomain.OP_RESET_AXIS))),
                        entry("enabled", booleanSchema())),
                List.of("operation"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("operation", stringSchema()),
                        entry("enabled", booleanSchema()),
                        entry("nativeMirrorActive", booleanSchema())),
                List.of("ok"));
        return linked(
                entry("name", McpMirrorDomain.ART_MESH_CONTROL),
                entry("title", "Control ArtMesh mirror mode"),
                entry(
                        "description",
                        "Toggles independent ArtMesh vertex mirroring (set_enabled) or resets mirror axes to the "
                                + "selected meshes' center (reset_axis). Editor mode control outside Undo."),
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

    private static Map<String, Object> targetInputSchema() {
        return object(
                properties(
                        entry("kind", enumSchema(OBJECT_KINDS)),
                        entry("objectGuid", id()),
                        entry("objectId", stringSchema()),
                        entry("displayName", stringSchema())),
                List.of("kind", "objectGuid"));
    }

    private static Map<String, Object> targetOutputSchema() {
        return object(
                properties(
                        entry("kind", enumSchema(OBJECT_KINDS)),
                        entry("objectGuid", stringSchema()),
                        entry("objectId", stringSchema()),
                        entry("displayName", stringSchema())),
                List.of("kind", "objectGuid", "objectId", "displayName"));
    }

    private static Map<String, Object> axisInputSchema() {
        return object(
                properties(
                        entry("mode", enumSchema(AXIS_MODES)),
                        entry("pivotX", numberSchema()),
                        entry("pivotY", numberSchema()),
                        entry("angleRadians", numberSchema()),
                        entry("mirrorPosition", booleanSchema())),
                List.of("mode"));
    }

    private static Map<String, Object> parameterRuleSchema() {
        return object(
                properties(
                        entry("sourceParameterId", id()),
                        entry("targetParameterId", stringSchema()),
                        entry("mode", enumSchema(PARAM_MODES)),
                        entry("invertValues", booleanSchema()),
                        entry("newParameterName", stringSchema()),
                        entry("newMinValue", numberSchema()),
                        entry("newDefaultValue", numberSchema()),
                        entry("newMaxValue", numberSchema()),
                        entry("blendShape", booleanSchema())),
                List.of("sourceParameterId", "mode"));
    }

    private static Map<String, Object> channelsSchema() {
        return object(
                properties(
                        entry("geometry", booleanSchema()),
                        entry("opacity", booleanSchema()),
                        entry("drawOrder", booleanSchema()),
                        entry("blendShapes", booleanSchema())),
                List.of());
    }

    private static Map<String, Object> boundParameterOutputSchema() {
        return object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("parameterGuid", stringSchema()),
                        entry("name", stringSchema()),
                        entry("minValue", numberSchema()),
                        entry("defaultValue", numberSchema()),
                        entry("maxValue", numberSchema()),
                        entry("blendShape", booleanSchema()),
                        entry("keyValues", array(numberSchema()))),
                List.of(
                        "parameterId",
                        "parameterGuid",
                        "name",
                        "minValue",
                        "defaultValue",
                        "maxValue",
                        "blendShape",
                        "keyValues"));
    }
}
