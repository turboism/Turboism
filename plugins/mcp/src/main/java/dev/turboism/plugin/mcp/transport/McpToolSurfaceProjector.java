package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpHelpCatalog;
import dev.turboism.plugin.mcp.support.McpHelpSnapshotCodec;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Event-driven projector and unwrapper for session-scoped MCP tool surfaces.
 *
 * <p>Owns portable alias resolution, {@code minimal}/{@code grouped}/{@code flat} catalog
 * projections, dynamic domain family tool generation ({@code turboism.family.<domain>}),
 * on-demand meta-discovery tools ({@code turboism.catalog.*}), and pre-dispatch unwrapping so
 * flat calls, family calls, and generic dispatch calls share one security, host-lane, and
 * write-idempotency boundary.</p>
 */
final class McpToolSurfaceProjector {

    static final String CATALOG_LIST_OPERATIONS = "turboism.catalog.list_operations";
    static final String CATALOG_GET_OPERATION = "turboism.catalog.get_operation";
    static final String CATALOG_SEARCH = "turboism.catalog.search";
    static final String CATALOG_GET_GUIDE_SECTION = "turboism.catalog.get_guide_section";
    static final String CATALOG_CALL = "turboism.catalog.call";
    static final String FAMILY_PREFIX = "turboism.family.";

    private static final String TOOL_NAME = "name";
    private static final String METHOD = "method";
    private static final String PARAMS = "params";
    private static final String CALL = "tools/call";
    private static final String ARGUMENTS = "arguments";
    private static final String OP = "op";
    private static final String REQUEST = "request";
    private static final String OPERATION = "operation";
    private static final char NAMESPACE_SEPARATOR = '.';
    private static final char PORTABLE_SEPARATOR = '_';
    private static final int DEFAULT_LIST_LIMIT = 50;
    private static final int MAX_LIST_LIMIT = 256;
    private static final int MAX_FIELD_DESCRIPTION_LENGTH = 160;

    private static final Set<String> CORE_READ_TOOLS = Set.of(
            "turboism.capabilities.read",
            "turboism.documents.read",
            "turboism.model_objects.read",
            "turboism.drawables.read",
            "turboism.parameters.structure.read",
            "turboism.history.read",
            "turboism.validation.check");

    private static final Set<String> GROUPED_CORE_WRITE_TOOLS = Set.of("turboism.transaction.execute");

    private static final Set<String> META_TOOL_NAMES = Set.of(
            CATALOG_LIST_OPERATIONS, CATALOG_GET_OPERATION, CATALOG_SEARCH, CATALOG_GET_GUIDE_SECTION, CATALOG_CALL);

    private final McpToolDispatcher tools;
    private final List<ToolEntry> entries;
    private final Map<String, ToolEntry> byName;
    private final Map<String, List<ToolEntry>> byDomain;
    private final Map<String, Map<String, String>> familyOpsByToolName;
    private final Map<String, String> portableNames;
    private final List<Map<String, Object>> metaDefinitions;
    private final McpHelpCatalog helpCatalog;
    private final ConcurrentHashMap<ProjectionKey, List<Map<String, Object>>> projectionCache =
            new ConcurrentHashMap<>();

