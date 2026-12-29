package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;

import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeleteImpactCategory;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeleteImpactItem;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeleteStatus;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceDirection;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceEdge;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceNode;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceNodeKind;
import dev.turboism.sdk.cubism.model.relations.ModelReferencePage;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceQuery;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceRole;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Shared parsing, JSON projection, and JSON Schema helpers for delete previews and relation graphs. */
public final class McpReferenceGraphSupport {

    private static final List<String> OBJECT_KIND_VALUES =
            List.of("part", "art_mesh", "warp_deformer", "rotation_deformer", "glue", "art_path", "alias");
    private static final List<String> NODE_KIND_VALUES = List.of(
            "part",
            "art_mesh",
            "warp_deformer",
            "rotation_deformer",
            "glue",
            "art_path",
            "alias",
            "parameter",
            "physics_group");
    private static final List<String> POLICY_VALUES = List.of("reject_referenced", "cascade", "reflect_to_children");
    private static final List<String> STATUS_VALUES = List.of(
            wireStatus(ModelObjectDeleteStatus.READY),
            wireStatus(ModelObjectDeleteStatus.NEEDS_CONFIRMATION),
            wireStatus(ModelObjectDeleteStatus.BLOCKED));
    private static final List<String> DIRECTION_VALUES = List.of("incoming", "outgoing", "both");
    private static final List<String> ROLE_VALUES = List.of(
            "hierarchy_parent",
            "clip_mask",
            "glue_target",
            "parameter_binding",
            "physics_input",
            "physics_output",
            "alias_target");
    private static final List<String> CATEGORY_VALUES =
            List.of("removed", "clip_mask", "glue", "physics", "parameter_binding");

    private McpReferenceGraphSupport() {}

