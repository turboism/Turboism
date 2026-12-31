package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stateless MCP tools for reading paginated mesh topology snapshots, applying point/edge edits,
 * and executing rig-preserving advanced local topology edits inside a single native Undo
 * transaction via {@link AuthoringTransactionService}.
 */

/** Tool schemas backing {@link McpMeshEditDomain}. */
public final class McpMeshEditSchemas {

    private McpMeshEditSchemas() {}

    private static Map<String, Object> stateTokenSchema() {
        final var p = new LinkedHashMap<String, Object>();
        for (final String k : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding")) {
            p.put(k, Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        }
        for (final String k : List.of("historyGeneration", "historyRevision")) {
            p.put(k, Map.of("type", "integer", "minimum", 0));
        }
        p.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        p.put("geometryHash", Map.of("type", "string", "minLength", 1, "maxLength", 128));
        return Map.of(
                "type",
                "object",
                "properties",
                Collections.unmodifiableMap(p),
                "required",
                List.of("artMeshId", "geometryHash"),
                "additionalProperties",
                false);
    }

    private static Map<String, Object> convexityReportSchema() {
        final var violationProps = new LinkedHashMap<String, Object>();
        violationProps.put("shapeKind", Map.of("type", "string", "minLength", 1, "maxLength", 64));
        violationProps.put("formGuid", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        violationProps.put("morphParameterGuid", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        violationProps.put("morphKeyValue", Map.of("type", "number"));
        violationProps.put("triangleIndex", Map.of("type", "integer", "minimum", 0));
        violationProps.put("signedArea", Map.of("type", "number"));
        violationProps.put("reason", Map.of("type", "string", "minLength", 1, "maxLength", 256));
        final var violationItem = Map.of(
                "type",
                "object",
                "properties",
                Collections.unmodifiableMap(violationProps),
                "required",
                List.of("shapeKind", "triangleIndex", "signedArea", "reason"),
                "additionalProperties",
                false);
        return object(Map.of(
                "valid", Map.of("type", "boolean"),
                "checkedShapes", Map.of("type", "integer", "minimum", 0),
                "violationCount", Map.of("type", "integer", "minimum", 0),
                "violations", Map.of("type", "array", "items", violationItem)));
    }

    private static Map<String, Object> glueMigrationItemSchema() {
        return object(Map.of(
                "glueId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "bindingCount", Map.of("type", "integer", "minimum", 0),
                "remappedCount", Map.of("type", "integer", "minimum", 0),
                "interpolatedCount", Map.of("type", "integer", "minimum", 0),
                "droppedCount", Map.of("type", "integer", "minimum", 0),
                "lostSeamVertices", Map.of("type", "integer", "minimum", 0)));
    }

    static Map<String, Object> snapshotDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("section", Map.of("enum", SNAPSHOT_SECTIONS));
        props.put("offset", Map.of("type", "integer", "minimum", 0));
        props.put("limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_PAGE_LIMIT));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var pointItem = object(Map.of(
                "id", Map.of("type", "integer"),
                "x", Map.of("type", "number"),
                "y", Map.of("type", "number")));
        final var edgeItem = object(Map.of(
                "startPointId", Map.of("type", "integer"),
                "endPointId", Map.of("type", "integer"),
                "kind", Map.of("type", "string", "minLength", 1, "maxLength", 32)));
        final var vertexPageItem = object(Map.of(
                "id", Map.of("type", "integer", "minimum", 0),
                "x", Map.of("type", "number"),
                "y", Map.of("type", "number"),
                "u", Map.of("type", "number"),
                "v", Map.of("type", "number")));
        final var trianglePageItem = object(Map.of(
                "index", Map.of("type", "integer", "minimum", 0),
                "a", Map.of("type", "integer", "minimum", 0),
                "b", Map.of("type", "integer", "minimum", 0),
                "c", Map.of("type", "integer", "minimum", 0)));
        final var outlinePageItem = object(Map.of(
                "startPointId", Map.of("type", "integer", "minimum", 0),
                "endPointId", Map.of("type", "integer", "minimum", 0)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("available", Map.of("type", "boolean"));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("points", Map.of("type", "array", "items", pointItem));
        okFields.put("edges", Map.of("type", "array", "items", edgeItem));
        okFields.put("state", stateTokenSchema());

        final var pagedFields = new LinkedHashMap<String, Object>();
        pagedFields.put("ok", Map.of("const", true));
        pagedFields.put("available", Map.of("type", "boolean"));
        pagedFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        pagedFields.put("section", Map.of("enum", SNAPSHOT_SECTIONS));
        pagedFields.put(
                "items",
                Map.of(
                        "type",
                        "array",
                        "items",
                        Map.of("oneOf", List.of(vertexPageItem, trianglePageItem, outlinePageItem))));
        pagedFields.put("offset", Map.of("type", "integer", "minimum", 0));
        pagedFields.put("limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_PAGE_LIMIT));
        pagedFields.put("totalCount", Map.of("type", "integer", "minimum", 0));
        pagedFields.put("nextOffset", Map.of("type", List.of("integer", "null")));
        pagedFields.put("state", stateTokenSchema());

        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of("ok", "available", "points", "edges"),
                                "additionalProperties",
                                false),
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                pagedFields,
                                "required",
                                List.of(
                                        "ok",
                                        "available",
                                        "artMeshId",
                                        "section",
                                        "items",
                                        "offset",
                                        "limit",
                                        "totalCount",
                                        "nextOffset",
                                        "state"),
                                "additionalProperties",
                                false),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                EDIT_SNAPSHOT,
                "title",
                "Read ArtMesh or active mesh-edit topology snapshot",
                "description",
                "Returns point/edge topology or paginated vertices/triangles/outline sections with an optimistic concurrency state token for an explicit artMeshId, or reads the active MeshEditService session when artMeshId is omitted.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> editDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("operation", Map.of("enum", OPERATIONS));
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("points", Map.of("type", "array"));
        props.put("edges", Map.of("type", "array"));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("operation"), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("operation", Map.of("enum", OPERATIONS));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("accepted", Map.of("type", "boolean"));
        okFields.put("rejected", Map.of("type", "array", "items", Map.of("type", "string", "maxLength", 256)));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        final var errFields = new LinkedHashMap<String, Object>();
        errFields.put("ok", Map.of("const", false));
        errFields.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("rejected", Map.of("type", "array", "items", Map.of("type", "string", "maxLength", 256)));
        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of("ok", "operation", "accepted", "rejected"),
                                "additionalProperties",
                                false),
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                errFields,
                                "required",
                                List.of("ok", "error"),
                                "additionalProperties",
                                false)));
        return Map.of(
                "name",
                EDIT_POINTS_EDGES,
                "title",
                "Apply point and edge mesh edits",
                "description",
                "Applies add_points, move_points, delete_points, add_edges, or delete_edges to an explicit artMeshId (stateless, undoable) or to the active MeshEditService session when artMeshId is omitted.",
                "inputSchema",
                input,
                "outputSchema",
                output,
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

    static Map<String, Object> topologyEditDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("operation", Map.of("enum", TOPOLOGY_OPERATIONS));
        props.put("expectedState", stateTokenSchema());
        props.put("dryRun", Map.of("type", "boolean"));
        props.put("validationMode", Map.of("enum", VALIDATION_MODES));
        props.put("glueMigrationPolicy", Map.of("enum", GLUE_MIGRATION_POLICIES));
        props.put("polyline", Map.of("type", "array"));
        props.put("edges", Map.of("type", "array"));
        props.put("triangles", Map.of("type", "array", "items", Map.of("type", "integer", "minimum", 0)));
        props.put("vertices", Map.of("type", "array", "items", Map.of("type", "integer", "minimum", 0)));
        props.put("targetPosition", object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number"))));
        props.put("targetVertexId", Map.of("type", "integer", "minimum", 0));
        props.put("startVertexId", Map.of("type", "integer", "minimum", 0));
        props.put("endVertexId", Map.of("type", "integer", "minimum", 0));
        props.put("fillMode", Map.of("enum", DELETE_FILL_MODES));

        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "operation"),
                "additionalProperties",
                false);

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("operation", Map.of("enum", TOPOLOGY_OPERATIONS));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("dryRun", Map.of("type", "boolean"));
        okFields.put("applied", Map.of("type", "boolean"));
        okFields.put("state", stateTokenSchema());
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("addedVertices", Map.of("type", "integer", "minimum", 0));
        okFields.put("removedVertices", Map.of("type", "integer", "minimum", 0));
        okFields.put("addedTriangles", Map.of("type", "integer", "minimum", 0));
        okFields.put("removedTriangles", Map.of("type", "integer", "minimum", 0));
        okFields.put(
                "provenanceSummary",
                Map.of(
                        "type",
                        "object",
                        "properties",
                        Map.of(
                                "original",
                                Map.of("type", "integer", "minimum", 0),
                                "edgeLerp",
                                Map.of("type", "integer", "minimum", 0),
                                "barycentric",
                                Map.of("type", "integer", "minimum", 0),
                                "mergedCluster",
                                Map.of("type", "integer", "minimum", 0)),
                        "required",
                        List.of("original", "edgeLerp", "barycentric", "mergedCluster"),
                        "additionalProperties",
                        false));
        okFields.put("ordinaryKeyformsUpdated", Map.of("type", "integer", "minimum", 0));
        okFields.put("morphKeyformsUpdated", Map.of("type", "integer", "minimum", 0));
        okFields.put("gluesUpdated", Map.of("type", "integer", "minimum", 0));
        okFields.put("convexity", convexityReportSchema());
        okFields.put("glueMigrations", Map.of("type", "array", "items", glueMigrationItemSchema()));
        okFields.put("warnings", Map.of("type", "array", "items", Map.of("type", "string")));
        okFields.put("transactionOutcome", Map.of("type", "string", "minLength", 1, "maxLength", 64));

        final var errFields = new LinkedHashMap<String, Object>();
        errFields.put("ok", Map.of("const", false));
        errFields.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("message", Map.of("type", "string", "maxLength", 2048));
        errFields.put("convexity", convexityReportSchema());
        errFields.put("warnings", Map.of("type", "array", "items", Map.of("type", "string")));

        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of(
                                        "ok",
                                        "operation",
                                        "artMeshId",
                                        "dryRun",
                                        "applied",
                                        "state",
                                        "vertexCount",
                                        "triangleCount",
                                        "convexity",
                                        "transactionOutcome"),
                                "additionalProperties",
                                false),
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                errFields,
                                "required",
                                List.of("ok", "error", "message"),
                                "additionalProperties",
                                false)));

        return Map.of(
                "name",
                TOPOLOGY_EDIT,
                "title",
                "Apply rig-preserving local mesh topology edit",
                "description",
                "Applies knife, subdivide, merge, connect, delete_with_fill, or local_retriangulate to an ArtMesh while validating triangle convexity across rest pose, ordinary keyforms, and morph keyforms, migrating Glue vertex bindings, and committing atomically in one Undo transaction (or previewing via executeDryRun when dryRun is true).",
                "inputSchema",
                input,
                "outputSchema",
                output,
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
}