    McpToolSurfaceProjector(final McpToolDispatcher tools) {
        this.tools = Objects.requireNonNull(tools, "tools");
        final List<Map<String, Object>> rawDefinitions = tools.definitions();
        final ArrayList<ToolEntry> orderedEntries = new ArrayList<>(rawDefinitions.size());
        final LinkedHashMap<String, ToolEntry> indexedByName = new LinkedHashMap<>();
        final LinkedHashMap<String, ArrayList<ToolEntry>> groupedByDomain = new LinkedHashMap<>();
        final LinkedHashMap<String, String> aliases = new LinkedHashMap<>();

        for (final Map<String, Object> definition : rawDefinitions) {
            final String name = (String) definition.get(TOOL_NAME);
            final String alias = toPortable(name);
            if (aliases.putIfAbsent(alias, name) != null) {
                throw new IllegalArgumentException("Ambiguous portable tool name: " + alias);
            }
            final McpRegisteredTool registration = tools.registration(name);
            final ToolEntry entry = new ToolEntry(name, alias, registration.domain(), registration, definition);
            orderedEntries.add(entry);
            indexedByName.put(name, entry);
            groupedByDomain
                    .computeIfAbsent(entry.domain(), ignored -> new ArrayList<>())
                    .add(entry);
        }

        final List<Map<String, Object>> builtMeta = List.of(
                listOperationsDefinition(),
                getOperationDefinition(),
                McpHelpMetaTools.searchDefinition(),
                McpHelpMetaTools.getGuideSectionDefinition(),
                catalogCallDefinition());
        for (final Map<String, Object> metaDef : builtMeta) {
            final String name = (String) metaDef.get(TOOL_NAME);
            final String alias = toPortable(name);
            if (aliases.putIfAbsent(alias, name) != null) {
                throw new IllegalArgumentException("Ambiguous portable tool name: " + alias);
            }
        }

        final LinkedHashMap<String, List<ToolEntry>> frozenByDomain = new LinkedHashMap<>();
        final LinkedHashMap<String, Map<String, String>> builtFamilyOps = new LinkedHashMap<>();
        for (final Map.Entry<String, ArrayList<ToolEntry>> domainEntry : groupedByDomain.entrySet()) {
            final String domain = domainEntry.getKey();
            final List<ToolEntry> domainTools = List.copyOf(domainEntry.getValue());
            frozenByDomain.put(domain, domainTools);

            final String familyToolName = FAMILY_PREFIX + domain;
            final String familyAlias = toPortable(familyToolName);
            if (aliases.putIfAbsent(familyAlias, familyToolName) != null) {
                throw new IllegalArgumentException("Ambiguous portable tool name: " + familyAlias);
            }
            final LinkedHashMap<String, String> opMap = new LinkedHashMap<>();
            for (final ToolEntry toolEntry : domainTools) {
                final String op = shortOperationName(domain, toolEntry.name());
                if (opMap.putIfAbsent(op, toolEntry.name()) != null) {
                    opMap.put(toolEntry.name(), toolEntry.name());
                }
            }
            builtFamilyOps.put(familyToolName, Collections.unmodifiableMap(opMap));
        }

        this.entries = List.copyOf(orderedEntries);
        this.byName = Collections.unmodifiableMap(indexedByName);
        this.byDomain = Collections.unmodifiableMap(frozenByDomain);
        this.familyOpsByToolName = Collections.unmodifiableMap(builtFamilyOps);
        this.portableNames = Map.copyOf(aliases);
        this.metaDefinitions = builtMeta;
        this.helpCatalog = McpHelpMetaTools.buildHelpCatalog(buildOperationSpecs(this.entries));
    }

    McpHelpCatalog helpCatalog() {
        return helpCatalog;
    }

    static boolean isMetaDiscoveryTool(final String name) {
        return CATALOG_LIST_OPERATIONS.equals(name)
                || CATALOG_GET_OPERATION.equals(name)
                || CATALOG_SEARCH.equals(name)
                || CATALOG_GET_GUIDE_SECTION.equals(name);
    }

    static boolean isCatalogCallTool(final String name) {
        return CATALOG_CALL.equals(name);
    }

    boolean isFamilyTool(final String name) {
        return familyOpsByToolName.containsKey(name);
    }

    /**
     * Resolves portable tool aliases and unwraps {@code turboism.family.<domain>} and
     * {@code turboism.catalog.call} invocations into their canonical underlying tool name and
     * arguments before authorization, read-only checks, host-lane admission, and write idempotency.
     */
    Map<String, ?> resolveRequest(final Map<String, ?> request, final boolean portable) {
        if (!CALL.equals(request.get(METHOD))
                || !(request.get(PARAMS) instanceof Map<?, ?> rawParams)
                || !(rawParams.get(TOOL_NAME) instanceof String rawName)) {
            return request;
        }
        final String canonicalName = portable ? portableNames.getOrDefault(rawName, rawName) : rawName;

        if (CATALOG_CALL.equals(canonicalName)) {
            final ResolvedTarget target = tryUnwrapCatalogCall(rawParams.get(ARGUMENTS), portable);
            if (target != null) {
                return rewriteToolCall(request, rawParams, target.name(), target.arguments());
            }
            return canonicalName.equals(rawName) ? request : rewriteToolName(request, rawParams, canonicalName);
        }

        final Map<String, String> familyOps = familyOpsByToolName.get(canonicalName);
        if (familyOps != null) {
            final ResolvedTarget target = tryUnwrapFamilyCall(familyOps, rawParams.get(ARGUMENTS));
            if (target != null) {
                return rewriteToolCall(request, rawParams, target.name(), target.arguments());
            }
            return canonicalName.equals(rawName) ? request : rewriteToolName(request, rawParams, canonicalName);
        }

        if (portable && !canonicalName.equals(rawName)) {
            return rewriteToolName(request, rawParams, canonicalName);
        }
        return request;
    }

