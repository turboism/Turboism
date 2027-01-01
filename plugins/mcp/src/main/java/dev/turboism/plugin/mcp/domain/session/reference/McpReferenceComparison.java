package dev.turboism.plugin.mcp.domain.session.reference;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileSchemas;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceDomain.Reference;
import java.util.*;

/** Reports correspondence candidates without assuming that two models share object identities. */
public final class McpReferenceComparison {
    private static final String PARTS = "parts",
            DEFORMERS = "deformers",
            MESHES = "artMeshes",
            PARAMETERS = "parameters",
            TRUNCATED = "artMeshesTruncated",
            NAME = "name",
            ID = "id",
            OK = "ok",
            ROWS = "rows",
            KIND = "kind",
            KEY = "key",
            SOURCE = "sourceIds",
            TARGET = "targetIds",
            STATUS = "status",
            MATCH = "MATCH",
            MISSING = "SOURCE_ONLY",
            EXTRA = "TARGET_ONLY",
            AMBIGUOUS = "AMBIGUOUS",
            INCOMPLETE = "incomplete",
            STATE = "state",
            SOURCE_STATE = "sourceState",
            TARGET_STATE = "targetState";
    private static final List<String> SPATIAL = List.of(PARTS, DEFORMERS, MESHES);
    private static final int UNIQUE = 1;

    private McpReferenceComparison() {}

    static Map<String, Object> schema() {
        var row = object(Map.of(
                KIND,
                stringSchema(),
                KEY,
                stringSchema(),
                SOURCE,
                array(id()),
                TARGET,
                array(id()),
                STATUS,
                enumSchema(List.of(MATCH, MISSING, EXTRA, AMBIGUOUS))));
        return object(Map.of(
                OK,
                constant(true),
                ROWS,
                array(row),
                INCOMPLETE,
                array(stringSchema()),
                SOURCE_STATE,
                McpDocumentFileSchemas.state(),
                TARGET_STATE,
                McpDocumentFileSchemas.state()));
    }

    /**
     * Compares source and target model reference snapshots.
     *
     * @param source pinned source reference snapshot
     * @param target target document reference snapshot
     * @param partsOnly whether to restrict comparison to parts
     * @return structured comparison envelope
     */
    public static Map<String, Object> compare(Reference source, Reference target, boolean partsOnly) {
        var rows = new ArrayList<Map<String, Object>>();
        var incomplete = new ArrayList<String>();
        for (String kind : partsOnly ? List.of(PARTS) : SPATIAL) {
            if (MESHES.equals(kind)
                    && (Boolean.TRUE.equals(source.spatial().get(TRUNCATED))
                            || Boolean.TRUE.equals(target.spatial().get(TRUNCATED)))) {
                incomplete.add(kind);
                continue;
            }
            append(rows, kind, source.spatial(), target.spatial(), NAME);
        }
        if (!partsOnly) {
            if (source.structure() == null || target.structure() == null) incomplete.add(PARAMETERS);
            else append(rows, PARAMETERS, source.structure(), target.structure(), ID);
        }
        return envelope(Map.of(
                OK,
                true,
                ROWS,
                rows,
                INCOMPLETE,
                incomplete,
                SOURCE_STATE,
                source.spatial().get(STATE),
                TARGET_STATE,
                target.spatial().get(STATE)));
    }

    private static void append(
            List<Map<String, Object>> rows,
            String kind,
            Map<String, Object> source,
            Map<String, Object> target,
            String field) {
        var left = index(source.get(kind), field);
        var right = index(target.get(kind), field);
        var keys = new LinkedHashSet<>(left.keySet());
        keys.addAll(right.keySet());
        for (String key : keys) {
            var a = left.getOrDefault(key, List.of());
            var b = right.getOrDefault(key, List.of());
            String status = key.isBlank() || a.size() > UNIQUE || b.size() > UNIQUE
                    ? AMBIGUOUS
                    : a.isEmpty() ? EXTRA : b.isEmpty() ? MISSING : MATCH;
            rows.add(Map.of(KIND, kind, KEY, key, SOURCE, a, TARGET, b, STATUS, status));
        }
    }

    private static Map<String, List<String>> index(Object rows, String field) {
        var result = new LinkedHashMap<String, List<String>>();
        for (Object item : (List<?>) rows) {
            var row = (Map<?, ?>) item;
            var key = Objects.toString(row.get(field), "");
            result.computeIfAbsent(key, ignored -> new ArrayList<>()).add((String) row.get(ID));
        }
        return result;
    }
}
