package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

final class McpGeometryValidationSchemas {
    static Map<String, Object> definition() {
        return Map.of(
                "name",
                McpGeometryValidationDomain.VALIDATE,
                "title",
                "Validate scoped stored ArtMesh geometry",
                "description",
                "Read-only geometric diagnostics, not model acceptance. Use an issued meshes.read snapshot and explicit stored referenceFormGuid for form comparisons; source coordinates are never assumed equivalent to stored ones. source-only requires formGuids=[] and referenceFormGuid=null. Only ordinary cell forms not referenced by Morph are comparable; default/shared ordinary forms may be read. Area tolerance uses absolute signed double-area / bounding-box diagonal squared. Aspect is sum(edgeLengthSquared)/(2*sqrt(3)*abs(doubleArea)), equilateral=1. Ratios compare native stored forms of the same object, not evaluated meshes. Positive-area triangle interior overlaps use a bounded AABB sweep and robust separating-axis predicates, including exact binary-float fallback near roundoff. Shared boundaries alone are not findings; disconnected containment and adjacent fold-over are. Pair findings locate triangleIndex/relatedTriangleIndex. Boundary contacts, cross-object intersections and cracks remain omitted. Budget exhaustion marks intersectionCheckComplete/analysisComplete/comparisonComplete false and verdict INCOMPLETE, with tested-pair/sweep/work statistics. Report exact implemented/omitted checks, truncation and skipped comparisons; no findings is scoped to these checks. Optional positions-only proposedEdits reuse ordinary writer preflight without committing, can replace only selected targets and never the explicit reference. Stored source/UV/indices and draw order remain unchanged. Max 32 forms, 200 retained findings, 2M estimated work, 240KiB result. No writes, rendering or automatic repair.",
                "inputSchema",
                input(),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                output(),
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of("code", id(), "message", id())))))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> hostConflictPolygonsDefinition() {
        var inputFields = new LinkedHashMap<String, Object>();
        inputFields.put("documentId", id());
        inputFields.put("modelId", id());
        inputFields.put("includeZeroCounts", Map.of("type", "boolean"));
        var inputSchema = new LinkedHashMap<>(object(inputFields));
        inputSchema.put("required", List.of("documentId", "modelId"));

        var state = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            state.put(key, Map.of("type", "string"));
        state.put("historyGeneration", nonNegativeInteger());
        state.put("historyRevision", nonNegativeInteger());

        var drawableEntry = object(Map.of(
                "drawableId", id(),
                "conflictPolygonCount", nonNegativeInteger()));

        var outputFields = new LinkedHashMap<String, Object>();
        outputFields.put("ok", Map.of("const", true));
        outputFields.put("operation", Map.of("const", "host_conflict_polygons"));
        outputFields.put("state", object(state));
        outputFields.put("hasConflictPolygons", Map.of("type", "boolean"));
        outputFields.put("totalConflictPolygonCount", nonNegativeInteger());
        outputFields.put("drawables", boundedArray(drawableEntry, 16384));

        return Map.of(
                "name",
                McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS,
                "title",
                "Read host conflict-polygon diagnostics",
                "description",
                "Read-only snapshot of Cubism Editor's native ConflictPolygon counts per drawable on Cubism 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03 without mutating the model.",
                "inputSchema",
                inputSchema,
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                object(outputFields),
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of("code", id(), "message", id())))))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> input() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "objectId", "snapshotId")) fields.put(key, id());
        fields.put("includeSource", Map.of("type", "boolean"));
        fields.put("referenceFormGuid", nullableString());
        fields.put("formGuids", boundedArray(id(), 32));
        fields.put("thresholds", thresholds());
        fields.put("maxFindings", Map.of("type", "integer", "minimum", 1, "maximum", 200));
        var required = List.copyOf(fields.keySet());
        var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        var coordinate = object(Map.of("parameterGuid", id(), "value", Map.of("type", "number")));
        fields.put(
                "proposedEdits",
                Map.of(
                        "type",
                        "array",
                        "minItems",
                        1,
                        "maxItems",
                        64,
                        "items",
                        object(Map.of(
                                "formGuid",
                                id(),
                                "coordinates",
                                boundedArray(coordinate, 64),
                                "positions",
                                boundedArray(point, 16384)))));
        var input = new LinkedHashMap<>(object(fields));
        input.put("required", required);
        return input;
    }

    private static Map<String, Object> thresholds() {
        return object(Map.of(
                "minimumAreaRatio",
                Map.of("type", "number", "minimum", 0, "maximum", 1),
                "maximumEdgeStretch",
                Map.of("type", "number", "minimum", 1, "maximum", 1000),
                "minimumEdgeCompression",
                Map.of("type", "number", "exclusiveMinimum", 0, "maximum", 1),
                "maximumTriangleAspectRatio",
                Map.of("type", "number", "minimum", 1, "maximum", 1000)));
    }

    private static Map<String, Object> output() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ok", Map.of("const", true));
        for (String key : List.of("objectId", "snapshotId", "sourceGuid", "coordinateSpace")) fields.put(key, id());
        var state = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            state.put(key, Map.of("type", "string"));
        state.put("historyGeneration", nonNegativeInteger());
        state.put("historyRevision", nonNegativeInteger());
        fields.put("state", object(state));
        fields.put("proposedEditCount", nonNegativeInteger());
        fields.put("includeSource", Map.of("type", "boolean"));
        fields.put("referenceFormGuid", nullableString());
        fields.put("checkedForms", boundedArray(id(), 32));
        fields.put("thresholds", thresholds());
        fields.put("implementedChecks", boundedArray(id(), 32));
        fields.put("notImplementedChecks", boundedArray(id(), 32));
        fields.put("verdict", Map.of("enum", List.of("NO_FINDINGS_FOR_IMPLEMENTED_CHECKS", "FINDINGS", "INCOMPLETE")));
        fields.put("analysisComplete", Map.of("type", "boolean"));
        fields.put("intersectionCheckComplete", Map.of("type", "boolean"));
        fields.put("comparisonComplete", Map.of("type", "boolean"));
        fields.put("findingsTruncated", Map.of("type", "boolean"));
        fields.put("findings", boundedArray(finding(), 200));
        var stats = new LinkedHashMap<String, Object>();
        for (String key : List.of(
                "vertices",
                "trianglesPerGeometry",
                "uniqueEdges",
                "checkedGeometries",
                "findingCount",
                "retainedFindingCount",
                "skippedComparisons",
                "intersectionPairsTested",
                "intersectionSweepVisits",
                "estimatedWork")) stats.put(key, nonNegativeInteger());
        fields.put("statistics", object(stats));
        return object(fields);
    }

    private static Map<String, Object> finding() {
        return object(Map.of(
                "code",
                id(),
                "severity",
                Map.of("enum", List.of("ERROR", "WARNING")),
                "scope",
                Map.of("enum", List.of("source", "stored", "reference", "topology")),
                "formGuid",
                nullableString(),
                "triangleIndex",
                Map.of("type", List.of("integer", "null")),
                "relatedTriangleIndex",
                Map.of("type", List.of("integer", "null")),
                "indices",
                boundedArray(nonNegativeInteger(), 3),
                "observed",
                Map.of("type", List.of("number", "null")),
                "threshold",
                Map.of("type", List.of("number", "null"))));
    }

    private static Map<String, Object> nullableString() {
        return Map.of("type", List.of("string", "null"));
    }
}