    /**
     * Validates an unresolved {@code turboism.catalog.call} or {@code turboism.family.<domain>}
     * invocation and throws an actionable {@link IllegalArgumentException} describing the problem.
     */
    void rejectUnresolvedMetaOrFamilyCall(
            final String name, final Map<String, Object> arguments, final boolean portable) {
        if (CATALOG_CALL.equals(name)) {
            only(arguments, OPERATION, ARGUMENTS);
            final Object opValue = arguments.get(OPERATION);
            if (!(opValue instanceof String operation) || operation.isBlank()) {
                throw new IllegalArgumentException("operation is required for " + CATALOG_CALL);
            }
            final String resolved = resolveOperationName(operation.strip(), portable);
            if (META_TOOL_NAMES.contains(resolved) || resolved.startsWith(FAMILY_PREFIX)) {
                throw new IllegalArgumentException(CATALOG_CALL + " cannot invoke meta or family tool: " + resolved);
            }
            if (arguments.containsKey(ARGUMENTS)
                    && arguments.get(ARGUMENTS) != null
                    && !(arguments.get(ARGUMENTS) instanceof Map<?, ?>)) {
                throw new IllegalArgumentException("arguments must be an object");
            }
            throw new IllegalArgumentException("Unknown MCP tool: " + resolved);
        }
        final Map<String, String> familyOps = familyOpsByToolName.get(name);
        if (familyOps != null) {
            only(arguments, OP, REQUEST);
            final Object opValue = arguments.get(OP);
            if (!(opValue instanceof String op) || op.isBlank()) {
                throw new IllegalArgumentException("op is required for " + name);
            }
            if (!familyOps.containsKey(op.strip())) {
                throw new IllegalArgumentException("Unknown op '"
                        + op.strip()
                        + "' for "
                        + name
                        + " (valid ops: "
                        + String.join(", ", familyOps.keySet())
                        + ")");
            }
            if (arguments.containsKey(REQUEST)
                    && arguments.get(REQUEST) != null
                    && !(arguments.get(REQUEST) instanceof Map<?, ?>)) {
                throw new IllegalArgumentException("request must be an object");
            }
            throw new IllegalArgumentException("Invalid arguments for " + name);
        }
    }

    /**
     * Projects the session's visible {@code tools/list} definitions, cached per orthogonal policy key.
     */
    List<Map<String, Object>> listDefinitions(
            final McpSessionToolPolicy policy, final boolean readOnly, final boolean portable) {
        final ProjectionKey key = new ProjectionKey(policy.shape(), policy.scope(), readOnly, portable);
        return projectionCache.computeIfAbsent(key, this::computeProjection);
    }

    /** Executes {@code turboism.catalog.list_operations}. */
    Map<String, Object> listOperations(
            final Map<String, Object> arguments, final McpSessionToolPolicy policy, final boolean readOnly) {
        only(arguments, "domain", "query", "effect", "includeOutOfScope", "limit", "offset");
        final String domainFilter = optionalTrimmedString(arguments, "domain");
        final String queryFilter = optionalTrimmedString(arguments, "query");
        final String effectFilter = optionalTrimmedString(arguments, "effect");
        final boolean requestedOutOfScope = optionalBoolean(arguments, "includeOutOfScope", false);
        final boolean includeOutOfScope = requestedOutOfScope && !policy.strictScope();
        final int limit = optionalInt(arguments, "limit", DEFAULT_LIST_LIMIT, 1, MAX_LIST_LIMIT);
        final int offset = optionalInt(arguments, "offset", 0, 0, Integer.MAX_VALUE);

        final boolean effectiveReadOnly = readOnly || policy.scope() == McpCapabilityScope.READ_ONLY;
        final String lowerQuery = queryFilter == null ? null : queryFilter.toLowerCase(Locale.ROOT);
        final String lowerDomain = domainFilter == null ? null : domainFilter.toLowerCase(Locale.ROOT);

        final ArrayList<Map<String, Object>> matched = new ArrayList<>();
        final LinkedHashSet<String> matchedDomains = new LinkedHashSet<>();
        for (final ToolEntry entry : entries) {
            if (effectiveReadOnly && entry.registration().effect() != McpOperationEffect.READ) {
                continue;
            }
            final boolean inScope = policy.scope().matches(entry.registration());
            if (!inScope && !includeOutOfScope) {
                continue;
            }
            if (lowerDomain != null && !entry.domain().toLowerCase(Locale.ROOT).equals(lowerDomain)) {
                continue;
            }
            if (effectFilter != null
                    && !matchesEffectFilter(entry.registration().effect(), effectFilter)) {
                continue;
            }
            if (lowerQuery != null && !matchesQuery(entry, lowerQuery)) {
                continue;
            }
            matchedDomains.add(entry.domain());
            matched.add(operationSummary(entry, inScope));
        }

        final int total = matched.size();
        final int from = Math.min(offset, total);
        final int to = Math.min(from + limit, total);
        final Map<String, Object> output = linked(
                entry("ok", true),
                entry("shape", policy.shape().wireName()),
                entry("scope", policy.scope().wireName()),
                entry("strictScope", policy.strictScope()),
                entry("readOnly", effectiveReadOnly),
                entry("total", total),
                entry("offset", from),
                entry("limit", limit),
                entry("domains", List.copyOf(matchedDomains)),
                entry("operations", List.copyOf(matched.subList(from, to))));
        return toolEnvelope(output, false);
    }

