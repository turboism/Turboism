package dev.turboism.plugin.mcp.domain.validation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.geometry.quality.McpUvAlphaCoverage;
import java.util.*;

final class McpGeometryValidationSchemas {
    static Map<String, Object> definition() {
        return Map.of(
                "name",
                McpGeometryValidationDomain.VALIDATE,
                "title",
                "Validate scoped stored ArtMesh geometry",
                "description",
                "Read-only geometric diagnostics, not model acceptance. Use an issued meshes.read snapshot and explicit stored referenceFormGuid for form comparisons; source coordinates are never assumed equivalent to stored ones. source-only requires formGuids=[] and referenceFormGuid=null. Only ordinary cell forms not referenced by Morph are comparable; default/shared ordinary forms may be read. Area tolerance uses absolute signed double-area / bounding-box diagonal squared. Aspect is sum(edgeLengthSquared)/(2*sqrt(3)*abs(doubleArea)), equilateral=1. Ratios compare native stored forms of the same object, not evaluated meshes. Positive-area triangle interior overlaps use a bounded AABB sweep and robust separating-axis predicates, including exact binary-float fallback near roundoff. Shared boundaries alone are not findings; disconnected containment and adjacent fold-over are. Pair findings locate triangleIndex/relatedTriangleIndex. Optional includeTextureCoverage with optional textureCoverageThresholds runs bounded UV alpha coverage rasterization via TexturePixels#uvToPixel on the live-verified source geometry. Boundary contacts, cross-object intersections, atlas packing and cracks remain omitted. Budget exhaustion marks analysisComplete false and verdict INCOMPLETE. Report exact implemented/omitted checks, truncation and skipped comparisons; no findings is scoped to these checks. Optional positions-only proposedEdits reuse ordinary writer preflight without committing, can replace only selected targets and never the explicit reference. Stored source/UV/indices and draw order remain unchanged. Max 32 forms, 200 retained findings, 2M estimated work, 240KiB result. No writes, rendering or automatic repair.",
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
        inputFields.put("includeVertices", Map.of("type", "boolean"));
        inputFields.put("drawableIds", boundedArray(id(), 1024));
        inputFields.put("maxVerticesPerDrawable", Map.of("type", "integer", "minimum", 1, "maximum", 6000));
        inputFields.put("maxTotalVertices", Map.of("type", "integer", "minimum", 1, "maximum", 24000));
        inputFields.put("includeHighlightState", Map.of("type", "boolean"));
        var inputSchema = new LinkedHashMap<>(object(inputFields));
        inputSchema.put("required", List.of("documentId", "modelId"));

        var state = documentStateSchema();
        var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));

        var drawableFields = new LinkedHashMap<String, Object>();
        drawableFields.put("drawableId", id());
        drawableFields.put("conflictPolygonCount", nonNegativeInteger());
        drawableFields.put("vertices", boundedArray(point, 6000));
        drawableFields.put("totalVertexCount", nonNegativeInteger());
        drawableFields.put("verticesTruncated", Map.of("type", "boolean"));
        var drawableEntry = new LinkedHashMap<>(object(drawableFields));
        drawableEntry.put("required", List.of("drawableId", "conflictPolygonCount"));

        var outputFields = new LinkedHashMap<String, Object>();
        outputFields.put("ok", Map.of("const", true));
        outputFields.put("operation", Map.of("const", "host_conflict_polygons"));
        outputFields.put("state", object(state));
        outputFields.put("hasConflictPolygons", Map.of("type", "boolean"));
        outputFields.put("totalConflictPolygonCount", nonNegativeInteger());
        outputFields.put("verticesTruncated", Map.of("type", "boolean"));
        outputFields.put("vertexCoordinateLayout", Map.of("const", "xy_triangle_list"));
        outputFields.put("highlight", highlightStateSchema());
        outputFields.put("drawables", boundedArray(drawableEntry, 16384));
        var outputSchema = new LinkedHashMap<>(object(outputFields));
        outputSchema.put(
                "required",
                List.of("ok", "operation", "state", "hasConflictPolygons", "totalConflictPolygonCount", "drawables"));

