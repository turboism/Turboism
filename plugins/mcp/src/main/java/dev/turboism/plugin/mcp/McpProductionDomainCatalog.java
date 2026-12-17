package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.linked;
import static dev.turboism.plugin.mcp.McpWriteResults.toolResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The production MCP domain surface for the active Cubism document.
 *
 * <p>The older {@link McpTools} names remain an internal SDK translation layer only. This catalog
 * deliberately presents one structural batch operation and a small set of state resources to MCP
 * clients, keeping read state separate from mutations.
 */
final class McpProductionDomainCatalog {

    static final String APPLY = "turboism.model_objects.apply";
    static final String ACTIVE_DOCUMENT = "turboism://active/document";
    static final String CANVAS_HINTS = "turboism://active/canvas/hints";
    static final String MODEL_OVERVIEW = "turboism://active/model/overview";
    static final String MODEL_HIERARCHY = "turboism://active/model/hierarchy";
    static final String CLIP_MASKS = "turboism://active/model/clip-masks";

    private final McpTools legacyTools;
    private final Map<String, Object> inputSchema;

    McpProductionDomainCatalog(final McpTools legacyTools) {
        this.legacyTools = Objects.requireNonNull(legacyTools, "legacyTools");
        this.inputSchema = stringMap((Map<?, ?>) applyDefinition().get("inputSchema"), "inputSchema");
    }

    McpToolCatalog tools() {
        return new McpToolCatalog(toolDefinitions(), this::call);
    }

    McpResourceCatalog resourceCatalog() {
        return new McpResourceCatalog(resources(), List.of(), this::read);
    }

