package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpSchemas.object;
import static dev.turboism.plugin.mcp.support.McpSchemas.text;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpLandmarkRigPlan;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared landmark rig input parsing, schema building, and write-request assembly for mesh and warp rig planners. */
final class McpRigSupport {
    private McpRigSupport() {}

    static Map<String, Object> landmarkInputFields(String indexField, String policy) {
        var fields = new LinkedHashMap<String, Object>();
        for (String field : List.of("documentId", "modelId", "objectId")) fields.put(field, text(4096));
        for (String field : List.of("snapshotId", "operationId")) fields.put(field, text(128));
        var anchor = object(Map.of(
                indexField,
                Map.of("type", "integer", "minimum", 0, "maximum", 4095),
                "dx",
                Map.of("type", "number"),
                "dy",
                Map.of("type", "number")));
        var anchors = Map.of("type", "array", "minItems", 1, "maxItems", 16, "items", anchor);
        var axisItem = new LinkedHashMap<>(
                object(Map.of("parameterGuid", text(4096), "negativeAnchors", anchors, "positiveAnchors", anchors)));
        axisItem.put("required", List.of("parameterGuid"));
        fields.put(
                "axes",
                Map.of("type", "array", "minItems", 1, "maxItems", 3, "items", Collections.unmodifiableMap(axisItem)));
        fields.put("policy", Map.of("const", policy));
        var direction =
                object(Map.of("parameterGuid", text(4096), "side", Map.of("enum", List.of("NEGATIVE", "POSITIVE"))));
        fields.put(
                "cornerCorrections",
                Map.of(
                        "type",
                        "array",
                        "minItems",
                        0,
                        "maxItems",
                        20,
                        "items",
                        object(Map.of(
                                "directions",
                                Map.of("type", "array", "minItems", 2, "maxItems", 3, "items", direction),
                                "anchors",
                                anchors))));
        return Collections.unmodifiableMap(fields);
    }

    static Map<String, Object> landmarkInputSchema(Map<String, Object> fields) {
        var input = new LinkedHashMap<>(object(fields));
        input.put(
                "required",
                fields.keySet().stream()
                        .filter(k -> !k.equals("cornerCorrections"))
                        .toList());
        return Collections.unmodifiableMap(input);
    }

    static Map<String, Object> rigOutputSchema(Map<String, Object> policySchema) {
        var success = object(Map.of(
                "ok",
                Map.of("const", true),
                "applied",
                Map.of("const", false),
                "policy",
                policySchema,
                "cornerCorrectionCount",
                Map.of("type", "integer", "minimum", 0, "maximum", 20),
                "writeTool",
                Map.of("const", McpKeyformWriteDomain.WRITE),
                "writeRequest",
                McpKeyformWriteSchemas.input(),
                "limitations",
                Map.of("type", "array", "items", text(256), "maxItems", 8)));
        var error = object(Map.of(
                "ok", Map.of("const", false), "error", object(Map.of("code", text(128), "message", text(1024)))));
        return Map.of("oneOf", List.of(success, error));
    }

    static List<McpLandmarkRigPlan.Corner> corners(Object raw, String indexField) {
        if (!(raw instanceof List<?> values) || values.size() > 20) throw new IllegalArgumentException();
        var result = new ArrayList<McpLandmarkRigPlan.Corner>();
        for (var value : values) {
            if (!(value instanceof Map<?, ?> corner)
                    || !corner.keySet().equals(Set.of("directions", "anchors"))
                    || !(corner.get("directions") instanceof List<?> directions)
                    || (directions.size() < 2 || directions.size() > 3)) throw new IllegalArgumentException();
            var sides = new HashMap<String, Boolean>();
            for (var direction : directions) {
                if (!(direction instanceof Map<?, ?> axis)
                        || !axis.keySet().equals(Set.of("parameterGuid", "side"))
                        || !Set.of("NEGATIVE", "POSITIVE").contains(axis.get("side")))
                    throw new IllegalArgumentException();
                if (sides.putIfAbsent(
                                McpDomainSupport.text(axis.get("parameterGuid"), 4096),
                                "POSITIVE".equals(axis.get("side")))
                        != null) throw new IllegalArgumentException();
            }
            result.add(new McpLandmarkRigPlan.Corner(Map.copyOf(sides), anchors(corner.get("anchors"), indexField)));
        }
        return List.copyOf(result);
    }

    static List<McpLandmarkRigPlan.Axis> axes(Object raw, String indexField) {
        if (!(raw instanceof List<?> values) || values.isEmpty() || values.size() > 3)
            throw new IllegalArgumentException();
        var allowed = Set.of("parameterGuid", "negativeAnchors", "positiveAnchors");
        var result = new ArrayList<McpLandmarkRigPlan.Axis>();
        for (var value : values) {
            if (!(value instanceof Map<?, ?> axis)
                    || !axis.containsKey("parameterGuid")
                    || !allowed.containsAll(axis.keySet())
                    || (!axis.containsKey("negativeAnchors") && !axis.containsKey("positiveAnchors")))
                throw new IllegalArgumentException();
            List<McpLandmarkRigPlan.Anchor> neg =
                    axis.containsKey("negativeAnchors") ? anchors(axis.get("negativeAnchors"), indexField) : List.of();
            List<McpLandmarkRigPlan.Anchor> pos =
                    axis.containsKey("positiveAnchors") ? anchors(axis.get("positiveAnchors"), indexField) : List.of();
            result.add(new McpLandmarkRigPlan.Axis(McpDomainSupport.text(axis.get("parameterGuid"), 4096), neg, pos));
        }
        return List.copyOf(result);
    }

    static List<McpLandmarkRigPlan.Anchor> anchors(Object raw, String indexField) {
        if (!(raw instanceof List<?> values) || values.isEmpty() || values.size() > 16)
            throw new IllegalArgumentException();
        var result = new ArrayList<McpLandmarkRigPlan.Anchor>();
        for (var value : values) {
            if (!(value instanceof Map<?, ?> anchor)
                    || !anchor.keySet().equals(Set.of(indexField, "dx", "dy"))
                    || !(anchor.get(indexField) instanceof Number index)
                    || !(anchor.get("dx") instanceof Number x)
                    || !(anchor.get("dy") instanceof Number y)) throw new IllegalArgumentException();
            int point = new BigDecimal(index.toString()).intValueExact();
            result.add(new McpLandmarkRigPlan.Anchor(point, x.doubleValue(), y.doubleValue()));
        }
        return List.copyOf(result);
    }

    static Map<String, Object> writeRequest(
            Map<String, Object> args,
            String kind,
            McpAuthoringSnapshotStore.Entry snapshot,
            List<Map<String, Object>> edits) {
        return Map.of(
                "documentId",
                args.get("documentId"),
                "modelId",
                args.get("modelId"),
                "operationId",
                args.get("operationId"),
                "targets",
                List.of(Map.of(
                        "kind",
                        kind,
                        "objectId",
                        snapshot.objectId(),
                        "snapshotId",
                        snapshot.snapshotId(),
                        "edits",
                        edits)));
    }
}
