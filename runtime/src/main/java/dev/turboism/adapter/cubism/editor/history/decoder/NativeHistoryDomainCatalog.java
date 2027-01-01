package dev.turboism.adapter.cubism.editor.history.decoder;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.runtime.json.RuntimeJsonFields;
import dev.turboism.sdk.cubism.event.CubismOperation;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable JSON-driven catalog of Cubism 5 and Animation history targets, properties,
 * and semantic operation mappings.
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/editor-history-domains.json}. Fails
 * closed to an empty catalog if the resource cannot be parsed so runtime history decoding never
 * throws on startup.</p>
 */
public final class NativeHistoryDomainCatalog {

    private static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/editor-history-domains.json";
    private static final NativeHistoryDomainCatalog INSTANCE = load();

    private final List<TargetRule> targets;
    private final List<ListTargetRule> listTargets;
    private final Map<String, TargetRule> targetsByType;
    private final List<PropertyRule> properties;
    private final Map<PropertyKey, CubismOperation> operations;
    private final Map<String, String> propertyAliases;

    private NativeHistoryDomainCatalog(
            final List<TargetRule> targets,
            final List<ListTargetRule> listTargets,
            final List<PropertyRule> properties,
            final Map<String, String> propertyAliases) {
        this.targets = List.copyOf(targets);
        this.listTargets = List.copyOf(listTargets);
        final Map<String, TargetRule> byType = new HashMap<>();
        for (final TargetRule rule : targets) {
            byType.putIfAbsent(rule.targetType(), rule);
        }
        this.targetsByType = Collections.unmodifiableMap(byType);
        this.properties = List.copyOf(properties);
        final Map<PropertyKey, CubismOperation> ops = new HashMap<>();
        for (final PropertyRule rule : properties) {
            ops.put(new PropertyKey(rule.targetType(), rule.property()), rule.operation());
        }
        this.operations = Collections.unmodifiableMap(ops);
        this.propertyAliases = Map.copyOf(propertyAliases);
    }

    /**
     * Returns the singleton catalog loaded from the bundled JSON resource.
     *
     * @return the immutable domain catalog instance
     */
    public static NativeHistoryDomainCatalog instance() {
        return INSTANCE;
    }

    /** Returns all JSON-configured domain target rules. */
    List<TargetRule> targets() {
        return targets;
    }

    /** Returns all JSON-configured domain list-element target rules. */
    List<ListTargetRule> listTargets() {
        return listTargets;
    }

    /** Looks up the default property name for a projected domain target type. */
    Optional<String> defaultPropertyFor(final String targetType) {
        final TargetRule rule = targetsByType.get(targetType);
        return rule == null ? Optional.empty() : Optional.of(rule.defaultProperty());
    }

    /** Returns all JSON-configured domain property descriptors. */
    List<PropertyRule> properties() {
        return properties;
    }

    /**
     * Resolves the typed {@link CubismOperation} for a domain {@code (targetType, property)} pair.
     *
     * @param targetType the projected history target type
     * @param property the canonical history property name
     * @return the mapped {@link CubismOperation}, or empty when unmapped
     */
    public Optional<CubismOperation> operationFor(final String targetType, final String property) {
        return Optional.ofNullable(operations.get(new PropertyKey(targetType, property)));
    }

    /** Returns additional normalized property aliases admitted for {@link PropertyUndoDecoder}. */
    Map<String, String> propertyAliases() {
        return propertyAliases;
    }