    /**
     * Parses a wire model-object kind name into {@link ModelObjectKind}.
     *
     * @param raw wire kind string
     * @return the parsed model object kind
     */
    public static ModelObjectKind parseObjectKind(final String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("kind must be a non-blank string");
        }
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "part" -> ModelObjectKind.PART;
            case "art_mesh" -> ModelObjectKind.ART_MESH;
            case "warp_deformer" -> ModelObjectKind.WARP_DEFORMER;
            case "rotation_deformer" -> ModelObjectKind.ROTATION_DEFORMER;
            case "glue" -> ModelObjectKind.GLUE;
            case "art_path" -> ModelObjectKind.ART_PATH;
            case "alias" -> ModelObjectKind.ALIAS;
            default -> throw new IllegalArgumentException("Unsupported model object kind: " + raw);
        };
    }

    /**
     * Parses a wire reference-node kind name into {@link ModelReferenceNodeKind}.
     *
     * @param raw wire node kind string
     * @return the parsed reference node kind
     */
    public static ModelReferenceNodeKind parseNodeKind(final String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("kind must be a non-blank string");
        }
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "part" -> ModelReferenceNodeKind.PART;
            case "art_mesh" -> ModelReferenceNodeKind.ART_MESH;
            case "warp_deformer" -> ModelReferenceNodeKind.WARP_DEFORMER;
            case "rotation_deformer" -> ModelReferenceNodeKind.ROTATION_DEFORMER;
            case "glue" -> ModelReferenceNodeKind.GLUE;
            case "art_path" -> ModelReferenceNodeKind.ART_PATH;
            case "alias" -> ModelReferenceNodeKind.ALIAS;
            case "parameter" -> ModelReferenceNodeKind.PARAMETER;
            case "physics_group" -> ModelReferenceNodeKind.PHYSICS_GROUP;
            default -> throw new IllegalArgumentException("Unsupported reference node kind: " + raw);
        };
    }

    /**
     * Parses an optional wire delete policy name into {@link ModelObjectDeletePolicy}.
     *
     * @param raw raw argument value (may be null)
     * @param defaultPolicy fallback policy when {@code raw} is null
     * @return the parsed delete policy
     */
    public static ModelObjectDeletePolicy parsePolicy(final Object raw, final ModelObjectDeletePolicy defaultPolicy) {
        if (raw == null) {
            return defaultPolicy;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("policy must be a non-blank string");
        }
        return switch (text.strip().toLowerCase(Locale.ROOT)) {
            case "reject_referenced" -> ModelObjectDeletePolicy.REJECT_REFERENCED;
            case "cascade" -> ModelObjectDeletePolicy.CASCADE;
            case "reflect_to_children" -> ModelObjectDeletePolicy.REFLECT_TO_CHILDREN;
            default -> throw new IllegalArgumentException("Unsupported delete policy: " + text);
        };
    }

    /**
     * Parses an optional wire traversal direction into {@link ModelReferenceDirection}.
     *
     * @param raw raw argument value (may be null, defaults to {@code BOTH})
     * @return the parsed direction
     */
    public static ModelReferenceDirection parseDirection(final Object raw) {
        if (raw == null) {
            return ModelReferenceDirection.BOTH;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("direction must be incoming, outgoing, or both");
        }
        return switch (text.strip().toLowerCase(Locale.ROOT)) {
            case "incoming" -> ModelReferenceDirection.INCOMING;
            case "outgoing" -> ModelReferenceDirection.OUTGOING;
            case "both" -> ModelReferenceDirection.BOTH;
            default -> throw new IllegalArgumentException("direction must be incoming, outgoing, or both: " + text);
        };
    }

    /**
     * Parses an optional list of wire role names into a set of {@link ModelReferenceRole}.
     *
     * @param raw raw argument value (may be null)
     * @return immutable set of parsed roles (empty when unfiltered)
     */
    public static Set<ModelReferenceRole> parseRoles(final Object raw) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("roles must be an array of role strings");
        }
        final EnumSet<ModelReferenceRole> result = EnumSet.noneOf(ModelReferenceRole.class);
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("roles entries must be non-blank strings");
            }
            result.add(parseRole(text));
        }
        return Set.copyOf(result);
    }

    /**
     * Parses an optional list of wire category names into a set of
     * {@link ModelObjectDeleteImpactCategory}.
     *
     * @param raw raw argument value (may be null)
     * @return immutable set of parsed impact categories (empty when unfiltered)
     */
    public static Set<ModelObjectDeleteImpactCategory> parseCategories(final Object raw) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("categories must be an array of category strings");
        }
        final EnumSet<ModelObjectDeleteImpactCategory> result = EnumSet.noneOf(ModelObjectDeleteImpactCategory.class);
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("categories entries must be non-blank strings");
            }
            result.add(parseCategory(text));
        }
        return Set.copyOf(result);
    }

    /**
     * Parses an optional pagination cursor argument.
     *
     * @param raw raw argument value (may be null)
     * @return optional stripped cursor string
     */
    public static Optional<String> parseCursor(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("cursor must be a non-blank string");
        }
        return Optional.of(text.strip());
    }

    /**
     * Parses an optional page size limit argument.
     *
     * @param raw raw argument value (may be null)
     * @return parsed limit, defaulting to {@link ModelReferenceQuery#DEFAULT_LIMIT}
     */
    public static int parseLimit(final Object raw) {
        if (raw == null) {
            return ModelReferenceQuery.DEFAULT_LIMIT;
        }
        final int value;
        if (raw instanceof Integer i) {
            value = i;
        } else if (raw instanceof Long l) {
            if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("limit out of integer range");
            }
            value = l.intValue();
        } else if (raw instanceof BigDecimal decimal) {
            try {
                value = decimal.intValueExact();
            } catch (ArithmeticException invalid) {
                throw new IllegalArgumentException("limit must be an exact integer", invalid);
            }
        } else if (raw instanceof Number number) {
            final double d = number.doubleValue();
            if (!Double.isFinite(d) || d != Math.rint(d)) {
                throw new IllegalArgumentException("limit must be an integer");
            }
            value = (int) d;
        } else {
            throw new IllegalArgumentException("limit must be an integer");
        }
        if (value < 1 || value > ModelReferenceQuery.MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + ModelReferenceQuery.MAX_LIMIT);
        }
        return value;
    }

    /**
     * Projects a {@link ModelObjectDeletePreview} into JSON-compatible map entries.
     *
     * @param preview the SDK delete preview
     * @return ordered map of wire fields
     */
    public static Map<String, Object> projectDeletePreview(final ModelObjectDeletePreview preview) {
        final LinkedHashMap<String, Object> counts = new LinkedHashMap<>();
        for (ModelObjectDeleteImpactCategory category : ModelObjectDeleteImpactCategory.values()) {
            counts.put(wireCategory(category), preview.countsByCategory().getOrDefault(category, 0));
        }
        final List<Map<String, Object>> items = preview.items().stream()
                .map(McpReferenceGraphSupport::projectImpactItem)
                .toList();
        return linked(
                entry(
                        "target",
                        linked(
                                entry("kind", wireObjectKind(preview.target().kind())),
                                entry("id", preview.target().id()))),
                entry("targetName", preview.targetName()),
                entry("policy", wirePolicy(preview.policy())),
                entry("status", wireStatus(preview.status())),
                entry("blockReasons", preview.blockReasons()),
                entry("countsByCategory", counts),
                entry("totalImpactCount", preview.totalImpactCount()),
                entry("items", items),
                entry("nextCursor", preview.nextCursor().orElse(null)),
                entry("unavailableExtractors", preview.unavailableExtractors()));
    }

    /**
     * Projects a {@link ModelReferencePage} into JSON-compatible map entries.
     *
     * @param page the SDK relation page
     * @return ordered map of wire fields
     */
    public static Map<String, Object> projectRelationPage(final ModelReferencePage page) {
        final LinkedHashMap<String, Object> counts = new LinkedHashMap<>();
        for (ModelReferenceRole role : ModelReferenceRole.values()) {
            final int count = page.countsByRole().getOrDefault(role, 0);
            if (count > 0) {
                counts.put(wireRole(role), count);
            }
        }
        final List<String> roleFilter = page.roleFilter().stream()
                .map(McpReferenceGraphSupport::wireRole)
                .sorted()
                .toList();
        final List<Map<String, Object>> edges =
                page.edges().stream().map(McpReferenceGraphSupport::projectEdge).toList();
        return linked(
                entry("subject", projectNode(page.subject())),
                entry("direction", wireDirection(page.direction())),
                entry("roleFilter", roleFilter),
                entry("totalCount", page.totalCount()),
                entry("countsByRole", counts),
                entry("edges", edges),
                entry("nextCursor", page.nextCursor().orElse(null)),
                entry("unavailableExtractors", page.unavailableExtractors()));
    }

    // ---- JSON Schemas -------------------------------------------------------

    /**
     * Schema for model-object kinds accepted by {@code preview_delete}.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> objectKindSchema() {
        return enumSchema(OBJECT_KIND_VALUES);
    }

    /**
     * Schema for reference-graph node kinds accepted by {@code relations}.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> nodeKindSchema() {
        return enumSchema(NODE_KIND_VALUES);
    }

    /**
     * Schema for delete policy enum values.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> policySchema() {
        return enumSchema(POLICY_VALUES);
    }

    /**
     * Schema for traversal direction enum values.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> directionSchema() {
        return enumSchema(DIRECTION_VALUES);
    }

    /**
     * Schema for role filter array.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> rolesArraySchema() {
        return linked(
                entry("type", "array"), entry("maxItems", ROLE_VALUES.size()), entry("items", enumSchema(ROLE_VALUES)));
    }

    /**
     * Schema for impact category filter array.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> categoriesArraySchema() {
        return linked(
                entry("type", "array"),
                entry("maxItems", CATEGORY_VALUES.size()),
                entry("items", enumSchema(CATEGORY_VALUES)));
    }

    /**
     * Schema for pagination cursor string.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> cursorSchema() {
        return Map.of("type", "string", "minLength", 1, "maxLength", 64);
    }

    /**
     * Schema for nullable pagination cursor in output payloads.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> nullableCursorSchema() {
        return linked(entry("oneOf", List.of(cursorSchema(), Map.of("type", "null"))));
    }

    /**
     * Schema for bounded pagination limit integer.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> limitSchema() {
        return Map.of("type", "integer", "minimum", 1, "maximum", ModelReferenceQuery.MAX_LIMIT);
    }

    /**
     * Output schema for a delete-preview response with the given {@code operationName}.
     *
     * @param operationName constant operation name (e.g. {@code "preview_delete"} or {@code "preview_remove"})
     * @return JSON schema map
     */
    public static Map<String, Object> deletePreviewOutputSchema(final String operationName) {
        final LinkedHashMap<String, Object> countProps = new LinkedHashMap<>();
        for (String category : CATEGORY_VALUES) {
            countProps.put(category, Map.of("type", "integer", "minimum", 0));
        }
        return object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry("operation", linked(entry("type", "string"), entry("const", operationName))),
                        entry("state", McpExpectedState.schema()),
                        entry(
                                "target",
                                object(
                                        linked(
                                                entry("kind", objectKindSchema()),
                                                entry(
                                                        "id",
                                                        Map.of("type", "string", "minLength", 1, "maxLength", 256))),
                                        List.of("kind", "id"))),
                        entry("targetName", Map.of("type", "string")),
                        entry("policy", policySchema()),
                        entry("status", enumSchema(STATUS_VALUES)),
                        entry("blockReasons", array(Map.of("type", "string"))),
                        entry("countsByCategory", object(countProps, CATEGORY_VALUES)),
                        entry("totalImpactCount", Map.of("type", "integer", "minimum", 0)),
                        entry("items", array(impactItemSchema())),
                        entry("nextCursor", nullableCursorSchema()),
                        entry("unavailableExtractors", array(Map.of("type", "string")))),
                List.of(
                        "ok",
                        "operation",
                        "state",
                        "target",
                        "targetName",
                        "policy",
                        "status",
                        "blockReasons",
                        "countsByCategory",
                        "totalImpactCount",
                        "items",
                        "nextCursor",
                        "unavailableExtractors"));
    }

    /**
     * Output schema for a bidirectional relation query response.
     *
     * @return JSON schema map
     */
    public static Map<String, Object> relationsOutputSchema() {
        final LinkedHashMap<String, Object> roleCountProps = new LinkedHashMap<>();
        for (String role : ROLE_VALUES) {
            roleCountProps.put(role, Map.of("type", "integer", "minimum", 0));
        }
        return object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry("operation", linked(entry("type", "string"), entry("const", "relations"))),
                        entry("state", McpExpectedState.schema()),
                        entry("subject", nodeSchema()),
                        entry("direction", directionSchema()),
                        entry("roleFilter", array(enumSchema(ROLE_VALUES))),
                        entry("totalCount", Map.of("type", "integer", "minimum", 0)),
                        entry("countsByRole", object(roleCountProps, List.of())),
                        entry("edges", array(edgeSchema())),
                        entry("nextCursor", nullableCursorSchema()),
                        entry("unavailableExtractors", array(Map.of("type", "string")))),
                List.of(
                        "ok",
                        "operation",
                        "state",
                        "subject",
                        "direction",
                        "roleFilter",
                        "totalCount",
                        "countsByRole",
                        "edges",
                        "nextCursor",
                        "unavailableExtractors"));
    }

    private static Map<String, Object> nodeSchema() {
        return object(
                linked(
                        entry("kind", nodeKindSchema()),
                        entry("id", Map.of("type", "string", "minLength", 1, "maxLength", 256)),
                        entry("name", Map.of("type", "string"))),
                List.of("kind", "id", "name"));
    }

    private static Map<String, Object> edgeSchema() {
        return object(
                linked(
                        entry("source", nodeSchema()),
                        entry("target", nodeSchema()),
                        entry("role", enumSchema(ROLE_VALUES)),
                        entry("detail", Map.of("type", "string"))),
                List.of("source", "target", "role", "detail"));
    }

    private static Map<String, Object> impactItemSchema() {
        return object(
                linked(
                        entry("category", enumSchema(CATEGORY_VALUES)),
                        entry("node", nodeSchema()),
                        entry("role", enumSchema(ROLE_VALUES)),
                        entry("reason", Map.of("type", "string"))),
                List.of("category", "node", "role", "reason"));
    }

    private static Map<String, Object> projectNode(final ModelReferenceNode node) {
        return linked(entry("kind", wireNodeKind(node.kind())), entry("id", node.id()), entry("name", node.name()));
    }

    private static Map<String, Object> projectEdge(final ModelReferenceEdge edge) {
        return linked(
                entry("source", projectNode(edge.source())),
                entry("target", projectNode(edge.target())),
                entry("role", wireRole(edge.role())),
                entry("detail", edge.detail()));
    }

    private static Map<String, Object> projectImpactItem(final ModelObjectDeleteImpactItem item) {
        return linked(
                entry("category", wireCategory(item.category())),
                entry("node", projectNode(item.node())),
                entry("role", wireRole(item.role())),
                entry("reason", item.reason()));
    }

    private static ModelReferenceRole parseRole(final String raw) {
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "hierarchy_parent" -> ModelReferenceRole.HIERARCHY_PARENT;
            case "clip_mask" -> ModelReferenceRole.CLIP_MASK;
            case "glue_target" -> ModelReferenceRole.GLUE_TARGET;
            case "parameter_binding" -> ModelReferenceRole.PARAMETER_BINDING;
            case "physics_input" -> ModelReferenceRole.PHYSICS_INPUT;
            case "physics_output" -> ModelReferenceRole.PHYSICS_OUTPUT;
            case "alias_target" -> ModelReferenceRole.ALIAS_TARGET;
            default -> throw new IllegalArgumentException("Unsupported reference role: " + raw);
        };
    }

    private static ModelObjectDeleteImpactCategory parseCategory(final String raw) {
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "removed" -> ModelObjectDeleteImpactCategory.REMOVED;
            case "clip_mask" -> ModelObjectDeleteImpactCategory.CLIP_MASK;
            case "glue" -> ModelObjectDeleteImpactCategory.GLUE;
            case "physics" -> ModelObjectDeleteImpactCategory.PHYSICS;
            case "parameter_binding" -> ModelObjectDeleteImpactCategory.PARAMETER_BINDING;
            default -> throw new IllegalArgumentException("Unsupported delete impact category: " + raw);
        };
    }

    private static String wireObjectKind(final ModelObjectKind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }

    private static String wireNodeKind(final ModelReferenceNodeKind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }

    private static String wirePolicy(final ModelObjectDeletePolicy policy) {
        return policy.name().toLowerCase(Locale.ROOT);
    }

    private static String wireStatus(final ModelObjectDeleteStatus status) {
        return switch (status) {
            case READY -> "READY";
            case NEEDS_CONFIRMATION -> "NEEDS_CONFIRMATION";
            case BLOCKED -> "BLOCKED";
        };
    }

    private static String wireDirection(final ModelReferenceDirection direction) {
        return direction.name().toLowerCase(Locale.ROOT);
    }

    private static String wireRole(final ModelReferenceRole role) {
        return role.name().toLowerCase(Locale.ROOT);
    }

    private static String wireCategory(final ModelObjectDeleteImpactCategory category) {
        return category.name().toLowerCase(Locale.ROOT);
    }
}