    /** Executes {@code turboism.catalog.get_operation}. */
    Map<String, Object> getOperation(
            final Map<String, Object> arguments,
            final McpSessionToolPolicy policy,
            final boolean readOnly,
            final boolean portable) {
        only(arguments, TOOL_NAME);
        final Object rawName = arguments.get(TOOL_NAME);
        if (!(rawName instanceof String nameValue) || nameValue.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        final String resolved = resolveOperationName(nameValue.strip(), portable);
        final ToolEntry entry = byName.get(resolved);
        if (entry == null) {
            return toolErrorEnvelope(
                    "UNKNOWN_OPERATION",
                    "Unknown MCP operation: " + resolved + ". Use " + CATALOG_LIST_OPERATIONS
                            + " to search available operations.");
        }
        final boolean effectiveReadOnly = readOnly || policy.scope() == McpCapabilityScope.READ_ONLY;
        if (effectiveReadOnly && entry.registration().effect() != McpOperationEffect.READ) {
            return toolErrorEnvelope(
                    "READ_ONLY_FILTERED", "Operation " + resolved + " is unavailable in read-only mode.");
        }
        final boolean inScope = policy.scope().matches(entry.registration());
        if (policy.strictScope() && !inScope) {
            return toolErrorEnvelope(
                    "SCOPE_DENIED",
                    "Operation " + resolved + " is outside strict session capability scope '"
                            + policy.scope().wireName() + "'.");
        }
        final Map<String, Object> def = entry.definition();
        final LinkedHashMap<String, Object> output = linked(
                entry("ok", true),
                entry("name", entry.name()),
                entry("portableName", entry.portableName()),
                entry("domain", entry.domain()),
                entry("title", stringOrEmpty(def.get("title"))),
                entry("description", stringOrEmpty(def.get("description"))),
                entry("effect", entry.registration().effect().name()),
                entry("readOnly", entry.registration().effect() == McpOperationEffect.READ),
                entry("inScope", inScope),
                entry("familyTool", FAMILY_PREFIX + entry.domain()),
                entry("op", shortOperationName(entry.domain(), entry.name())),
                entry("inputSchema", def.getOrDefault("inputSchema", Map.of())));
        if (def.containsKey("outputSchema")) {
            output.put("outputSchema", def.get("outputSchema"));
        }
        if (def.containsKey("annotations")) {
            output.put("annotations", def.get("annotations"));
        }
        output.put(
                "relatedGuides",
                helpCatalog.relatedGuidesFor(entry.name()).stream()
                        .map(McpHelpSnapshotCodec::encodeGuideRef)
                        .toList());
        return toolEnvelope(output, false);
    }

    /** Executes {@code turboism.catalog.search}. */
    Map<String, Object> searchCatalog(
            final Map<String, Object> arguments, final McpSessionToolPolicy policy, final boolean readOnly) {
        return McpHelpMetaTools.executeSearch(helpCatalog, arguments, policy, readOnly);
    }

    /** Executes {@code turboism.catalog.get_guide_section}. */
    Map<String, Object> getGuideSection(
            final Map<String, Object> arguments, final McpSessionToolPolicy policy, final boolean readOnly) {
        return McpHelpMetaTools.executeGetGuideSection(helpCatalog, arguments, policy, readOnly);
    }

    private static List<McpHelpCatalog.OperationSpec> buildOperationSpecs(final List<ToolEntry> entries) {
        final ArrayList<McpHelpCatalog.OperationSpec> specs = new ArrayList<>(entries.size());
        for (final ToolEntry entry : entries) {
            final Map<String, Object> def = entry.definition();
            final List<String> scopes = entry.registration().capabilityScopes().stream()
                    .map(McpCapabilityScope::wireName)
                    .toList();
            final Map<String, Object> inputSchema =
                    def.get("inputSchema") instanceof Map<?, ?> map ? copyStringMap(map) : Map.of();
            final Map<String, Object> outputSchema =
                    def.get("outputSchema") instanceof Map<?, ?> map ? copyStringMap(map) : null;
            specs.add(new McpHelpCatalog.OperationSpec(
                    entry.name(),
                    entry.portableName(),
                    entry.domain(),
                    shortOperationName(entry.domain(), entry.name()),
                    FAMILY_PREFIX + entry.domain(),
                    stringOrEmpty(def.get("title")),
                    stringOrEmpty(def.get("description")),
                    entry.registration().effect().name(),
                    entry.registration().effect() == McpOperationEffect.READ,
                    scopes,
                    inputSchema,
                    outputSchema));
        }
        return List.copyOf(specs);
    }

    private List<Map<String, Object>> computeProjection(final ProjectionKey key) {
        final List<Map<String, Object>> canonical =
                switch (key.shape()) {
                    case FLAT -> projectFlat(key.scope(), key.readOnly());
                    case MINIMAL -> projectMinimal(key.scope(), key.readOnly());
                    case GROUPED -> projectGrouped(key.scope(), key.readOnly());
                };
        if (!key.portable()) {
            return canonical;
        }
        return canonical.stream()
                .map(McpToolSurfaceProjector::portableDefinition)
                .toList();
    }

    private List<Map<String, Object>> projectFlat(final McpCapabilityScope scope, final boolean readOnly) {
        if (scope == McpCapabilityScope.ALL && !readOnly) {
            return tools.definitions();
        }
        final ArrayList<Map<String, Object>> visible = new ArrayList<>();
        for (final ToolEntry entry : entries) {
            if (isVisible(entry, scope, readOnly)) {
                visible.add(entry.definition());
            }
        }
        return List.copyOf(visible);
    }

    private List<Map<String, Object>> projectMinimal(final McpCapabilityScope scope, final boolean readOnly) {
        final ArrayList<Map<String, Object>> result = new ArrayList<>();
        for (final ToolEntry entry : entries) {
            if (CORE_READ_TOOLS.contains(entry.name()) && isVisible(entry, scope, readOnly)) {
                result.add(entry.definition());
            }
        }
        result.addAll(metaDefinitions);
        return List.copyOf(result);
    }

    private List<Map<String, Object>> projectGrouped(final McpCapabilityScope scope, final boolean readOnly) {
        final ArrayList<Map<String, Object>> result = new ArrayList<>();
        final LinkedHashSet<String> directCoreNames = new LinkedHashSet<>();
        for (final ToolEntry entry : entries) {
            final boolean isCore =
                    CORE_READ_TOOLS.contains(entry.name()) || GROUPED_CORE_WRITE_TOOLS.contains(entry.name());
            if (isCore && isVisible(entry, scope, readOnly)) {
                result.add(entry.definition());
                directCoreNames.add(entry.name());
            }
        }
        for (final Map.Entry<String, List<ToolEntry>> domainEntry : byDomain.entrySet()) {
            final String domain = domainEntry.getKey();
            final ArrayList<ToolEntry> visibleInDomain = new ArrayList<>();
            for (final ToolEntry entry : domainEntry.getValue()) {
                if (isVisible(entry, scope, readOnly)) {
                    visibleInDomain.add(entry);
                }
            }
            if (visibleInDomain.isEmpty()) {
                continue;
            }
            if (visibleInDomain.size() == 1
                    && directCoreNames.contains(visibleInDomain.get(0).name())) {
                continue;
            }
            result.add(buildFamilyDefinition(domain, visibleInDomain));
        }
        result.addAll(metaDefinitions);
        return List.copyOf(result);
    }

    private Map<String, Object> buildFamilyDefinition(final String domain, final List<ToolEntry> visibleTools) {
        final ArrayList<String> ops = new ArrayList<>(visibleTools.size());
        final LinkedHashMap<String, Map<String, Object>> unionProperties = new LinkedHashMap<>();
        boolean allReadOnly = true;

        for (final ToolEntry tool : visibleTools) {
            if (tool.registration().effect() != McpOperationEffect.READ) {
                allReadOnly = false;
            }
            ops.add(shortOperationName(domain, tool.name()));
            collectCompactTopLevelProperties(tool.definition().get("inputSchema"), unionProperties);
        }

        final Map<String, Object> opSchema = linked(
                entry("type", "string"),
                entry("enum", List.copyOf(ops)),
                entry(
                        "description",
                        "Operation in the "
                                + domain
                                + " domain. Call "
                                + CATALOG_GET_OPERATION
                                + " for exact per-operation schema."));

        final LinkedHashMap<String, Object> requestSchema = linked(
                entry("type", "object"),
                entry(
                        "description",
                        "Operation arguments validated against the selected operation's exact inputSchema."),
                entry("additionalProperties", true));
        if (!unionProperties.isEmpty()) {
            requestSchema.put("properties", Collections.unmodifiableMap(unionProperties));
        }

        final Map<String, Object> inputSchema = linked(
                entry("type", "object"),
                entry("properties", linked(entry(OP, opSchema), entry(REQUEST, requestSchema))),
                entry("required", List.of(OP)),
                entry("additionalProperties", false));

        return linked(
                entry("name", FAMILY_PREFIX + domain),
                entry("title", "Turboism " + domain + " operations"),
                entry(
                        "description",
                        "Grouped "
                                + domain
                                + " domain family exposing "
                                + ops.size()
                                + " operations ("
                                + String.join(", ", ops.subList(0, Math.min(5, ops.size())))
                                + (ops.size() > 5 ? ", ..." : "")
                                + ")."),
                entry("inputSchema", inputSchema),
                entry("annotations", linked(entry("readOnlyHint", allReadOnly))));
    }

    private static void collectCompactTopLevelProperties(
            final Object inputSchemaValue, final Map<String, Map<String, Object>> unionProperties) {
        if (!(inputSchemaValue instanceof Map<?, ?> schema)) {
            return;
        }
        if (!(schema.get("properties") instanceof Map<?, ?> properties)) {
            return;
        }
        for (final Map.Entry<?, ?> propEntry : properties.entrySet()) {
            if (!(propEntry.getKey() instanceof String propName) || unionProperties.containsKey(propName)) {
                continue;
            }
            final LinkedHashMap<String, Object> compact = new LinkedHashMap<>();
            if (propEntry.getValue() instanceof Map<?, ?> propSchema) {
                final Object type = propSchema.get("type");
                if (type instanceof String || type instanceof List<?>) {
                    compact.put("type", type);
                }
                if (propSchema.get("description") instanceof String desc && !desc.isBlank()) {
                    compact.put(
                            "description",
                            desc.length() > MAX_FIELD_DESCRIPTION_LENGTH
                                    ? desc.substring(0, MAX_FIELD_DESCRIPTION_LENGTH) + "..."
                                    : desc);
                }
            }
            unionProperties.put(propName, Collections.unmodifiableMap(compact));
        }
    }

    private ResolvedTarget tryUnwrapCatalogCall(final Object rawArgs, final boolean portable) {
        if (!(rawArgs instanceof Map<?, ?> argMap)) {
            return null;
        }
        for (final Object key : argMap.keySet()) {
            if (!OPERATION.equals(key) && !ARGUMENTS.equals(key)) {
                return null;
            }
        }
        final Object opValue = argMap.get(OPERATION);
        if (!(opValue instanceof String operation) || operation.isBlank()) {
            return null;
        }
        final String resolved = resolveOperationName(operation.strip(), portable);
        if (META_TOOL_NAMES.contains(resolved) || resolved.startsWith(FAMILY_PREFIX)) {
            return null;
        }
        if (!byName.containsKey(resolved)) {
            return null;
        }
        final Object nestedArgs = argMap.get(ARGUMENTS);
        final Map<String, Object> targetArgs;
        if (nestedArgs == null) {
            targetArgs = Map.of();
        } else if (nestedArgs instanceof Map<?, ?> nestedMap) {
            targetArgs = tryStringMap(nestedMap);
            if (targetArgs == null) {
                return null;
            }
        } else {
            return null;
        }
        return new ResolvedTarget(resolved, targetArgs);
    }

    private ResolvedTarget tryUnwrapFamilyCall(final Map<String, String> familyOps, final Object rawArgs) {
        if (!(rawArgs instanceof Map<?, ?> argMap)) {
            return null;
        }
        for (final Object key : argMap.keySet()) {
            if (!OP.equals(key) && !REQUEST.equals(key)) {
                return null;
            }
        }
        final Object opValue = argMap.get(OP);
        if (!(opValue instanceof String op) || op.isBlank()) {
            return null;
        }
        final String targetName = familyOps.get(op.strip());
        if (targetName == null) {
            return null;
        }
        final Object nestedRequest = argMap.get(REQUEST);
        final Map<String, Object> targetArgs;
        if (nestedRequest == null) {
            targetArgs = Map.of();
        } else if (nestedRequest instanceof Map<?, ?> nestedMap) {
            targetArgs = tryStringMap(nestedMap);
            if (targetArgs == null) {
                return null;
            }
        } else {
            return null;
        }
        return new ResolvedTarget(targetName, targetArgs);
    }

    private String resolveOperationName(final String rawName, final boolean portable) {
        if (byName.containsKey(rawName)) {
            return rawName;
        }
        final String aliased = portableNames.get(rawName);
        if (aliased != null && (portable || byName.containsKey(aliased))) {
            return aliased;
        }
        return rawName;
    }

    private static Map<String, Object> rewriteToolName(
            final Map<String, ?> request, final Map<?, ?> rawParams, final String newName) {
        final Map<String, Object> params = copyStringMap(rawParams);
        params.put(TOOL_NAME, newName);
        final LinkedHashMap<String, Object> rewritten = new LinkedHashMap<>(request);
        rewritten.put(PARAMS, params);
        return rewritten;
    }

    private static Map<String, Object> rewriteToolCall(
            final Map<String, ?> request,
            final Map<?, ?> rawParams,
            final String targetName,
            final Map<String, Object> targetArgs) {
        final Map<String, Object> params = copyStringMap(rawParams);
        params.put(TOOL_NAME, targetName);
        params.put(ARGUMENTS, targetArgs);
        final LinkedHashMap<String, Object> rewritten = new LinkedHashMap<>(request);
        rewritten.put(PARAMS, params);
        return rewritten;
    }

    private static Map<String, Object> copyStringMap(final Map<?, ?> raw) {
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("params contains a non-string key");
            }
            copy.put(key, entry.getValue());
        }
        return copy;
    }

    private static Map<String, Object> tryStringMap(final Map<?, ?> raw) {
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                return null;
            }
            copy.put(key, entry.getValue());
        }
        return copy;
    }

    private static boolean isVisible(final ToolEntry entry, final McpCapabilityScope scope, final boolean readOnly) {
        if (readOnly && entry.registration().effect() != McpOperationEffect.READ) {
            return false;
        }
        return scope.matches(entry.registration());
    }

    private static Map<String, Object> operationSummary(final ToolEntry entry, final boolean inScope) {
        final Map<String, Object> def = entry.definition();
        return linked(
                entry("name", entry.name()),
                entry("portableName", entry.portableName()),
                entry("domain", entry.domain()),
                entry("title", stringOrEmpty(def.get("title"))),
                entry("description", stringOrEmpty(def.get("description"))),
                entry("effect", entry.registration().effect().name()),
                entry("readOnly", entry.registration().effect() == McpOperationEffect.READ),
                entry("inScope", inScope),
                entry("familyTool", FAMILY_PREFIX + entry.domain()),
                entry("op", shortOperationName(entry.domain(), entry.name())));
    }

    private static boolean matchesEffectFilter(final McpOperationEffect effect, final String filter) {
        final String normalized = filter.toLowerCase(Locale.ROOT);
        if ("read".equals(normalized)) {
            return effect == McpOperationEffect.READ;
        }
        if ("write".equals(normalized)) {
            return effect != McpOperationEffect.READ;
        }
        return effect.name().equalsIgnoreCase(filter);
    }

    private static boolean matchesQuery(final ToolEntry entry, final String lowerQuery) {
        if (entry.name().toLowerCase(Locale.ROOT).contains(lowerQuery)
                || entry.portableName().toLowerCase(Locale.ROOT).contains(lowerQuery)
                || entry.domain().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        final String title = stringOrEmpty(entry.definition().get("title")).toLowerCase(Locale.ROOT);
        if (title.contains(lowerQuery)) {
            return true;
        }
        final String desc = stringOrEmpty(entry.definition().get("description")).toLowerCase(Locale.ROOT);
        return desc.contains(lowerQuery);
    }

    private static String shortOperationName(final String domain, final String fullName) {
        final String turboismPrefix = "turboism." + domain + ".";
        if (fullName.startsWith(turboismPrefix) && fullName.length() > turboismPrefix.length()) {
            return fullName.substring(turboismPrefix.length());
        }
        final String directPrefix = domain + ".";
        if (fullName.startsWith(directPrefix) && fullName.length() > directPrefix.length()) {
            return fullName.substring(directPrefix.length());
        }
        return fullName;
    }

    private static final int MAX_PORTABLE_NAME_LENGTH = 51;

    private static String toPortable(final String canonicalName) {
        final String replaced = canonicalName.replace(NAMESPACE_SEPARATOR, PORTABLE_SEPARATOR);
        if (replaced.length() <= MAX_PORTABLE_NAME_LENGTH) {
            return replaced;
        }
        return replaced.replace("_authoring_", "_auth_");
    }

    private static Map<String, Object> portableDefinition(final Map<String, Object> definition) {
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>(definition);
        final String name = (String) definition.get(TOOL_NAME);
        copy.put(TOOL_NAME, toPortable(name));
        return Collections.unmodifiableMap(copy);
    }

    private static Map<String, Object> listOperationsDefinition() {
        final Map<String, Object> inputSchema = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry(
                                        "domain",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "description",
                                                        "Optional exact domain prefix filter (for example authoring, animation, parameters)."))),
                                entry(
                                        "query",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "description",
                                                        "Optional case-insensitive keyword filter matching name, title, description, or domain."))),
                                entry(
                                        "effect",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "description",
                                                        "Optional side-effect filter: read, write, or an exact McpOperationEffect name."))),
                                entry(
                                        "includeOutOfScope",
                                        linked(
                                                entry("type", "boolean"),
                                                entry(
                                                        "description",
                                                        "Include operations outside the session scope when strictScope is false."))),
                                entry(
                                        "limit",
                                        linked(
                                                entry("type", "integer"),
                                                entry("minimum", 1),
                                                entry("maximum", MAX_LIST_LIMIT))),
                                entry("offset", linked(entry("type", "integer"), entry("minimum", 0))))),
                entry("additionalProperties", false));
        return linked(
                entry("name", CATALOG_LIST_OPERATIONS),
                entry("title", "List Turboism catalog operations"),
                entry(
                        "description",
                        "Search available underlying Turboism MCP operations by domain, keyword, or read/write effect."),
                entry("inputSchema", inputSchema),
                entry("annotations", linked(entry("readOnlyHint", true))));
    }

    private static Map<String, Object> getOperationDefinition() {
        final Map<String, Object> inputSchema = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(entry(
                                TOOL_NAME,
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("description", "Canonical or portable operation name to inspect."))))),
                entry("required", List.of(TOOL_NAME)),
                entry("additionalProperties", false));
        return linked(
                entry("name", CATALOG_GET_OPERATION),
                entry("title", "Get Turboism operation schema"),
                entry(
                        "description",
                        "Retrieve the exact inputSchema, outputSchema, and metadata for a single underlying Turboism MCP operation."),
                entry("inputSchema", inputSchema),
                entry("annotations", linked(entry("readOnlyHint", true))));
    }

    private static Map<String, Object> catalogCallDefinition() {
        final Map<String, Object> inputSchema = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry(
                                        OPERATION,
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry(
                                                        "description",
                                                        "Canonical or portable name of the underlying Turboism operation to invoke."))),
                                entry(
                                        ARGUMENTS,
                                        linked(
                                                entry("type", "object"),
                                                entry(
                                                        "description",
                                                        "Arguments validated against the target operation's exact inputSchema."),
                                                entry("additionalProperties", true))))),
                entry("required", List.of(OPERATION)),
                entry("additionalProperties", false));
        return linked(
                entry("name", CATALOG_CALL),
                entry("title", "Invoke Turboism operation by name"),
                entry(
                        "description",
                        "Invoke any underlying Turboism MCP operation by canonical name with the same auth, read-only, host-lane, and write-idempotency guarantees as direct calls."),
                entry("inputSchema", inputSchema),
                entry("annotations", linked(entry("readOnlyHint", false))));
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> output, final boolean isError) {
        return linked(
                entry("content", List.of(linked(entry("type", "text"), entry("text", Json.stringify(output))))),
                entry("structuredContent", output),
                entry("isError", isError));
    }

    private static Map<String, Object> toolErrorEnvelope(final String code, final String message) {
        final Map<String, Object> output =
                linked(entry("ok", false), entry("error", linked(entry("code", code), entry("message", message))));
        return toolEnvelope(output, true);
    }

    private static String optionalTrimmedString(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return null;
        }
        final Object value = arguments.get(key);
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String trimmed = text.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean optionalBoolean(
            final Map<String, Object> arguments, final String key, final boolean fallback) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return fallback;
        }
        final Object value = arguments.get(key);
        if (!(value instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static int optionalInt(
            final Map<String, Object> arguments, final String key, final int fallback, final int min, final int max) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return fallback;
        }
        final Object value = arguments.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final double raw = number.doubleValue();
        if (!Double.isFinite(raw) || Math.rint(raw) != raw || raw < min || raw > max) {
            throw new IllegalArgumentException(key + " must be an integer between " + min + " and " + max);
        }
        return (int) raw;
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> names = Set.of(allowed);
        for (final String key : values.keySet()) {
            if (!names.contains(key)) {
                throw new IllegalArgumentException("unknown parameter: " + key);
            }
        }
    }

    private static String stringOrEmpty(final Object value) {
        return value instanceof String text ? text : "";
    }

    private record ToolEntry(
            String name,
            String portableName,
            String domain,
            McpRegisteredTool registration,
            Map<String, Object> definition) {}

    private record ProjectionKey(McpToolShape shape, McpCapabilityScope scope, boolean readOnly, boolean portable) {}

    private record ResolvedTarget(String name, Map<String, Object> arguments) {}
}