        return Map.of(
                "name",
                McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS,
                "title",
                "Read host conflict-polygon diagnostics",
                "description",
                "Read-only snapshot of Cubism Editor's native ConflictPolygon counts, optional bounded XY conflict triangle vertices (2 floats per vertex, 3 vertices per triangle, capped by per-drawable/total vertex limits and a 240KiB response byte budget with explicit verticesTruncated flag), and optional editor-global viewport highlight state on Cubism 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03 without mutating the model or editor preferences.",
                "inputSchema",
                inputSchema,
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                outputSchema,
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of("code", id(), "message", id())))))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> hostConflictPolygonsControlDefinition() {
        var inputFields = new LinkedHashMap<String, Object>();
        inputFields.put("documentId", id());
        inputFields.put("modelId", id());
        inputFields.put("action", Map.of("enum", List.of("update", "clear", "set_highlight")));
        inputFields.put("drawableIds", boundedArray(id(), 1024));
        inputFields.put("highlightEnabled", Map.of("type", "boolean"));
        inputFields.put("highlightColor", unitColorSchema());
        var inputSchema = new LinkedHashMap<>(object(inputFields));
        inputSchema.put("required", List.of("documentId", "modelId", "action"));

        var state = documentStateSchema();
        var outputFields = new LinkedHashMap<String, Object>();
        outputFields.put("ok", Map.of("const", true));
        outputFields.put("operation", Map.of("const", "host_conflict_polygons_control"));
        outputFields.put("action", Map.of("enum", List.of("update", "clear", "set_highlight")));
        outputFields.put("state", object(state));
        outputFields.put(
                "scope", Map.of("enum", List.of("model_runtime_cache_non_undoable", "editor_global_non_undoable")));
        outputFields.put("affectedDrawableCount", nonNegativeInteger());
        outputFields.put("highlight", highlightStateSchema());
        var outputSchema = new LinkedHashMap<>(object(outputFields));
        outputSchema.put("required", List.of("ok", "operation", "action", "state", "scope"));

        return Map.of(
                "name",
                McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS_CONTROL,
                "title",
                "Control host conflict-polygon cache and viewport highlight",
                "description",
                "Synchronously updates or clears native ConflictPolygon caches for specified or all drawables, or updates Cubism Editor's global viewport ConflictPolygon highlight toggle and RGBA color ([0, 1] per channel) on Cubism 5.3.00..5.3.05. Highlight visibility persists to editor-global UUConfig(\"conflictPolygon.highlightEnabled\"); neither cache updates nor highlight changes enter the document undo stack. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03.",
                "inputSchema",
                inputSchema,
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                outputSchema,
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of("code", id(), "message", id())))))),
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

    static Map<String, Object> intervalScanDefinition() {
        final var paramNumberMap =
                Map.of("type", "object", "additionalProperties", Map.of("type", "number"), "maxProperties", 64);
        final var trackedVertexEntry = object(Map.of(
                "objectId", id(),
                "vertexIndices", nonEmptyBoundedArray(nonNegativeInteger(), 256)));
        final var inputThresholds = new LinkedHashMap<String, Object>();
        inputThresholds.put("maxEdgeStretch", Map.of("type", "number", "exclusiveMinimum", 1, "maximum", 1000));
        inputThresholds.put("degenerateAreaRatio", Map.of("type", "number", "minimum", 0, "maximum", 0.5));
        inputThresholds.put("minAngleDegrees", Map.of("type", "number", "minimum", 0, "maximum", 60));
        inputThresholds.put("maxAspectRatio", Map.of("type", "number", "minimum", 1, "maximum", 10000));
        inputThresholds.put("maxMidpointDeviation", Map.of("type", "number", "minimum", 1e-6, "maximum", 1e6));
        final var inputThresholdsSchema = object(inputThresholds, List.of());

        final var inputFields = new LinkedHashMap<String, Object>();
        inputFields.put("documentId", id());
        inputFields.put("modelId", id());
        inputFields.put("expectedState", Map.of("type", "object"));
        inputFields.put("mode", Map.of("enum", List.of("parameter_path", "animation")));
        inputFields.put("parameterId", id());
        inputFields.put("from", Map.of("type", "number"));
        inputFields.put("to", Map.of("type", "number"));
        inputFields.put("secondParameterId", id());
        inputFields.put("secondFrom", Map.of("type", "number"));
        inputFields.put("secondTo", Map.of("type", "number"));
        inputFields.put("startParameters", paramNumberMap);
        inputFields.put("endParameters", paramNumberMap);
        inputFields.put("fixedParameters", paramNumberMap);
        inputFields.put("animationName", id());
        inputFields.put("sceneGuid", id());
        inputFields.put("sceneName", id());
        inputFields.put("trackGuid", id());
        inputFields.put("startFrame", Map.of("type", "number"));
        inputFields.put("endFrame", Map.of("type", "number"));
        inputFields.put("artMeshIds", boundedArray(id(), 256));
        inputFields.put("deformerIds", boundedArray(id(), 128));
        inputFields.put("partIds", boundedArray(id(), 128));
        inputFields.put("trackedVertices", boundedArray(trackedVertexEntry, 64));
        inputFields.put("thresholds", inputThresholdsSchema);
        inputFields.put("initialSamples", Map.of("type", "integer", "minimum", 2, "maximum", 256));
        inputFields.put("budget", Map.of("type", "integer", "minimum", 2, "maximum", 1024));
        inputFields.put("minStep", Map.of("type", "number", "exclusiveMinimum", 0));
        inputFields.put("timeBudgetMs", Map.of("type", "integer", "minimum", 1, "maximum", 30000));
        inputFields.put("topK", Map.of("type", "integer", "minimum", 1, "maximum", 32));
        inputFields.put("maxWorstTrianglesPerMesh", Map.of("type", "integer", "minimum", 1, "maximum", 32));
        final var inputSchema = object(inputFields, List.of());

        final var paramEntry = object(Map.of("parameterId", id(), "value", Map.of("type", "number")));
        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var trackedDevSchema = object(Map.of(
                "objectId", id(),
                "vertexIndex", nonNegativeInteger(),
                "deviation", Map.of("type", "number"),
                "actual", point,
                "expected", point));
        final var nullableTrackedDev = Map.of("oneOf", List.of(trackedDevSchema, Map.of("type", "null")));

        final var problemMeshFields = new LinkedHashMap<String, Object>();
        problemMeshFields.put("artMeshId", id());
        problemMeshFields.put("name", Map.of("type", "string"));
        problemMeshFields.put("evaluatedTriangles", nonNegativeInteger());
        problemMeshFields.put("flippedTriangles", nonNegativeInteger());
        problemMeshFields.put("degenerateTriangles", nonNegativeInteger());
        problemMeshFields.put("highStrainTriangles", nonNegativeInteger());
        problemMeshFields.put("maxEdgeStretch", Map.of("type", "number"));
        problemMeshFields.put("maxStrain", Map.of("type", "number"));
        problemMeshFields.put("minAngleDegrees", Map.of("type", "number"));
        problemMeshFields.put("maxAspectRatio", Map.of("type", "number"));
        problemMeshFields.put("worstTriangleIndices", boundedArray(nonNegativeInteger(), 32));
        final var problemMeshSchema = object(problemMeshFields);

        final var poseFields = new LinkedHashMap<String, Object>();
        poseFields.put("rank", Map.of("type", "integer", "minimum", 1));
        poseFields.put("coordinate", Map.of("type", "number"));
        poseFields.put("frame", Map.of("type", List.of("number", "null")));
        poseFields.put("parameters", boundedArray(paramEntry, 256));
        poseFields.put("severity", Map.of("type", "number"));
        poseFields.put("flippedTriangles", nonNegativeInteger());
        poseFields.put("degenerateTriangles", nonNegativeInteger());
        poseFields.put("maxEdgeStretch", Map.of("type", "number"));
        poseFields.put("maxStrain", Map.of("type", "number"));
        poseFields.put("minAngleDegrees", Map.of("type", "number"));
        poseFields.put("maxAspectRatio", Map.of("type", "number"));
        poseFields.put("midpointDeviation", Map.of("type", "number"));
        poseFields.put("worstTrackedVertex", nullableTrackedDev);
        poseFields.put("problemMeshes", boundedArray(problemMeshSchema, 256));
        final var poseSchema = object(poseFields);

        final var intervalFields = new LinkedHashMap<String, Object>();
        intervalFields.put("start", Map.of("type", "number"));
        intervalFields.put("end", Map.of("type", "number"));
        intervalFields.put("severity", Map.of("type", "number"));
        intervalFields.put("flippedTriangles", nonNegativeInteger());
        intervalFields.put("degenerateTriangles", nonNegativeInteger());
        intervalFields.put("maxEdgeStretch", Map.of("type", "number"));
        intervalFields.put("midpointDeviation", Map.of("type", "number"));
        final var intervalSchema = object(intervalFields);

        final var summaryFields = new LinkedHashMap<String, Object>();
        summaryFields.put("targetMeshCount", nonNegativeInteger());
        summaryFields.put("trackedVertexCount", nonNegativeInteger());
        summaryFields.put("totalFlaggedIntervals", nonNegativeInteger());
        summaryFields.put("worstSeverity", Map.of("type", "number"));
        summaryFields.put("maxFlippedTriangles", nonNegativeInteger());
        summaryFields.put("maxDegenerateTriangles", nonNegativeInteger());
        summaryFields.put("maxEdgeStretch", Map.of("type", "number"));
        summaryFields.put("maxMidpointDeviation", Map.of("type", "number"));
        summaryFields.put("minAngleDegrees", Map.of("type", "number"));
        summaryFields.put("maxAspectRatio", Map.of("type", "number"));
        final var summarySchema = object(summaryFields);

        final var outThresholds = new LinkedHashMap<String, Object>();
        outThresholds.put("maxEdgeStretch", Map.of("type", "number"));
        outThresholds.put("degenerateAreaRatio", Map.of("type", "number"));
        outThresholds.put("minAngleDegrees", Map.of("type", "number"));
        outThresholds.put("maxAspectRatio", Map.of("type", "number"));
        outThresholds.put("maxMidpointDeviation", Map.of("type", "number"));

        final var paramSourceSchema = object(Map.of(
                "axes", boundedArray(id(), 64),
                "coordinateSpace", Map.of("enum", List.of("parameter_value", "normalized_t")),
                "startParameters", boundedArray(paramEntry, 64),
                "endParameters", boundedArray(paramEntry, 64),
                "fixedParameters", boundedArray(paramEntry, 64)));
        final var animSourceFields = new LinkedHashMap<String, Object>();
        animSourceFields.put("animationName", Map.of("type", "string"));
        animSourceFields.put("sceneGuid", Map.of("type", "string"));
        animSourceFields.put("sceneName", Map.of("type", "string"));
        animSourceFields.put("trackGuid", Map.of("type", "string"));
        animSourceFields.put("trackName", Map.of("type", "string"));
        animSourceFields.put("framesPerSecond", Map.of("type", "number"));
        animSourceFields.put("startFrame", Map.of("type", "number"));
        animSourceFields.put("endFrame", Map.of("type", "number"));
        animSourceFields.put("curveCount", nonNegativeInteger());
        animSourceFields.put("fixedParameters", boundedArray(paramEntry, 64));
        final var animSourceSchema = object(animSourceFields);

        final var renderStateFields = new LinkedHashMap<String, Object>();
        renderStateFields.put("documentId", Map.of("type", "string"));
        renderStateFields.put("modelId", Map.of("type", "string"));
        renderStateFields.put("historyDocumentBinding", Map.of("type", "string"));
        renderStateFields.put("historyManagerBinding", Map.of("type", "string"));
        renderStateFields.put("historyGeneration", nonNegativeInteger());
        renderStateFields.put("historyRevision", nonNegativeInteger());
        renderStateFields.put("poseHash", Map.of("type", "string"));

        final var outputFields = new LinkedHashMap<String, Object>();
        outputFields.put("ok", Map.of("const", true));
        outputFields.put("operation", Map.of("const", "interval_scan"));
        outputFields.put("state", object(renderStateFields, List.of("documentId", "modelId")));
        outputFields.put("mode", Map.of("enum", List.of("parameter_path", "animation")));
        outputFields.put("scanSource", Map.of("oneOf", List.of(paramSourceSchema, animSourceSchema)));
        outputFields.put(
                "stopReason",
                Map.of(
                        "enum",
                        List.of(
                                "CONVERGED",
                                "BUDGET_EXHAUSTED",
                                "MIN_STEP_REACHED",
                                "TIME_BUDGET_EXCEEDED",
                                "CANCELLED")));
        outputFields.put("evaluatedSamples", nonNegativeInteger());
        outputFields.put("initialSamples", nonNegativeInteger());
        outputFields.put("refinedSamples", nonNegativeInteger());
        outputFields.put("budget", nonNegativeInteger());
        outputFields.put("minStep", Map.of("type", "number"));
        outputFields.put("timeBudgetMs", nonNegativeInteger());
        outputFields.put("elapsedMs", nonNegativeInteger());
        outputFields.put("thresholds", object(outThresholds));
        outputFields.put("summary", summarySchema);
        outputFields.put("flaggedIntervals", boundedArray(intervalSchema, 64));
        outputFields.put("worstPoses", boundedArray(poseSchema, 32));
        outputFields.put("truncated", Map.of("type", "boolean"));
        final var outputSchema = object(outputFields);

        return Map.of(
                "name",
                McpGeometryValidationDomain.INTERVAL_SCAN,
                "title",
                "Scan parameter path or animation interval for evaluated mesh strain and vertex deviation",
                "description",
                "Read-only, zero-rasterization adaptive interval scanner. Captures one immutable model pose snapshot on the UI thread (plus read-only scalar animation curves with track timing and fade weights in animation mode) without mutating live parameters or Undo history, then runs CPU pose evaluation and max-severity priority-heap bisection off the UI thread to locate intermediate-pose triangle flips, degenerate collapses, excessive edge stretch, poor interior angles or aspect ratios, and nonlinear tracked-vertex midpoint deviations. Rest-pose strain and edge-stretch baselines use the evaluated default-parameter pose (falling back to authoring source positions), whereas turboism.render.inspect strain uses authoring source positions directly. Returns Top-K worst poses, problem ArtMeshes with worst triangle indices, and a deterministic stopReason (CONVERGED, BUDGET_EXHAUSTED, MIN_STEP_REACHED, TIME_BUDGET_EXCEEDED, CANCELLED). Capped at 2..1024 samples and 240KiB response budget.",
                "inputSchema",
                inputSchema,
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                outputSchema,
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of("code", id(), "message", id())))))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> documentStateSchema() {
        var state = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            state.put(key, Map.of("type", "string"));
        state.put("historyGeneration", nonNegativeInteger());
        state.put("historyRevision", nonNegativeInteger());
        return state;
    }

    private static Map<String, Object> unitColorSchema() {
        var channel = Map.of("type", "number", "minimum", 0, "maximum", 1);
        return object(Map.of("red", channel, "green", channel, "blue", channel, "alpha", channel));
    }

    private static Map<String, Object> highlightStateSchema() {
        return object(Map.of("enabled", Map.of("type", "boolean"), "color", unitColorSchema()));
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
        fields.put("includeTextureCoverage", Map.of("type", "boolean"));
        fields.put("textureCoverageThresholds", McpUvAlphaCoverage.thresholdsSchema());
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
        var required = List.copyOf(fields.keySet());
        fields.put("textureCoverage", McpUvAlphaCoverage.summarySchema());
        var out = new LinkedHashMap<>(object(fields));
        out.put("required", required);
        return out;
    }

    private static Map<String, Object> finding() {
        return object(Map.of(
                "code",
                id(),
                "severity",
                Map.of("enum", List.of("ERROR", "WARNING")),
                "scope",
                Map.of("enum", List.of("source", "stored", "reference", "topology", "uv")),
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
