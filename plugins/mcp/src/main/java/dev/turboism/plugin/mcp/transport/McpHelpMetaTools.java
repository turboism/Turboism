package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpBundledGuides;
import dev.turboism.plugin.mcp.support.McpHelpCatalog;
import dev.turboism.plugin.mcp.support.McpHelpCli;
import dev.turboism.plugin.mcp.support.McpHelpGuideReader;
import dev.turboism.plugin.mcp.support.McpHelpSearchEngine;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Schema definitions and request-driven handlers for the online MCP help meta-discovery tools
 * ({@code turboism.catalog.search} and {@code turboism.catalog.get_guide_section}).
 */
final class McpHelpMetaTools {

    private static final Set<String> ALLOWED_TYPES = Set.of("all", "operation", "guide", "guide_section");

    private McpHelpMetaTools() {}

    static McpHelpCatalog buildHelpCatalog(final List<McpHelpCatalog.OperationSpec> specs) {
        return McpHelpCatalog.build(specs, McpBundledGuides.all());
    }

    static Map<String, Object> searchDefinition() {
        final Map<String, Object> inputSchema = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry(
                                        "query",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry(
                                                        "description",
                                                        "Whitespace-separated keywords to match against MCP operations, parameter schemas, and bundled guide sections."))),
                                entry(
                                        "type",
                                        linked(
                                                entry("type", "string"),
                                                entry("enum", List.of("all", "operation", "guide")),
                                                entry(
                                                        "description",
                                                        "Optional result type filter: all (default), operation, or guide."))),
                                entry(
                                        "domain",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "description",
                                                        "Optional exact tool domain filter (restricts hits to matching operations)."))),
                                entry(
                                        "scope",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "enum",
                                                        List.of(
                                                                "read_only",
                                                                "modeling",
                                                                "animation",
                                                                "authoring",
                                                                "all")),
                                                entry(
                                                        "description",
                                                        "Optional capability scope filter; cannot widen beyond a strict or read-only session policy."))),
                                entry(
                                        "includeOutOfScope",
                                        linked(
                                                entry("type", "boolean"),
                                                entry(
                                                        "description",
                                                        "Include operations outside the active capability scope when strictScope is false."))),
                                entry(
                                        "limit",
                                        linked(
                                                entry("type", "integer"),
                                                entry("minimum", 1),
                                                entry("maximum", McpHelpSearchEngine.MAX_LIMIT),
                                                entry(
                                                        "description",
                                                        "Maximum ranked hits to return (default 15, max 100)."))))),
                entry("required", List.of("query")),
                entry("additionalProperties", false));
        return linked(
                entry("name", McpToolSurfaceProjector.CATALOG_SEARCH),
                entry("title", "Search Turboism operations and guides"),
                entry(
                        "description",
                        "Deterministic multi-token weighted search across Turboism MCP operations, parameter schemas, and bundled guide sections with bidirectional cross-references."),
                entry("inputSchema", inputSchema),
                entry("annotations", linked(entry("readOnlyHint", true))));
    }

    static Map<String, Object> getGuideSectionDefinition() {
        final Map<String, Object> inputSchema = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry(
                                        "guide",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "description",
                                                        "Guide ID (for example modeling-reference) or turboism://guides/... URI. Omit to list all bundled guides."))),
                                entry(
                                        "section",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "description",
                                                        "Optional ## or ### heading or section ID (exact, prefix, or substring match). Omit to return the guide table of contents."))),
                                entry(
                                        "startLine",
                                        linked(
                                                entry("type", "integer"),
                                                entry("minimum", 1),
                                                entry("description", "Optional 1-based inclusive start line."))),
                                entry(
                                        "endLine",
                                        linked(
                                                entry("type", "integer"),
                                                entry("minimum", 1),
                                                entry("description", "Optional 1-based inclusive end line."))))),
                entry("additionalProperties", false));
        return linked(
                entry("name", McpToolSurfaceProjector.CATALOG_GET_GUIDE_SECTION),
                entry("title", "Get Turboism guide section"),
                entry(
                        "description",
                        "Read a single ##/### section or line slice from a bundled Turboism Markdown guide, or list guide tables of contents without downloading full 224 KB documents."),
                entry("inputSchema", inputSchema),
                entry("annotations", linked(entry("readOnlyHint", true))));
    }

    static Map<String, Object> executeSearch(
            final McpHelpCatalog catalog,
            final Map<String, Object> arguments,
            final McpSessionToolPolicy policy,
            final boolean readOnly) {
        only(arguments, "query", "type", "domain", "scope", "includeOutOfScope", "limit");
        final Object rawQuery = arguments.get("query");
        if (!(rawQuery instanceof String queryText) || queryText.isBlank()) {
            throw new IllegalArgumentException("query is required");
        }
        final String typeFilter = optionalTrimmedString(arguments, "type");
        if (typeFilter != null && !ALLOWED_TYPES.contains(typeFilter.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("type must be one of: all, operation, guide");
        }
        final String domainFilter = optionalTrimmedString(arguments, "domain");
        final String requestedScopeRaw = optionalTrimmedString(arguments, "scope");
        final McpCapabilityScope requestedScope =
                requestedScopeRaw == null ? null : McpCapabilityScope.parse(requestedScopeRaw);
        final boolean requestedOutOfScope = optionalBoolean(arguments, "includeOutOfScope", false);
        final int limit =
                optionalInt(arguments, "limit", McpHelpSearchEngine.DEFAULT_LIMIT, 1, McpHelpSearchEngine.MAX_LIMIT);

        final boolean effectiveReadOnly = readOnly
                || policy.scope() == McpCapabilityScope.READ_ONLY
                || requestedScope == McpCapabilityScope.READ_ONLY;
        final McpCapabilityScope effectiveScope;
        if (requestedScope == null) {
            effectiveScope = policy.scope();
        } else if (policy.strictScope()
                && policy.scope() != McpCapabilityScope.ALL
                && requestedScope != policy.scope()
                && requestedScope != McpCapabilityScope.READ_ONLY) {
            effectiveScope = policy.scope();
        } else {
            effectiveScope = requestedScope;
        }
        final boolean includeOutOfScope = requestedOutOfScope && !policy.strictScope();

        final McpHelpSearchEngine.SearchResult result = McpHelpSearchEngine.search(
                catalog,
                new McpHelpSearchEngine.SearchRequest(
                        queryText.strip(),
                        typeFilter == null ? "all" : typeFilter,
                        domainFilter,
                        effectiveScope.wireName(),
                        effectiveReadOnly,
                        includeOutOfScope,
                        limit));

        final ArrayList<Map<String, Object>> hitMaps =
                new ArrayList<>(result.hits().size());
        for (final McpHelpSearchEngine.SearchHit hit : result.hits()) {
            final Map<String, Object> encoded = new LinkedHashMap<>(McpHelpCli.encodeSearchHit(hit));
            if ("guide_section".equals(hit.type())) {
                encoded.put(
                        "relatedOperations",
                        filterRelatedOperations(catalog, hit.section().relatedOperations(), policy, effectiveReadOnly));
            }
            hitMaps.add(encoded);
        }

        final Map<String, Object> output = linked(
                entry("ok", true),
                entry("query", result.query()),
                entry("shape", policy.shape().wireName()),
                entry("scope", effectiveScope.wireName()),
                entry("strictScope", policy.strictScope()),
                entry("readOnly", effectiveReadOnly),
                entry("total", result.total()),
                entry("limit", result.limit()),
                entry("results", List.copyOf(hitMaps)));
        return toolEnvelope(output, false);
    }

    static Map<String, Object> executeGetGuideSection(
            final McpHelpCatalog catalog,
            final Map<String, Object> arguments,
            final McpSessionToolPolicy policy,
            final boolean readOnly) {
        only(arguments, "guide", "section", "startLine", "endLine");
        final String guideId = optionalTrimmedString(arguments, "guide");
        final String sectionQuery = optionalTrimmedString(arguments, "section");
        final Integer startLine = optionalNullableInt(arguments, "startLine", 1, Integer.MAX_VALUE);
        final Integer endLine = optionalNullableInt(arguments, "endLine", 1, Integer.MAX_VALUE);
        final boolean effectiveReadOnly = readOnly || policy.scope() == McpCapabilityScope.READ_ONLY;

        if (guideId == null) {
            final ArrayList<Map<String, Object>> guides =
                    new ArrayList<>(catalog.guides().size());
            for (final McpHelpCatalog.GuideEntry g : catalog.guides()) {
                guides.add(linked(
                        entry("id", g.id()),
                        entry("uri", g.uri()),
                        entry("title", g.title()),
                        entry("description", g.description()),
                        entry("lineCount", g.lineCount()),
                        entry("sectionCount", g.sections().size()),
                        entry(
                                "relatedOperations",
                                filterRelatedOperations(catalog, g.relatedOperations(), policy, effectiveReadOnly))));
            }
            return toolEnvelope(
                    linked(entry("ok", true), entry("total", guides.size()), entry("guides", List.copyOf(guides))),
                    false);
        }

        final McpHelpGuideReader.GuideReadResult read =
                McpHelpGuideReader.read(catalog, guideId, sectionQuery, startLine, endLine);
        if (!read.ok()) {
            final LinkedHashMap<String, Object> errOutput = linked(
                    entry("ok", false),
                    entry("error", linked(entry("code", read.errorCode()), entry("message", read.errorMessage()))));
            if (!read.availableSections().isEmpty()) {
                errOutput.put("availableSections", McpHelpCli.encodeToc(read.availableSections()));
            }
            return toolEnvelope(errOutput, true);
        }

        final McpHelpCatalog.GuideEntry guide = read.guide();
        final LinkedHashMap<String, Object> output = linked(
                entry("ok", true),
                entry("guideId", guide.id()),
                entry("uri", guide.uri()),
                entry("title", guide.title()),
                entry("description", guide.description()),
                entry("lineCount", guide.lineCount()),
                entry("startLine", read.startLine()),
                entry("endLine", read.endLine()),
                entry(
                        "relatedOperations",
                        filterRelatedOperations(catalog, read.relatedOperations(), policy, effectiveReadOnly)),
                entry("availableSections", McpHelpCli.encodeToc(read.availableSections())));
        if (read.section() != null) {
            output.put("sectionId", read.section().id());
            output.put("sectionHeading", read.section().heading());
            output.put("sectionLevel", read.section().level());
        }
        if (read.content() != null) {
            output.put("content", read.content());
        }
        return toolEnvelope(output, false);
    }

    private static List<String> filterRelatedOperations(
            final McpHelpCatalog catalog,
            final List<String> relatedOps,
            final McpSessionToolPolicy policy,
            final boolean effectiveReadOnly) {
        if (relatedOps.isEmpty()) {
            return List.of();
        }
        if (!effectiveReadOnly && !policy.strictScope()) {
            return relatedOps;
        }
        final ArrayList<String> filtered = new ArrayList<>(relatedOps.size());
        for (final String opName : relatedOps) {
            final McpHelpCatalog.OperationEntry op = catalog.findOperation(opName);
            if (op == null) {
                continue;
            }
            if (effectiveReadOnly && !op.readOnly()) {
                continue;
            }
            if (policy.strictScope() && !policy.scope().matches(op.domain(), McpOperationEffect.valueOf(op.effect()))) {
                continue;
            }
            filtered.add(opName);
        }
        return List.copyOf(filtered);
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> output, final boolean isError) {
        return linked(
                entry("content", List.of(linked(entry("type", "text"), entry("text", Json.stringify(output))))),
                entry("structuredContent", output),
                entry("isError", isError));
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
        final Integer parsed = optionalNullableInt(arguments, key, min, max);
        return parsed == null ? fallback : parsed;
    }

    private static Integer optionalNullableInt(
            final Map<String, Object> arguments, final String key, final int min, final int max) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return null;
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
}
