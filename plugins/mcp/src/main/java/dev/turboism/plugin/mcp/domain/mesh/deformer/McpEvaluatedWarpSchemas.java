package dev.turboism.plugin.mcp.domain.mesh.deformer;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for evaluated canvas-space Warp Deformer read and write MCP tools. */
public final class McpEvaluatedWarpSchemas {

    private static final int MAX_PAGE_ROWS = 512;
    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_OPERATION_ID_LENGTH = 128;
    private static final int MAX_WRITE_POINTS = 16_384;

    private McpEvaluatedWarpSchemas() {}

    static Map<String, Object> readDefinition() {
        final var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "objectId", "snapshotId")) {
            fields.put(key, boundedText(MAX_ID_LENGTH));
        }
        fields.put("offset", nonNegativeInteger());
        fields.put("limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_PAGE_ROWS));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                fields,
                "required",
                List.of("documentId", "modelId", "objectId"),
                "additionalProperties",
                false);

        final var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("const", true));
        for (String key : List.of("objectId", "sourceGuid", "snapshotId", "coordinateSpace")) {
            output.put(key, boundedText(MAX_ID_LENGTH));
        }
        output.put("state", stateSchema());
        output.put("rows", Map.of("type", "array", "items", readRowsSchema(), "maxItems", MAX_PAGE_ROWS));
        output.put("offset", nonNegativeInteger());
        output.put("totalRows", nonNegativeInteger());
        output.put("nextOffset", Map.of("type", List.of("integer", "null")));

        return Map.of(
                "name",
                McpEvaluatedWarpDomain.READ,
                "title",
                "Read evaluated Warp canvas coordinates",
                "description",
                "Read evaluated Warp Deformer control points in Cubism canvas (world) space and direct-parent local space at the current pose, together with model canvas dimensions and active keyform metadata. Works on BlendShape-bound deformers and nested deformer hierarchies without walking ancestor authoring snapshots. Issues a session-bound snapshotId for CAS writes via turboism.authoring.warps.evaluated.write.",
                "inputSchema",
                input,
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                object(output),
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of(
                                                "code",
                                                boundedText(MAX_ID_LENGTH),
                                                "message",
                                                boundedText(MAX_ID_LENGTH))))))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> writeDefinition() {
        final var fields = new LinkedHashMap<String, Object>();
        fields.put("documentId", boundedText(MAX_ID_LENGTH));
        fields.put("modelId", boundedText(MAX_ID_LENGTH));
        fields.put("operationId", boundedText(MAX_OPERATION_ID_LENGTH));
        fields.put("objectId", boundedText(MAX_ID_LENGTH));
        fields.put("snapshotId", boundedText(MAX_ID_LENGTH));
        fields.put(
                "canvasControlPoints",
                Map.of("type", "array", "minItems", 4, "maxItems", MAX_WRITE_POINTS, "items", pointSchema()));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                fields,
                "required",
                List.of("documentId", "modelId", "operationId", "objectId", "snapshotId", "canvasControlPoints"),
                "additionalProperties",
                false);

        final var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", boundedText(MAX_OPERATION_ID_LENGTH));
        success.put("outcome", boundedText(MAX_ID_LENGTH));
        success.put("objectId", boundedText(MAX_ID_LENGTH));
        success.put("sourceGuid", boundedText(MAX_ID_LENGTH));
        success.put("currentKeyformGuid", Map.of("type", List.of("string", "null")));
        success.put("appliedPointCount", nonNegativeInteger());
        success.put("readbackVerified", Map.of("type", "boolean"));
        success.put("maxCanvasResidual", Map.of("type", List.of("number", "null")));
        success.put("state", Map.of("oneOf", List.of(stateSchema(), Map.of("type", "null"))));
        success.put("transactionOutcome", Map.of("type", List.of("string", "null")));

        final var failure = new LinkedHashMap<String, Object>();
        failure.put("ok", Map.of("const", false));
        failure.put("operationId", Map.of("type", List.of("string", "null")));
        failure.put("outcome", boundedText(MAX_ID_LENGTH));
        failure.put("error", object(Map.of("code", boundedText(MAX_ID_LENGTH), "message", boundedText(MAX_ID_LENGTH))));

        return Map.of(
                "name",
                McpEvaluatedWarpDomain.WRITE,
                "title",
                "Write Warp controls from canvas coordinates",
                "description",
                "Write canvas-space (world) control points into a Warp Deformer's current active stored keyform in one owned Undo transaction. Requires a snapshotId from turboism.authoring.warps.evaluated.read for full CAS validation. Inverse-maps canvas coordinates into direct-parent local space through Cubism's native parent deformer transform and verifies round-trip accuracy before committing. Supports unlocked default keyforms and BlendShape-bound deformers.",
                "inputSchema",
                input,
                "outputSchema",
                Map.of("oneOf", List.of(object(success), object(failure))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> readRowsSchema() {
        final var rows = new ArrayList<Map<String, Object>>();
        final var canvasFields = new LinkedHashMap<String, Object>();
        for (String key : List.of("widthPixels", "heightPixels", "originXPixels", "originYPixels", "pixelsPerUnit")) {
            canvasFields.put(key, Map.of("type", "number"));
        }
        final var metaFields = new LinkedHashMap<String, Object>();
        metaFields.put("rows", Map.of("type", "integer", "minimum", 1));
        metaFields.put("columns", Map.of("type", "integer", "minimum", 1));
        metaFields.put("quadTransform", Map.of("type", "boolean"));
        metaFields.put("controlPointCount", Map.of("type", "integer", "minimum", 4));
        metaFields.put("parentPartId", Map.of("type", List.of("string", "null")));
        metaFields.put("parentDeformerId", Map.of("type", List.of("string", "null")));
        metaFields.put("currentKeyformGuid", Map.of("type", List.of("string", "null")));
        metaFields.put("currentKeyformStored", Map.of("type", "boolean"));
        metaFields.put("currentKeyformIsDefault", Map.of("type", "boolean"));
        metaFields.put("defaultKeyformLocked", Map.of("type", "boolean"));
        metaFields.put("hasMorphTargets", Map.of("type", "boolean"));
        metaFields.put("canvas", Map.of("oneOf", List.of(object(canvasFields), Map.of("type", "null"))));
        rows.add(row("warp_evaluated_meta", metaFields));

        final var chunkFields = new LinkedHashMap<String, Object>();
        chunkFields.put("startIndex", nonNegativeInteger());
        chunkFields.put("canvasControlPoints", Map.of("type", "array", "items", pointSchema()));
        chunkFields.put("localControlPoints", Map.of("type", "array", "items", pointSchema()));
        rows.add(row("warp_evaluated_chunk", chunkFields));
        return Map.of("oneOf", rows);
    }

    private static Map<String, Object> stateSchema() {
        final var state = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding")) {
            state.put(key, Map.of("type", "string"));
        }
        for (String key : List.of("historyGeneration", "historyRevision")) {
            state.put(key, nonNegativeInteger());
        }
        return object(state);
    }

    private static Map<String, Object> pointSchema() {
        return object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
    }

    private static Map<String, Object> row(final String kind, final Map<String, Object> fields) {
        final var properties = new LinkedHashMap<String, Object>();
        properties.put("kind", Map.of("const", kind));
        properties.putAll(fields);
        return object(properties);
    }

    private static Map<String, Object> boundedText(final int maxLength) {
        return Map.of("type", "string", "minLength", 1, "maxLength", maxLength);
    }
}
