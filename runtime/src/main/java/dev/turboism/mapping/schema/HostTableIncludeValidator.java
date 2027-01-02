package dev.turboism.mapping.schema;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.schema.SchemaValidationError;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private collaborator for validating {@code turboism.host-table/v3} {@code includes}
 * declarations and cross-table include graphs (unknown targets, duplicate entries, cycles, and
 * cross-shard {@code values} key conflicts).
 */
final class HostTableIncludeValidator {

    private HostTableIncludeValidator() {}

    private static SchemaValidationError error(
            final String code, final String message, final String path, final String source) {
        return new SchemaValidationError(code, SchemaValidationError.Severity.ERROR, message, path, source);
    }

    static boolean validateIncludesArray(
            final JsonNode includesNode, final List<SchemaValidationError> errors, final String source) {
        if (!includesNode.isArray() || includesNode.isEmpty()) {
            errors.add(error(
                    "HOST_TABLE_BAD_INCLUDE",
                    "includes must be a non-empty array of relative .json table paths",
                    "includes",
                    source));
            return false;
        }
        final Set<String> seen = new HashSet<>();
        boolean anyValid = false;
        for (int i = 0; i < includesNode.size(); i++) {
            final JsonNode item = includesNode.get(i);
            final String itemPath = "includes[" + i + "]";
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                errors.add(
                        error("HOST_TABLE_BAD_INCLUDE", "Include entry must be a non-blank string", itemPath, source));
                continue;
            }
            final String includePath = item.asText();
            if (!isSafeIncludePath(includePath)) {
                errors.add(error(
                        "HOST_TABLE_BAD_INCLUDE",
                        "Include path must be a safe relative .json path: " + includePath,
                        itemPath,
                        source));
                continue;
            }
            if (!seen.add(includePath)) {
                errors.add(error(
                        "HOST_TABLE_DUPLICATE_INCLUDE", "Duplicate include path: " + includePath, itemPath, source));
                continue;
            }
            anyValid = true;
        }
        return anyValid;
    }

    static boolean isSafeIncludePath(final String path) {
        return !path.isBlank()
                && path.endsWith(".json")
                && !path.startsWith("/")
                && !path.contains("\\")
                && !path.contains("..");
    }

    static void validateIncludesGraph(final Map<String, JsonNode> tables, final List<SchemaValidationError> errors) {
        final Map<String, List<String>> includesByTable = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : tables.entrySet()) {
            final String source = entry.getKey();
            final JsonNode doc = entry.getValue();
            if (doc == null
                    || !doc.isObject()
                    || !doc.has("includes")
                    || !doc.get("includes").isArray()) {
                continue;
            }
            if (!HostTableValidator.HOST_TABLE_V3_FORMAT.equals(
                    doc.path("format").asText(""))) {
                continue;
            }
            final List<String> includes = new ArrayList<>();
            final JsonNode incArray = doc.get("includes");
            for (int i = 0; i < incArray.size(); i++) {
                final JsonNode item = incArray.get(i);
                if (!item.isTextual() || !isSafeIncludePath(item.asText())) {
                    continue;
                }
                final String target = item.asText();
                if (!tables.containsKey(target)) {
                    errors.add(error(
                            "HOST_TABLE_UNKNOWN_INCLUDE",
                            "Unknown included host table: " + target,
                            "includes[" + i + "]",
                            source));
                } else {
                    includes.add(target);
                }
            }
            includesByTable.put(source, includes);
        }

        final Set<String> cyclicTables = new HashSet<>();
        for (final String source : includesByTable.keySet()) {
            final List<String> path = new ArrayList<>();
            final Set<String> visiting = new LinkedHashSet<>();
            if (detectIncludeCycle(source, includesByTable, visiting, path)) {
                cyclicTables.add(source);
                errors.add(error(
                        "HOST_TABLE_CYCLIC_INCLUDE",
                        "Circular host table include detected: " + String.join(" -> ", path),
                        "includes",
                        source));
            }
        }

        final Map<String, Map<String, String>> resolvedValueOwnersCache = new HashMap<>();
        for (final Map.Entry<String, List<String>> entry : includesByTable.entrySet()) {
            final String source = entry.getKey();
            if (cyclicTables.contains(source)) {
                continue;
            }
            final Map<String, String> mergedOwners = new LinkedHashMap<>();
            for (final String includeTarget : entry.getValue()) {
                if (cyclicTables.contains(includeTarget)) {
                    continue;
                }
                final Map<String, String> targetOwners =
                        collectTransitiveValueOwners(includeTarget, tables, includesByTable, resolvedValueOwnersCache);
                for (final Map.Entry<String, String> kv : targetOwners.entrySet()) {
                    final String existingOwner = mergedOwners.putIfAbsent(kv.getKey(), kv.getValue());
                    if (existingOwner != null && !existingOwner.equals(kv.getValue())) {
                        errors.add(error(
                                "HOST_TABLE_CONFLICTING_INCLUDE_VALUE",
                                "Conflicting values key '"
                                        + kv.getKey()
                                        + "' declared by both '"
                                        + existingOwner
                                        + "' and '"
                                        + kv.getValue()
                                        + "'",
                                "includes",
                                source));
                    }
                }
            }
        }
    }

    private static boolean detectIncludeCycle(
            final String current,
            final Map<String, List<String>> includesByTable,
            final Set<String> visiting,
            final List<String> path) {
        if (!visiting.add(current)) {
            path.add(current);
            return true;
        }
        path.add(current);
        final List<String> children = includesByTable.get(current);
        if (children != null) {
            for (final String child : children) {
                if (detectIncludeCycle(child, includesByTable, visiting, path)) {
                    return true;
                }
            }
        }
        path.remove(path.size() - 1);
        visiting.remove(current);
        return false;
    }

    private static Map<String, String> collectTransitiveValueOwners(
            final String tableKey,
            final Map<String, JsonNode> tables,
            final Map<String, List<String>> includesByTable,
            final Map<String, Map<String, String>> cache) {
        final Map<String, String> cached = cache.get(tableKey);
        if (cached != null) {
            return cached;
        }
        final Map<String, String> owners = new LinkedHashMap<>();
        final List<String> children = includesByTable.get(tableKey);
        if (children != null) {
            for (final String child : children) {
                owners.putAll(collectTransitiveValueOwners(child, tables, includesByTable, cache));
            }
        }
        final JsonNode doc = tables.get(tableKey);
        if (doc != null
                && doc.isObject()
                && doc.has("values")
                && doc.get("values").isObject()) {
            final JsonNode valuesNode = doc.get("values");
            if (valuesNode.has("default") && valuesNode.get("default").isObject()) {
                final Iterator<String> it = valuesNode.get("default").fieldNames();
                while (it.hasNext()) {
                    owners.put(it.next(), tableKey);
                }
            }
            if (valuesNode.has("overrides") && valuesNode.get("overrides").isObject()) {
                final Iterator<Map.Entry<String, JsonNode>> ovr =
                        valuesNode.get("overrides").fields();
                while (ovr.hasNext()) {
                    final JsonNode patch = ovr.next().getValue();
                    if (patch != null && patch.isObject()) {
                        final Iterator<String> it = patch.fieldNames();
                        while (it.hasNext()) {
                            owners.put(it.next(), tableKey);
                        }
                    }
                }
            }
        }
        cache.put(tableKey, owners);
        return owners;
    }
}