    /** Resolves the required selector alias set for a JSON feature group name. */
    static Set<String> requiredAliasesForFeatureGroup(final String featureGroup) {
        return switch (featureGroup) {
            case "PHYSICS" -> EditorHistorySemanticSelectorContract.PHYSICS_DOMAIN_REQUIRED_ALIASES;
            case "MOTION_SYNC" -> EditorHistorySemanticSelectorContract.MOTION_SYNC_DOMAIN_REQUIRED_ALIASES;
            case "EFFECT_PARAMETER_GROUPS" ->
                EditorHistorySemanticSelectorContract.EFFECT_PARAMETER_GROUPS_DOMAIN_REQUIRED_ALIASES;
            case "DEFORM_PATH" -> EditorHistorySemanticSelectorContract.DEFORM_PATH_DOMAIN_REQUIRED_ALIASES;
            case "BLEND_SHAPE" -> EditorHistorySemanticSelectorContract.BLEND_SHAPE_DOMAIN_REQUIRED_ALIASES;
            case "AUTO_YURE_EXTENSION" ->
                EditorHistorySemanticSelectorContract.AUTO_YURE_EXTENSION_DOMAIN_REQUIRED_ALIASES;
            case "ROTATE_3D" -> EditorHistorySemanticSelectorContract.ROTATE_3D_DOMAIN_REQUIRED_ALIASES;
            case "ANIMATION" -> EditorHistorySemanticSelectorContract.ANIMATION_DOMAIN_REQUIRED_ALIASES;
            case "MESH_EDITOR" -> EditorHistorySemanticSelectorContract.MESH_EDITOR_DOMAIN_REQUIRED_ALIASES;
            case "MODELING_GUIDES" -> EditorHistorySemanticSelectorContract.MODELING_GUIDES_DOMAIN_REQUIRED_ALIASES;
            case "PARAMETER_CONTROLLER" ->
                EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES;
            case "EXTENDED_INTERPOLATION" ->
                EditorHistorySemanticSelectorContract.EXTENDED_INTERPOLATION_DOMAIN_REQUIRED_ALIASES;
            case "CANVAS" -> EditorHistorySemanticSelectorContract.CANVAS_DOMAIN_REQUIRED_ALIASES;
            case "BLEND_SHAPE_CONSTRAINT" ->
                EditorHistorySemanticSelectorContract.BLEND_SHAPE_CONSTRAINT_DOMAIN_REQUIRED_ALIASES;
            case "ART_PATH_BINDING" -> EditorHistorySemanticSelectorContract.ART_PATH_BINDING_DOMAIN_REQUIRED_ALIASES;
            case "MODEL_VIEWER" -> EditorHistorySemanticSelectorContract.MODEL_VIEWER_DOMAIN_REQUIRED_ALIASES;
            case "MOTION_SYNC_EXTENDED" ->
                EditorHistorySemanticSelectorContract.MOTION_SYNC_EXTENDED_DOMAIN_REQUIRED_ALIASES;
            case "TEXTURE_RESOURCES" -> EditorHistorySemanticSelectorContract.TEXTURE_RESOURCES_DOMAIN_REQUIRED_ALIASES;
            case "PARAMETER_SET" -> EditorHistorySemanticSelectorContract.PARAMETER_SET_DOMAIN_REQUIRED_ALIASES;
            case "TEMPORARY_HANDLER" -> EditorHistorySemanticSelectorContract.TEMPORARY_HANDLER_DOMAIN_REQUIRED_ALIASES;
            case "WARP_BEZIER_EXTENSION" ->
                EditorHistorySemanticSelectorContract.WARP_BEZIER_EXTENSION_DOMAIN_REQUIRED_ALIASES;
            case "MESH_GENERATE_SETTING" ->
                EditorHistorySemanticSelectorContract.MESH_GENERATE_SETTING_DOMAIN_REQUIRED_ALIASES;
            case "ANIMATION_PARAMETER_BOOKMARK" ->
                EditorHistorySemanticSelectorContract.ANIMATION_PARAMETER_BOOKMARK_REQUIRED_ALIASES;
            default -> Set.of();
        };
    }