    List<Map<String, Object>> toolDefinitions() {
        return List.of(applyDefinition());
    }

    Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        if (!APPLY.equals(name)) {
            throw new IllegalArgumentException("Unknown MCP tool: " + name);
        }
        return apply(arguments);
    }

    private static final String FULL_DOCUMENT = ACTIVE_DOCUMENT + "?view=full";

    List<Map<String, Object>> resources() {
        return List.of(
                resource(
                        ACTIVE_DOCUMENT,
                        "Active document",
                        "Active identity, selection, and active canvas hints. Append ?view=full for the full snapshot."),
                resource(
                        CANVAS_HINTS,
                        "Active canvas hints",
                        "Active bottom-right Cubism canvas overlay warnings and hints."),
                resource(MODEL_OVERVIEW, "Active model overview", "Model objects and selection. " + McpListQuery.HELP),
                resource(MODEL_HIERARCHY, "Active model hierarchy", "The active model object hierarchy."),
                resource(
                        CLIP_MASKS,
                        "Active model clip masks",
                        "Clip-mask targets with ordered sources. " + McpListQuery.HELP));
    }

    List<Map<String, Object>> read(final String uri) {
        final Map<String, Object> content =
                switch (uri) {
                    case ACTIVE_DOCUMENT -> legacyTools.activeDocumentSummary();
                    case CANVAS_HINTS -> legacyTools.canvasHintsRead();
                    case FULL_DOCUMENT -> invoke(McpTools.MODEL_SNAPSHOT_GET, Map.of());
                    case MODEL_HIERARCHY -> invoke(McpTools.MODEL_HIERARCHY_GET, Map.of());
                    default ->
                        switch (McpListQuery.base(uri)) {
                            case MODEL_OVERVIEW -> legacyTools.overview(McpListQuery.parse(uri));
                            case CLIP_MASKS -> legacyTools.clipMasksList(Map.of(), McpListQuery.parse(uri));
                            default -> throw new McpResourceCatalog.ResourceNotFound(uri);
                        };
                };
        return List.of(linked(
                entry("uri", uri),
                entry("mimeType", "application/json"),
                entry("text", McpJsonSupport.stringify(content))));
    }

    private Map<String, Object> apply(final Map<String, Object> arguments) {
        if (!McpJsonSchema.validates(arguments, inputSchema)) {
            final String reason = McpJsonSchema.explain(arguments, inputSchema);
            throw new IllegalArgumentException("Model-object batch must match inputSchema"
                    + (reason == null ? "" : ": " + reason)
                    + "; no operation was applied");
        }
        only(arguments, "operations", "stopOnError");
        final List<Object> operations = array(arguments.get("operations"), "operations");
        if (operations.isEmpty()) {
            throw new IllegalArgumentException("operations must not be empty");
        }
        final boolean stopOnError = optionalBoolean(arguments, "stopOnError", false);
        final ArrayList<Map<String, Object>> results = new ArrayList<>(operations.size());
        final LinkedHashMap<String, String> tempIds = new LinkedHashMap<>();
        int succeeded = 0;
        int failed = 0;
        boolean stopped = false;

        for (int index = 0; index < operations.size(); index++) {
            final Map<String, Object> rawOperation = object(operations.get(index), "operations[" + index + "]");
            final String type = requiredString(rawOperation, "operation");
            if (stopped) {
                results.add(skippedResult(index, type));
                continue;
            }
            final String tempId = rawOperation.get("tempId") instanceof String alias && !alias.isBlank() ? alias : null;
            final Map<String, Object> operation = substituteTempIds(rawOperation, tempIds);
            final Map<String, Object> result = execute(type, operation);
            final boolean ok = Boolean.TRUE.equals(result.get("ok"));
            if (ok && tempId != null && result.get("createdObjectId") instanceof String createdId) {
                tempIds.put(tempId, createdId);
            }
            results.add(
                    linked(entry("index", index), entry("operation", type), entry("ok", ok), entry("result", result)));
            if (ok) {
                succeeded++;
            } else {
                failed++;
                stopped = stopOnError;
            }
        }
        if (stopped) {
            failed += operations.size() - results.size();
        }
        final boolean complete = failed == 0;
        final LinkedHashMap<String, Object> payload = linked(
                entry("ok", complete),
                entry("partialSuccess", succeeded > 0 && failed > 0),
                entry("stopOnError", stopOnError),
                entry("stopped", stopped),
                entry("succeeded", succeeded),
                entry("failed", failed),
                entry("results", results));
        if (!tempIds.isEmpty()) {
            payload.put("createdByTempId", Map.copyOf(tempIds));
        }
        return toolResult(payload, !complete);
    }

    /** Resolves intra-batch {@code tempId} aliases so hierarchy creation and reparenting complete in one call. */
    private static Map<String, Object> substituteTempIds(
            final Map<String, Object> operation, final Map<String, String> tempIds) {
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>(operation);
        copy.remove("tempId");
        if (tempIds.isEmpty()) {
            return copy;
        }
        if (copy.get("id") instanceof String id && tempIds.containsKey(id)) {
            copy.put("id", tempIds.get(id));
        }
        if (copy.get("parent") instanceof Map<?, ?> rawParent) {
            final LinkedHashMap<String, Object> parent = new LinkedHashMap<>(stringMap(rawParent, "parent"));
            if (parent.get("id") instanceof String pid && tempIds.containsKey(pid)) {
                parent.put("id", tempIds.get(pid));
            }
            copy.put("parent", parent);
        }
        return copy;
    }

    private static final String BOUNDS_KEY = "bounds";
    private static final List<String> FLAT_BOUNDS_KEYS = List.of("originX", "originY", "width", "height");

    private Map<String, Object> execute(final String operation, final Map<String, Object> values) {
        final String legacyName =
                switch (operation) {
                    case "create" -> McpTools.CREATE;
                    case "rename" -> McpTools.RENAME;
                    case "reparent" -> McpTools.REPARENT;
                    case "reparent_part_meshes" -> McpTools.REPARENT_PART_MESHES;
                    case "delete" -> McpTools.DELETE;
                    default -> null;
                };
        if (legacyName == null) {
            return failure(
                    "INVALID_ARGUMENT", "operation must be create, rename, reparent, reparent_part_meshes, or delete");
        }
        final LinkedHashMap<String, Object> arguments = new LinkedHashMap<>(values);
        arguments.remove("operation");
        final Map<String, Object> boundsFailure = normalizeWarpBounds(arguments);
        if (boundsFailure != null) {
            return withWriteOutcome(operation, boundsFailure);
        }
        return withWriteOutcome(operation, invoke(legacyName, arguments));
    }

    /** Translates {@code bounds} into flat warp coordinates while rejecting ambiguous duplicates. */
    private static Map<String, Object> normalizeWarpBounds(final Map<String, Object> arguments) {
        if (!arguments.containsKey(BOUNDS_KEY)) {
            return null;
        }
        for (String flatKey : FLAT_BOUNDS_KEYS) {
            if (arguments.containsKey(flatKey)) {
                return failure("INVALID_ARGUMENT", "warp_deformer create must not combine bounds with " + flatKey);
            }
        }
        final Map<String, Object> bounds = object(arguments.remove(BOUNDS_KEY), BOUNDS_KEY);
        arguments.put("originX", bounds.get("x"));
        arguments.put("originY", bounds.get("y"));
        arguments.put("width", bounds.get("width"));
        arguments.put("height", bounds.get("height"));
        return null;
    }

    private static Map<String, Object> withWriteOutcome(final String operation, final Map<String, Object> result) {
        if (result.containsKey("outcome")) return result;
        final LinkedHashMap<String, Object> enriched = new LinkedHashMap<>(result);
        enriched.put("retryable", false);
        if (Boolean.TRUE.equals(result.get("ok"))) {
            enriched.put("outcome", "APPLIED");
            if ("create".equals(operation) && result.get("object") instanceof Map<?, ?> raw) {
                final Map<String, Object> object = stringMap(raw, "object");
                enriched.put("createdObjectId", object.get("id"));
                enriched.put("kind", object.get("kind"));
            }
            return enriched;
        }
        final Object errorValue = result.get("error");
        final String code = errorValue instanceof Map<?, ?> raw ? String.valueOf(raw.get("code")) : "FAILED";
        final String outcome = "INVALID_ARGUMENT".equals(code) ? "NOT_APPLIED" : "OUTCOME_UNKNOWN";
        enriched.put("outcome", outcome);
        if ("OUTCOME_UNKNOWN".equals(outcome)) {
            enriched.put("diagnosticId", java.util.UUID.randomUUID().toString());
        }
        return enriched;
    }

    private Map<String, Object> invoke(final String name, final Map<String, Object> arguments) {
        final Map<String, Object> response = legacyTools.call(name, arguments);
        final Object structured = response.get("structuredContent");
        if (!(structured instanceof Map<?, ?> raw)) {
            throw new IllegalStateException("Internal MCP tool did not return structured content");
        }
        return stringMap(raw, "structuredContent");
    }

    private static Map<String, Object> skippedResult(final int index, final String operation) {
        return linked(
                entry("index", index),
                entry("operation", operation),
                entry("ok", false),
                entry("skipped", true),
                entry(
                        "result",
                        linked(
                                entry("ok", false),
                                entry("outcome", "NOT_APPLIED"),
                                entry("retryable", false),
                                entry(
                                        "error",
                                        linked(
                                                entry("code", "SKIPPED"),
                                                entry("message", "not run because a previous operation failed"))))));
    }

    private static Map<String, Object> failure(final String code, final String message) {
        return linked(entry("ok", false), entry("error", linked(entry("code", code), entry("message", message))));
    }

    private static Map<String, Object> applyDefinition() {
        return linked(
                entry("name", APPLY),
                entry("title", "Apply model object changes"),
                entry(
                        "description",
                        "Applies ordered create, rename, reparent, and delete operations to the active Cubism model. Each operation reports its own result; stopOnError defaults to false so completed operations are preserved and partial success is explicit."),
                entry(
                        "inputSchema",
                        McpSchemas.object(
                                linked(
                                        entry(
                                                "operations",
                                                linked(
                                                        entry("type", "array"),
                                                        entry("description", "Ordered model-object operations."),
                                                        entry("minItems", 1),
                                                        entry("items", operationSchema()))),
                                        entry(
                                                "stopOnError",
                                                linked(
                                                        entry("type", "boolean"),
                                                        entry("default", false),
                                                        entry(
                                                                "description",
                                                                "Stop after the first failed operation.")))),
                                List.of("operations"))),
                entry("outputSchema", McpOutputSchemas.modelObjectBatch()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", true,
                                "idempotentHint", false)));
    }

    private static Map<String, Object> operationSchema() {
        return linked(entry(
                "oneOf",
                List.of(
                        createPartSchema(),
                        createArtMeshSchema(false),
                        createArtMeshSchema(true),
                        createWarpDeformerSchema(),
                        createRotationDeformerSchema(),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("rename"))),
                                        entry("kind", modelObjectKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("name", stringSchema())),
                                List.of("operation", "kind", "id", "name")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("reparent"))),
                                        entry("kind", modelObjectKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("parent", parentSchema(modelObjectKindSchema())),
                                        entry("index", Map.of("type", "integer", "minimum", -1))),
                                List.of("operation", "kind", "id", "parent")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("reparent_part_meshes"))),
                                        entry("partIds", nonEmptyBoundedArray(stringSchema(), 128)),
                                        entry("parent", parentSchema(parentKindSchema())),
                                        entry("includeDescendantParts", booleanSchema()),
                                        entry("index", Map.of("type", "integer", "minimum", -1))),
                                List.of("operation", "partIds", "parent")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("delete"))),
                                        entry("kind", modelObjectKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("policy", enumSchema(List.of("reject_referenced", "cascade")))),
                                List.of("operation", "kind", "id")))));
    }

    private static Map<String, Object> createPartSchema() {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("kind", enumSchema(List.of("part"))),
                        entry("name", stringSchema()),
                        entry("tempId", stringSchema()),
                        entry("parent", parentSchema(enumSchema(List.of("part"))))),
                List.of("operation", "kind", "name"));
    }

    private static Map<String, Object> createArtMeshSchema(final boolean explicitGeometry) {
        final LinkedHashMap<String, Object> properties = linked(
                entry("operation", enumSchema(List.of("create"))),
                entry("kind", enumSchema(List.of("art_mesh"))),
                entry("name", stringSchema()),
                entry("tempId", stringSchema()),
                entry("parent", parentSchema(parentKindSchema())));
        if (explicitGeometry) {
            properties.put("positions", pointArraySchema(3));
            properties.put("uvs", pointArraySchema(3));
            properties.put(
                    "triangleIndices",
                    linked(
                            entry("type", "array"),
                            entry("minItems", 3),
                            entry("items", Map.of("type", "integer", "minimum", 0))));
        }
        return McpSchemas.object(
                properties,
                explicitGeometry
                        ? List.of("operation", "kind", "name", "positions", "uvs", "triangleIndices")
                        : List.of("operation", "kind", "name"));
    }

    private static Map<String, Object> createWarpDeformerSchema() {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("kind", enumSchema(List.of("warp_deformer"))),
                        entry("name", stringSchema()),
                        entry("tempId", stringSchema()),
                        entry("parent", parentSchema(parentKindSchema())),
                        entry("rows", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
                        entry("columns", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
                        entry("quadTransform", Map.of("type", "boolean")),
                        entry("controlPoints", pointArraySchema(4)),
                        entry("originX", Map.of("type", "number")),
                        entry("originY", Map.of("type", "number")),
                        entry("width", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry("height", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry(
                                BOUNDS_KEY,
                                McpSchemas.object(
                                        linked(
                                                entry("x", Map.of("type", "number")),
                                                entry("y", Map.of("type", "number")),
                                                entry("width", Map.of("type", "number", "exclusiveMinimum", 0)),
                                                entry("height", Map.of("type", "number", "exclusiveMinimum", 0))),
                                        List.of("x", "y", "width", "height"))),
                        entry("fitPartIds", nonEmptyBoundedArray(stringSchema(), 128)),
                        entry("includeDescendantParts", booleanSchema()),
                        entry("paddingRatio", Map.of("type", "number", "minimum", 0, "maximum", 2))),
                List.of("operation", "kind", "name"));
    }

    private static Map<String, Object> createRotationDeformerSchema() {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("kind", enumSchema(List.of("rotation_deformer"))),
                        entry("name", stringSchema()),
                        entry("tempId", stringSchema()),
                        entry("parent", parentSchema(parentKindSchema())),
                        entry("originX", Map.of("type", "number")),
                        entry("originY", Map.of("type", "number")),
                        entry("angle", Map.of("type", "number")),
                        entry("scale", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry("reflectedX", Map.of("type", "boolean")),
                        entry("reflectedY", Map.of("type", "boolean")),
                        entry("fitPartIds", nonEmptyBoundedArray(stringSchema(), 128)),
                        entry("includeDescendantParts", booleanSchema()),
                        entry("paddingRatio", Map.of("type", "number", "minimum", 0, "maximum", 2)),
                        entry("pivotAnchorX", Map.of("type", "number")),
                        entry("pivotAnchorY", Map.of("type", "number"))),
                List.of("operation", "kind", "name"));
    }

    private static Map<String, Object> parentSchema(final Map<String, Object> kind) {
        return McpSchemas.object(linked(entry("kind", kind), entry("id", stringSchema())), List.of("kind", "id"));
    }

    private static Map<String, Object> modelObjectKindSchema() {
        return enumSchema(List.of("part", "art_mesh", "warp_deformer", "rotation_deformer"));
    }

    private static Map<String, Object> parentKindSchema() {
        return enumSchema(List.of("part", "warp_deformer", "rotation_deformer"));
    }

    private static Map<String, Object> resource(final String uri, final String title, final String description) {
        return linked(
                entry("uri", uri),
                entry("name", title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-')),
                entry("title", title),
                entry("description", description),
                entry("mimeType", "application/json"));
    }

    private static Map<String, Object> pointArraySchema(final int minimumItems) {
        return linked(
                entry("type", "array"),
                entry("minItems", minimumItems),
                entry(
                        "items",
                        McpSchemas.object(
                                linked(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))),
                                List.of("x", "y"))));
    }

    private static Map<String, Object> stringSchema() {
        return Map.of("type", "string", "minLength", 1, "maxLength", 256);
    }

    private static boolean optionalBoolean(
            final Map<String, Object> values, final String key, final boolean defaultValue) {
        if (!values.containsKey(key) || values.get(key) == null) return defaultValue;
        if (!(values.get(key) instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
    }

    private static String requiredString(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return text;
    }

    private static Map<String, Object> object(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        return stringMap(raw, label);
    }

    private static List<Object> array(final Object value, final String label) {
        if (!(value instanceof List<?> values)) {
            throw new IllegalArgumentException(label + " must be an array");
        }
        return new ArrayList<>(values);
    }

    private static Map<String, Object> stringMap(final Map<?, ?> raw, final String label) {
        final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " contains a non-string key");
            }
            values.put(key, entry.getValue());
        }
        return values;
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final java.util.Set<String> names = java.util.Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) {
                throw new IllegalArgumentException("unknown argument: " + key);
            }
        }
    }
}
