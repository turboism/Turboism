package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Closed ordinary-write union; never accepts arbitrary SDK method/property names. */
final class McpKeyformWriteSchemas {
    static Map<String, Object> definition(String name, boolean query) {
        return Map.of(
                "name",
                name,
                "title",
                query ? "Read retained keyform operation result" : "Write ordinary stored keyforms",
                "description",
                query
                        ? "Read a historical operation result in the current MCP session without touching the model. Missing result means unknown, not unchanged. Retention lasts until server stops, at most 256 admitted operations; no eviction/replay."
                        : "Edit independent non-default ordinary ArtMesh/Warp/Rotation forms using issued session snapshots. All targets are preflighted against complete stored state and parent identities before one SDK transaction. ArtMesh edits accept positions, integer drawOrder (0..1000), and/or absolute ordinary opacity (0..1, requires observed stored opacity and independent native admission); omitted fields retain expected snapshot values. Combined batches preserve omitted fields; opacity batches include all retained target vertices in the point budget. Max 8 objects/64 forms/16384 points/768KiB. Reuse the same operationId and exact request to retrieve an admitted result; conflicting reuse is rejected. Query keyforms.result after timeout; do not blindly retry. No default/shared/Morph/topology writes, parameter movement, file saving or UI selection. Reread snapshots after commit. This tool owns its transaction and cannot nest in transaction.execute.",
                "inputSchema",
                query ? object(Map.of("operationId", text(128))) : input(),
                "outputSchema",
                output(),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        query,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> input() {
        var coordinates = nonEmptyBoundedArray(
                object(Map.of("parameterGuid", text(4096), "value", Map.of("type", "number"))), 64);
        var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        var pointOverride = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "x",
                Map.of("type", "number"),
                "y",
                Map.of("type", "number")));
        var pointDelta = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "dx",
                Map.of("type", "number"),
                "dy",
                Map.of("type", "number")));
        var overridesArray = nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS);
        var deltasArray = nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS);
        var rotationProps = new LinkedHashMap<String, Object>();
        rotationProps.put("angle", Map.of("type", "number"));
        rotationProps.put("angleDelta", Map.of("type", "number"));
        rotationProps.put("originX", Map.of("type", "number"));
        rotationProps.put("originDx", Map.of("type", "number"));
        rotationProps.put("originY", Map.of("type", "number"));
        rotationProps.put("originDy", Map.of("type", "number"));
        rotationProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
        rotationProps.put("scaleDelta", Map.of("type", "number"));
        rotationProps.put("reflectedX", Map.of("type", "boolean"));
        rotationProps.put("reflectedY", Map.of("type", "boolean"));
        var rotationObj = new LinkedHashMap<>(object(rotationProps));
        rotationObj.put("required", List.of());
        var rotation = Collections.unmodifiableMap(rotationObj);
        var targets = new ArrayList<Object>();
        for (String kind : List.of("art_mesh", "warp_deformer", "rotation_deformer")) {
            Map<String, Object> edit;
            if (kind.equals("rotation_deformer")) {
                edit = object(Map.of("formGuid", text(4096), "coordinates", coordinates, "form", rotation));
            } else if (kind.equals("warp_deformer")) {
                var full = object(Map.of(
                        "formGuid",
                        text(4096),
                        "coordinates",
                        coordinates,
                        "controlPoints",
                        nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS)));
                var deltasOnly = object(
                        Map.of("formGuid", text(4096), "coordinates", coordinates, "controlPointDeltas", deltasArray));
                var overridesOnly = object(Map.of(
                        "formGuid", text(4096), "coordinates", coordinates, "controlPointOverrides", overridesArray));
                var bothPartial = object(Map.of(
                        "formGuid",
                        text(4096),
                        "coordinates",
                        coordinates,
                        "controlPointOverrides",
                        overridesArray,
                        "controlPointDeltas",
                        deltasArray));
                edit = Map.of("oneOf", List.of(full, deltasOnly, overridesOnly, bothPartial));
            } else {
                var editProps = new LinkedHashMap<String, Object>();
                editProps.put("formGuid", text(4096));
                editProps.put("coordinates", coordinates);
                editProps.put("positions", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
                editProps.put("positionOverrides", overridesArray);
                editProps.put("positionDeltas", deltasArray);
                editProps.put("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000));
                editProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
                var meshEdit = new LinkedHashMap<>(object(editProps));
                meshEdit.put("required", List.of("formGuid", "coordinates"));
                edit = Collections.unmodifiableMap(meshEdit);
            }
            targets.add(object(Map.of(
                    "kind",
                    Map.of("const", kind),
                    "objectId",
                    text(4096),
                    "snapshotId",
                    text(128),
                    "edits",
                    nonEmptyBoundedArray(edit, McpKeyformWritePlan.MAX_EDITS))));
        }
        var rootProps = new LinkedHashMap<String, Object>();
        rootProps.put("documentId", text(4096));
        rootProps.put("modelId", text(4096));
        rootProps.put("operationId", text(128));
        rootProps.put("allowHistoryAdvance", Map.of("type", "boolean"));
        rootProps.put("targets", nonEmptyBoundedArray(Map.of("oneOf", targets), McpKeyformWriteDomain.MAX_TARGETS));
        var root = new LinkedHashMap<>(object(rootProps));
        root.put("required", List.of("documentId", "modelId", "operationId", "targets"));
        return Collections.unmodifiableMap(root);
    }

    static Map<String, Object> manageDefinition() {
        var coordinates = nonEmptyBoundedArray(
                object(Map.of("parameterGuid", text(4096), "value", Map.of("type", "number"))), 64);
        var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        var pointOverride = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "x",
                Map.of("type", "number"),
                "y",
                Map.of("type", "number")));
        var pointDelta = object(Map.of(
                "index",
                Map.of("type", "integer", "minimum", 0, "maximum", McpKeyformWritePlan.MAX_POINTS - 1),
                "dx",
                Map.of("type", "number"),
                "dy",
                Map.of("type", "number")));
        var opProps = new LinkedHashMap<String, Object>();
        opProps.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "create_points",
                                "move_point",
                                "delete_points",
                                "adjust_warp",
                                "adjust_mesh",
                                "adjust_rotation")));
        opProps.put("objectKind", Map.of("enum", List.of("art_mesh", "warp_deformer", "rotation_deformer")));
        opProps.put("objectId", text(4096));
        opProps.put("parameterId", text(4096));
        opProps.put("values", nonEmptyBoundedArray(Map.of("type", "number"), 65));
        opProps.put("pointId", text(4096));
        opProps.put("pointIds", nonEmptyBoundedArray(text(4096), 65));
        opProps.put("value", Map.of("type", "number"));
        opProps.put("unbind", Map.of("type", "boolean"));
        opProps.put("coordinates", coordinates);
        opProps.put("controlPoints", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("controlPointOverrides", nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("controlPointDeltas", nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("positions", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("positionOverrides", nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("positionDeltas", nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS));
        opProps.put("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000));
        opProps.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        var rotProps = new LinkedHashMap<String, Object>();
        rotProps.put("angle", Map.of("type", "number"));
        rotProps.put("angleDelta", Map.of("type", "number"));
        rotProps.put("originX", Map.of("type", "number"));
        rotProps.put("originDx", Map.of("type", "number"));
        rotProps.put("originY", Map.of("type", "number"));
        rotProps.put("originDy", Map.of("type", "number"));
        rotProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
        rotProps.put("scaleDelta", Map.of("type", "number"));
        rotProps.put("reflectedX", Map.of("type", "boolean"));
        rotProps.put("reflectedY", Map.of("type", "boolean"));
        var rotSchema = new LinkedHashMap<>(object(rotProps));
        rotSchema.put("required", List.of());
        opProps.put("form", Collections.unmodifiableMap(rotSchema));
        var opSchema = new LinkedHashMap<>(object(opProps));
        opSchema.put("required", List.of("action", "objectKind", "objectId"));
        var input = object(Map.of("operations", nonEmptyBoundedArray(Collections.unmodifiableMap(opSchema), 64)));
        var okOutput =
                object(Map.of("ok", Map.of("const", true), "appliedCount", Map.of("type", "integer", "minimum", 0)));
        var errOutput = object(Map.of("ok", Map.of("const", false), "error", text(128), "message", text(1024)));
        return Map.of(
                "name",
                McpKeyformWriteDomain.MANAGE,
                "title",
                "Create, adjust, or delete single or multiple keyforms",
                "description",
                "Batch create, adjust (with full or partial control-point/vertex deltas and overrides), or delete single or multiple keyforms on ArtMeshes, WarpDeformers, and RotationDeformers in one Undo transaction without requiring pre-issued snapshots.",
                "inputSchema",
                input,
                "outputSchema",
                Map.of("oneOf", List.of(okOutput, errOutput)),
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

    private static Map<String, Object> output() {
        var history = object(Map.of(
                "availability",
                Map.of("type", "string"),
                "generation",
                Map.of("type", "integer"),
                "revision",
                Map.of("type", "integer"),
                "position",
                Map.of("type", "integer"),
                "documentBindingId",
                Map.of("type", "string"),
                "managerBindingId",
                Map.of("type", "string")));
        var receipt = object(Map.of(
                "transactionId",
                Map.of("type", "string"),
                "label",
                Map.of("type", "string"),
                "historyEntryId",
                nullableString(),
                "historyBefore",
                history,
                "historyAfter",
                history));
        var target = object(Map.of(
                "kind",
                Map.of("enum", List.of("art_mesh", "warp_deformer", "rotation_deformer")),
                "objectId",
                Map.of("type", "string"),
                "sourceGuid",
                Map.of("type", "string"),
                "beforeHash",
                Map.of("type", "string"),
                "expectedAfterHash",
                Map.of("type", "string"),
                "readbackVerified",
                Map.of("type", "boolean")));
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ok", Map.of("type", "boolean"));
        fields.put("operationId", Map.of("type", "string"));
        fields.put(
                "outcome",
                Map.of(
                        "enum",
                        List.of(
                                "APPLIED",
                                "NO_CHANGE",
                                "APPLIED_WITH_READBACK_WARNING",
                                "ROLLED_BACK",
                                "NOT_APPLIED",
                                "OUTCOME_UNKNOWN",
                                "RUNNING")));
        fields.put("code", Map.of("type", "string"));
        fields.put("message", Map.of("type", "string"));
        fields.put("transactionOutcome", nullableString());
        fields.put("diagnosticId", nullableString());
        fields.put("receipt", Map.of("oneOf", List.of(receipt, Map.of("type", "null"))));
        fields.put("targets", Map.of("type", "array", "maxItems", McpKeyformWriteDomain.MAX_TARGETS, "items", target));
        return object(fields);
    }
}
