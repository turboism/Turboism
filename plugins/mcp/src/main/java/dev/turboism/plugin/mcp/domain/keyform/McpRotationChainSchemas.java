package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for {@link McpRotationChainDomain} MCP tools. */
final class McpRotationChainSchemas {

    private McpRotationChainSchemas() {}

    static Map<String, Object> solvePreviewDefinition() {
        final Map<String, Object> input = buildInputSchema(false);
        return Map.of(
                "name",
                McpRotationChainDomain.SOLVE_PREVIEW,
                "title",
                "Preview 2D Rotation Chain IK/FK Pose",
                "description",
                "Solves a 1-bone or 2-bone analytical 2D IK pose or an arbitrary-length parent-first FK chain pose "
                        + "(WORLD, PARENT, or LOCAL) inside a zero-Undo-pollution dry-run transaction. "
                        + "Validates chain topology, parent-child continuity, cycle freedom, lock state, and optional "
                        + "McpAuthoringSnapshotStore CAS snapshotIds before evaluating.",
                "inputSchema",
                input,
                "outputSchema",
                buildOutputSchema(),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> applyPoseDefinition() {
        final Map<String, Object> input = buildInputSchema(true);
        return Map.of(
                "name",
                McpRotationChainDomain.APPLY_POSE,
                "title",
                "Apply 2D Rotation Chain IK/FK Pose",
                "description",
                "Solves and atomically commits a 1-bone or 2-bone analytical 2D IK pose or a parent-first FK chain "
                        + "pose (WORLD, PARENT, or LOCAL) in a single native Undo group (or joins an active outer "
                        + "transaction / McpDraftDomain preview or publish). Validates chain topology, locks, "
                        + "defaultKeyformLocked, and optional McpAuthoringSnapshotStore CAS snapshotIds before writing.",
                "inputSchema",
                input,
                "outputSchema",
                buildOutputSchema(),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> buildInputSchema(final boolean writeMode) {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("documentId", text(4096));
        props.put("modelId", text(4096));
        props.put("mode", Map.of("type", "string", "enum", List.of("ik", "fk")));
        props.put("chainDeformerIds", Map.of("type", "array", "minItems", 1, "maxItems", 64, "items", text(4096)));
        props.put("snapshotIds", Map.of("type", "array", "minItems", 0, "maxItems", 64, "items", text(128)));
        props.put("allowHistoryAdvance", Map.of("type", "boolean"));
        props.put("writeTarget", Map.of("type", "string", "enum", List.of("CURRENT_POSE", "ORDINARY_KEYFORM")));
        props.put(
                "keyformCoordinates",
                Map.of(
                        "type",
                        "array",
                        "maxItems",
                        16,
                        "items",
                        object(Map.of("parameterGuid", text(4096), "value", Map.of("type", "number")))));

        // IK parameters
        props.put("targetCanvas", pointSchema());
        props.put("effectorDeformerId", text(4096));
        props.put("effectorLocalOffset", pointSchema());
        props.put("bendPositive", Map.of("type", "boolean"));
        props.put("softness", Map.of("type", "number", "minimum", 0.0));
        props.put("stretch", Map.of("type", "boolean"));
        props.put("compress", Map.of("type", "boolean"));
        props.put("mix", Map.of("type", "number", "minimum", 0.0, "maximum", 1.0));

        // FK parameters
        props.put(
                "targets",
                Map.of(
                        "type",
                        "array",
                        "minItems",
                        1,
                        "maxItems",
                        64,
                        "items",
                        object(Map.of(
                                "deformerId",
                                text(4096),
                                "space",
                                Map.of("type", "string", "enum", List.of("WORLD", "PARENT", "LOCAL")),
                                "angleDegrees",
                                Map.of("type", "number")))));

        if (writeMode) {
            props.put("operationId", text(128));
            props.put("transactionLabel", text(256));
        }

        final Map<String, Object> schema = new LinkedHashMap<>(object(props));
        schema.put("required", List.of("documentId", "modelId", "mode", "chainDeformerIds"));
        return Map.copyOf(schema);
    }

    private static Map<String, Object> pointSchema() {
        return object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
    }

    private static Map<String, Object> buildOutputSchema() {
        final Map<String, Object> issueSchema = object(Map.of(
                "code",
                text(64),
                "deformerId",
                Map.of("type", List.of("string", "null")),
                "relatedDeformerId",
                Map.of("type", List.of("string", "null")),
                "detail",
                text(1024)));

        final Map<String, Object> validationSchema = object(Map.of(
                "valid",
                Map.of("type", "boolean"),
                "orderedChain",
                Map.of("type", "array", "items", text(4096)),
                "issues",
                Map.of("type", "array", "items", issueSchema)));

        final Map<String, Object> formSchema = object(Map.of(
                "angle",
                Map.of("type", "number"),
                "originX",
                Map.of("type", "number"),
                "originY",
                Map.of("type", "number"),
                "scale",
                Map.of("type", "number"),
                "reflectedX",
                Map.of("type", "boolean"),
                "reflectedY",
                Map.of("type", "boolean")));

        final Map<String, Object> nodeSchema = object(Map.of(
                "deformerId",
                text(4096),
                "previousAngleDegrees",
                Map.of("type", "number"),
                "solvedAngleDegrees",
                Map.of("type", "number"),
                "previousScale",
                Map.of("type", "number"),
                "solvedScale",
                Map.of("type", "number"),
                "solvedForm",
                formSchema,
                "worldPivot",
                pointSchema(),
                "worldAngleDegrees",
                Map.of("type", "number")));

        final Map<String, Object> successProps = new LinkedHashMap<>();
        successProps.put("ok", Map.of("const", true));
        successProps.put("applied", Map.of("type", "boolean"));
        successProps.put("status", text(64));
        successProps.put("mode", text(16));
        successProps.put("validation", validationSchema);
        successProps.put("nodes", Map.of("type", "array", "items", nodeSchema));
        successProps.put("solvedEffectorCanvas", Map.of("oneOf", List.of(pointSchema(), Map.of("type", "null"))));
        successProps.put("effectorResidualPx", Map.of("type", "number"));
        successProps.put("clamped", Map.of("type", "boolean"));
        successProps.put("stretched", Map.of("type", "boolean"));
        successProps.put("compressed", Map.of("type", "boolean"));
        successProps.put("degenerate", Map.of("type", "boolean"));
        successProps.put("resolvedBendPositive", Map.of("type", List.of("boolean", "null")));
        successProps.put("detail", text(1024));

        final Map<String, Object> errorProps = new LinkedHashMap<>();
        errorProps.put("ok", Map.of("const", false));
        errorProps.put("applied", Map.of("const", false));
        errorProps.put("error", object(Map.of("code", text(128), "message", text(1024))));
        errorProps.put("validation", validationSchema);
        final Map<String, Object> error = new LinkedHashMap<>(object(errorProps));
        error.put("required", List.of("ok", "error"));

        return Map.of("oneOf", List.of(object(successProps), Map.copyOf(error)));
    }
}
