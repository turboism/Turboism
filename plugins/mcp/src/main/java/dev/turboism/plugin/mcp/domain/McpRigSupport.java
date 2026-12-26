package dev.turboism.plugin.mcp.domain;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared landmark rig input parsing and write-request assembly for mesh and warp rig planners. */
final class McpRigSupport {
    private McpRigSupport() {}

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