    private static NativeHistoryDomainCatalog load() {
        try (InputStream stream = NativeHistoryDomainCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return empty();
            }
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            final List<TargetRule> targets = new ArrayList<>();
            for (final JsonNode node : root.path("targets")) {
                targets.add(new TargetRule(
                        text(node, "targetType"),
                        text(node, "classAlias"),
                        optionalBoolean(node, "matchSubtypes"),
                        text(node, "featureGroup"),
                        IdStrategy.valueOf(text(node, "idStrategy")),
                        optionalText(node, "idAlias"),
                        optionalText(node, "idValueAlias"),
                        optionalText(node, "nameAlias"),
                        optionalText(node, "ownerAlias"),
                        text(node, "fallbackId"),
                        text(node, "defaultProperty"),
                        parseSummaryFields(node)));
            }
            final List<ListTargetRule> listTargets = new ArrayList<>();
            for (final JsonNode node : root.path("listTargets")) {
                listTargets.add(new ListTargetRule(
                        text(node, "targetType"),
                        text(node, "classAlias"),
                        optionalBoolean(node, "matchSubtypes"),
                        text(node, "featureGroup"),
                        IdStrategy.valueOf(text(node, "idStrategy")),
                        optionalText(node, "idAlias"),
                        optionalText(node, "idValueAlias"),
                        optionalText(node, "nameAlias"),
                        optionalText(node, "ownerAlias"),
                        text(node, "fallbackId"),
                        text(node, "defaultProperty"),
                        CubismOperation.valueOf(text(node, "operation")),
                        parseSummaryFields(node)));
            }
            final List<PropertyRule> properties = new ArrayList<>();
            for (final JsonNode node : root.path("properties")) {
                properties.add(new PropertyRule(
                        text(node, "targetType"),
                        text(node, "property"),
                        SemanticHistoryOperationCatalog.ValueKind.valueOf(text(node, "valueKind")),
                        CubismOperation.valueOf(text(node, "operation"))));
            }
            final Map<String, String> propertyAliases = new HashMap<>();
            root.path("propertyAliases")
                    .fields()
                    .forEachRemaining(entry -> propertyAliases.put(
                            entry.getKey().toLowerCase(Locale.ROOT),
                            entry.getValue().asText()));
            return new NativeHistoryDomainCatalog(targets, listTargets, properties, propertyAliases);
        } catch (IOException | RuntimeException ignored) {
            return empty();
        }
    }

    private static List<SummaryField> parseSummaryFields(final JsonNode node) {
        final List<SummaryField> summaryFields = new ArrayList<>();
        for (final JsonNode fieldNode : node.path("summaryFields")) {
            summaryFields.add(new SummaryField(
                    text(fieldNode, "valueToken"), text(fieldNode, "alias"), optionalText(fieldNode, "valueAlias")));
        }
        return List.copyOf(summaryFields);
    }

    private static NativeHistoryDomainCatalog empty() {
        return new NativeHistoryDomainCatalog(List.of(), List.of(), List.of(), Map.of());
    }

    private static String text(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required text field: " + field);
        }
        return value.asText();
    }

    private static Optional<String> optionalText(final JsonNode node, final String field) {
        return RuntimeJsonFields.optionalNonBlankText(node, field);
    }

    private static boolean optionalBoolean(final JsonNode node, final String field) {
        return RuntimeJsonFields.optionalBoolean(node, field, false, IllegalArgumentException::new);
    }

    /** Strategy for extracting a non-empty subject identifier from a verified domain source object. */
    enum IdStrategy {
        ID_VALUE,
        GUID_VALUE,
        DELEGATE_GUID_VALUE,
        OWNER_CONTROLLABLE,
        NAME_OR_FALLBACK,
        SINGLETON
    }

    /** One JSON-configured read-only field used to summarize a domain snapshot. */
    record SummaryField(String valueToken, String alias, Optional<String> valueAlias) {}

    /**
     * Returns whether {@code candidate} matches the given host class selector, using subtype
     * matching when {@code matchSubtypes} is {@code true} and exact class matching otherwise.
     */
    static boolean matchesClass(
            final VerifiedMemberResolver resolver,
            final String classAlias,
            final boolean matchSubtypes,
            final Object candidate) {
        if (candidate == null) {
            return false;
        }
        try {
            return HistoryDecoderRuntime.withHandles(
                    resolver,
                    handles -> matchSubtypes
                            ? handles.catalogClass(classAlias).isInstance(candidate)
                            : handles.isExactClass(classAlias, candidate));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** One JSON-configured target source projection rule. */
    record TargetRule(
            String targetType,
            String classAlias,
            boolean matchSubtypes,
            String featureGroup,
            IdStrategy idStrategy,
            Optional<String> idAlias,
            Optional<String> idValueAlias,
            Optional<String> nameAlias,
            Optional<String> ownerAlias,
            String fallbackId,
            String defaultProperty,
            List<SummaryField> summaryFields) {

        /**
         * Returns whether {@code candidate} matches this rule's host class selector, using subtype
         * matching when {@link #matchSubtypes()} is {@code true} and exact class matching otherwise.
         */
        boolean matches(final VerifiedMemberResolver resolver, final Object candidate) {
            return matchesClass(resolver, classAlias, matchSubtypes, candidate);
        }
    }

    /** One JSON-configured {@code ListUndo} domain element projection rule. */
    record ListTargetRule(
            String targetType,
            String classAlias,
            boolean matchSubtypes,
            String featureGroup,
            IdStrategy idStrategy,
            Optional<String> idAlias,
            Optional<String> idValueAlias,
            Optional<String> nameAlias,
            Optional<String> ownerAlias,
            String fallbackId,
            String defaultProperty,
            CubismOperation operation,
            List<SummaryField> summaryFields) {

        boolean matches(final VerifiedMemberResolver resolver, final Object candidate) {
            return matchesClass(resolver, classAlias, matchSubtypes, candidate);
        }

        TargetRule asTargetRule() {
            return new TargetRule(
                    targetType,
                    classAlias,
                    matchSubtypes,
                    featureGroup,
                    idStrategy,
                    idAlias,
                    idValueAlias,
                    nameAlias,
                    ownerAlias,
                    fallbackId,
                    defaultProperty,
                    summaryFields);
        }
    }

    /** One JSON-configured domain property descriptor and operation mapping. */
    record PropertyRule(
            String targetType,
            String property,
            SemanticHistoryOperationCatalog.ValueKind valueKind,
            CubismOperation operation) {}

    private record PropertyKey(String targetType, String property) {}
}
