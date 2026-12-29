package dev.turboism.plugin.mcp.support;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Self-contained pure US-ASCII offline help engine for {@code TurboismMcpBridge}.
 *
 * <p>Uses only {@code java.base} so the assembled single-file {@code TurboismMcpBridge.java}
 * compiles and runs offline via {@code java TurboismMcpBridge.java help ...} without starting
 * Cubism Editor or opening any network socket. Scoring weights and tie-breaking match
 * {@code McpHelpSearchEngine} exactly.</p>
 */
public final class McpBridgeHelp {

    private static final String CATALOG_FILE = "help-catalog.json";
    private static final int DEFAULT_LIMIT = 15;
    private static final int MAX_SEARCH_LIMIT = 100;
    private static final int MAX_LIST_LIMIT = 256;
    private static final Set<String> VALID_SCOPES = Set.of("all", "read_only", "modeling", "animation", "authoring");
    private static final Set<String> VALID_TYPES = Set.of("all", "operation", "guide", "guide_section");

    private McpBridgeHelp() {}

    /**
     * Returns whether {@code arguments} invoke the offline {@code help} CLI mode.
     *
     * @param arguments command-line arguments passed to {@code TurboismMcpBridge}
     * @return {@code true} when offline help mode should handle the invocation
     */
    public static boolean isHelpInvocation(final String[] arguments) {
        if (arguments == null || arguments.length == 0) {
            return false;
        }
        if ("help".equals(arguments[0])) {
            return true;
        }
        return arguments.length >= 2
                && "help".equals(arguments[1])
                && arguments[0] != null
                && !arguments[0].startsWith("--");
    }

    /**
     * Executes an offline {@code help} subcommand against {@code help-catalog.json}.
     *
     * @param defaultStateDir fallback state directory when neither {@code --state-dir} nor
     *     {@code --catalog} is passed
     * @param arguments command-line arguments passed to {@code TurboismMcpBridge}
     * @param out standard output stream
     * @param err standard error stream
     * @return process exit code ({@code 0} on success, non-zero on error)
     */
    public static int run(
            final Path defaultStateDir, final String[] arguments, final PrintStream out, final PrintStream err) {
        final HelpArgs parsed;
        try {
            parsed = parseHelpArgs(defaultStateDir, arguments);
        } catch (IllegalArgumentException failure) {
            err.println("turboism-mcp-bridge help: " + failure.getMessage());
            return 2;
        }

        final Path catalogFile = resolveCatalogFile(parsed);
        if (!Files.isRegularFile(catalogFile)) {
            final String hint = "Offline help catalog snapshot not found at "
                    + catalogFile
                    + ". Start Cubism Editor with Turboism MCP enabled once so help-catalog.json is published "
                    + "next to TurboismMcpBridge.java, or pass --catalog <path/to/help-catalog.json>, "
                    + "or run dev.turboism.plugin.mcp.support.McpHelpCli from the plugin JAR.";
            if (parsed.jsonOutput) {
                final LinkedHashMap<String, Object> errObj = new LinkedHashMap<>();
                errObj.put("code", "HELP_CATALOG_MISSING");
                errObj.put("message", hint);
                final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
                root.put("ok", false);
                root.put("error", errObj);
                out.println(toJson(root));
            } else {
                err.println("turboism-mcp-bridge help: " + hint);
            }
            return 1;
        }

        final Map<String, Object> catalog;
        try {
            final String raw = Files.readString(catalogFile, StandardCharsets.UTF_8);
            final Object decoded = McpBridgeHelpCodec.parseJson(raw);
            if (!(decoded instanceof Map<?, ?> map)) {
                throw new IOException("Expected top-level JSON object");
            }
            catalog = McpBridgeHelpCodec.asStringMap(map);
        } catch (IOException | IllegalArgumentException failure) {
            err.println("turboism-mcp-bridge help: failed to read " + catalogFile + ": " + failure.getMessage());
            return 1;
        }

        return switch (parsed.subcommand) {
            case "", "usage" -> {
                printUsage(catalog, parsed.jsonOutput, out);
                yield 0;
            }
            case "domains" -> handleDomains(catalog, parsed, out);
            case "domain" -> handleDomain(catalog, parsed, out, err);
            case "operation", "op" -> handleOperation(catalog, parsed, out, err);
            case "search" -> handleSearch(catalog, parsed, out, err);
            case "guide", "guides" -> handleGuide(catalog, parsed, out, err);
            default -> {
                err.println("turboism-mcp-bridge help: unknown subcommand '" + parsed.subcommand
                        + "' (expected domains, domain, operation, search, or guide)");
                yield 2;
            }
        };
    }

    private static Path resolveCatalogFile(final HelpArgs parsed) {
        if (parsed.catalogPath != null) {
            return Path.of(parsed.catalogPath);
        }
        return parsed.stateDir.resolve(CATALOG_FILE);
    }

    private static int handleDomains(final Map<String, Object> catalog, final HelpArgs parsed, final PrintStream out) {
        final List<Map<String, Object>> domains = listOfMaps(catalog.get("domains"));
        final List<Map<String, Object>> ops = listOfMaps(catalog.get("operations"));
        final ArrayList<Map<String, Object>> items = new ArrayList<>();
        for (final Map<String, Object> d : domains) {
            final String domainName = str(d.get("domain"));
            int count = 0;
            int read = 0;
            int write = 0;
            for (final Map<String, Object> op : ops) {
                if (!domainName.equals(str(op.get("domain"))) || !matchesScope(op, parsed.scope)) {
                    continue;
                }
                count++;
                if (Boolean.TRUE.equals(op.get("readOnly"))) {
                    read++;
                } else {
                    write++;
                }
            }
            if (count == 0) {
                continue;
            }
            final LinkedHashMap<String, Object> item = new LinkedHashMap<>();
            item.put("domain", domainName);
            item.put("toolCount", count);
            item.put("readCount", read);
            item.put("writeCount", write);
            item.put("scopes", listOfStrings(d.get("scopes")));
            items.add(item);
        }
        if (parsed.jsonOutput) {
            final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
            root.put("ok", true);
            root.put("scope", parsed.scope);
            root.put("total", items.size());
            root.put("domains", items);
            out.println(toJson(root));
        } else {
            out.println("Domains (scope=" + parsed.scope + ", total=" + items.size() + "):");
            for (final Map<String, Object> item : items) {
                out.println("  " + item.get("domain") + " (" + item.get("toolCount") + " ops: " + item.get("readCount")
                        + " read, " + item.get("writeCount") + " write)");
            }
        }
        return 0;
    }

    private static int handleDomain(
            final Map<String, Object> catalog, final HelpArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals.isEmpty()) {
            err.println("turboism-mcp-bridge help: domain name is required (usage: help domain <domain>)");
            return 2;
        }
        final String requested = parsed.positionals.get(0);
        final String lowerReq = requested.toLowerCase(Locale.ROOT);
        final List<Map<String, Object>> ops = listOfMaps(catalog.get("operations"));
        String resolvedDomain = null;
        final ArrayList<Map<String, Object>> matched = new ArrayList<>();
        for (final Map<String, Object> op : ops) {
            final String domain = str(op.get("domain"));
            if (!domain.toLowerCase(Locale.ROOT).equals(lowerReq)) {
                continue;
            }
            resolvedDomain = domain;
            if (!matchesScope(op, parsed.scope)) {
                continue;
            }
            final LinkedHashMap<String, Object> summary = new LinkedHashMap<>();
            summary.put("name", str(op.get("name")));
            summary.put("portableName", str(op.get("portableName")));
            summary.put("op", str(op.get("op")));
            summary.put("title", str(op.get("title")));
            summary.put("description", str(op.get("description")));
            summary.put("effect", str(op.get("effect")));
            summary.put("readOnly", Boolean.TRUE.equals(op.get("readOnly")));
            summary.put("scopes", listOfStrings(op.get("scopes")));
            summary.put("relatedGuides", listOfMaps(op.get("relatedGuides")));
            matched.add(summary);
        }
        if (resolvedDomain == null) {
            emitError(parsed.jsonOutput, "UNKNOWN_DOMAIN", "Unknown domain: " + requested, null, out, err);
            return 1;
        }
        final int total = matched.size();
        final List<Map<String, Object>> limited = total <= parsed.limit ? matched : matched.subList(0, parsed.limit);
        if (parsed.jsonOutput) {
            final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
            root.put("ok", true);
            root.put("domain", resolvedDomain);
            root.put("scope", parsed.scope);
            root.put("total", total);
            root.put("limit", parsed.limit);
            root.put("operations", limited);
            out.println(toJson(root));
        } else {
            out.println("Domain " + resolvedDomain + " (scope=" + parsed.scope + ", total=" + total + "):");
            for (final Map<String, Object> op : limited) {
                out.println("  " + op.get("name") + " [" + op.get("effect") + "] - " + op.get("title"));
            }
        }
        return 0;
    }

    private static int handleOperation(
            final Map<String, Object> catalog, final HelpArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals.isEmpty()) {
            err.println("turboism-mcp-bridge help: operation name is required (usage: help operation <name>)");
            return 2;
        }
        final String requested = parsed.positionals.get(0);
        Map<String, Object> found = null;
        for (final Map<String, Object> op : listOfMaps(catalog.get("operations"))) {
            if (requested.equals(str(op.get("name"))) || requested.equals(str(op.get("portableName")))) {
                found = op;
                break;
            }
        }
        if (found == null) {
            emitError(parsed.jsonOutput, "UNKNOWN_OPERATION", "Unknown operation: " + requested, null, out, err);
            return 1;
        }
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("name", str(found.get("name")));
        payload.put("portableName", str(found.get("portableName")));
        payload.put("domain", str(found.get("domain")));
        payload.put("op", str(found.get("op")));
        payload.put("familyTool", str(found.get("familyTool")));
        payload.put("title", str(found.get("title")));
        payload.put("description", str(found.get("description")));
        payload.put("effect", str(found.get("effect")));
        payload.put("readOnly", Boolean.TRUE.equals(found.get("readOnly")));
        payload.put("inScope", matchesScope(found, parsed.scope));
        payload.put("scopes", listOfStrings(found.get("scopes")));
        payload.put("inputSchema", found.getOrDefault("inputSchema", Map.of()));
        if (found.containsKey("outputSchema") && found.get("outputSchema") != null) {
            payload.put("outputSchema", found.get("outputSchema"));
        }
        payload.put("relatedGuides", listOfMaps(found.get("relatedGuides")));
        if (parsed.jsonOutput) {
            out.println(toJson(payload));
        } else {
            out.println(payload.get("name") + " (" + payload.get("portableName") + ")");
            out.println("  Domain: " + payload.get("domain") + " | Effect: " + payload.get("effect") + " | Scopes: "
                    + String.join(", ", listOfStrings(found.get("scopes"))));
            out.println("  Title: " + payload.get("title"));
            final String desc = str(found.get("description"));
            if (!desc.isEmpty()) {
                out.println("  Description: " + desc);
            }
            final List<Map<String, Object>> inputFields = listOfMaps(found.get("inputFields"));
            if (!inputFields.isEmpty()) {
                out.println("  Input fields:");
                for (final Map<String, Object> f : inputFields) {
                    final String fDesc = str(f.get("description"));
                    out.println("    - " + str(f.get("name")) + " (" + str(f.get("type"))
                            + (Boolean.TRUE.equals(f.get("required")) ? ", required" : "") + ")"
                            + (fDesc.isEmpty() ? "" : ": " + fDesc));
                }
            }
            final List<Map<String, Object>> relatedGuides = listOfMaps(found.get("relatedGuides"));
            if (!relatedGuides.isEmpty()) {
                out.println("  Related guides:");
                for (final Map<String, Object> ref : relatedGuides) {
                    out.println("    - " + str(ref.get("guideId")) + " :: " + str(ref.get("sectionHeading")));
                }
            }
        }
        return 0;
    }

    private static int handleSearch(
            final Map<String, Object> catalog, final HelpArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals.isEmpty()) {
            err.println("turboism-mcp-bridge help: search keywords are required (usage: help search <keywords...>)");
            return 2;
        }
        final String query = String.join(" ", parsed.positionals);
        final String normalizedQuery = query.strip().toLowerCase(Locale.ROOT);
        final List<String> tokens = tokenize(normalizedQuery);
        final boolean readOnly = "read_only".equals(parsed.scope);
        final boolean searchOps = "all".equals(parsed.type) || "operation".equals(parsed.type);
        final boolean searchGuides =
                "all".equals(parsed.type) || "guide".equals(parsed.type) || "guide_section".equals(parsed.type);
        final String lowerDomainFilter = parsed.domain == null ? null : parsed.domain.toLowerCase(Locale.ROOT);

        final ArrayList<McpBridgeHelpCodec.ScoredHit> hits = new ArrayList<>();
        if (searchOps && !tokens.isEmpty()) {
            for (final Map<String, Object> op : listOfMaps(catalog.get("operations"))) {
                if (readOnly && !Boolean.TRUE.equals(op.get("readOnly"))) {
                    continue;
                }
                if (!matchesScope(op, parsed.scope)) {
                    continue;
                }
                if (lowerDomainFilter != null
                        && !str(op.get("domain")).toLowerCase(Locale.ROOT).equals(lowerDomainFilter)) {
                    continue;
                }
                final McpBridgeHelpCodec.ScoredHit hit = McpBridgeHelpCodec.scoreOperation(op, normalizedQuery, tokens);
                if (hit != null) {
                    hits.add(hit);
                }
            }
        }
        if (searchGuides && lowerDomainFilter == null && !tokens.isEmpty()) {
            for (final Map<String, Object> guide : listOfMaps(catalog.get("guides"))) {
                for (final Map<String, Object> section : listOfMaps(guide.get("sections"))) {
                    final McpBridgeHelpCodec.ScoredHit hit =
                            McpBridgeHelpCodec.scoreGuideSection(guide, section, normalizedQuery, tokens);
                    if (hit != null) {
                        hits.add(hit);
                    }
                }
            }
        }

        hits.sort(Comparator.comparingInt((McpBridgeHelpCodec.ScoredHit h) -> h.score)
                .reversed()
                .thenComparingInt(h -> "operation".equals(h.type) ? 0 : 1)
                .thenComparing(h -> h.sortKey));
        final int total = hits.size();
        final int boundedLimit = Math.max(1, Math.min(MAX_SEARCH_LIMIT, parsed.limit));
        final List<McpBridgeHelpCodec.ScoredHit> top = total <= boundedLimit ? hits : hits.subList(0, boundedLimit);

        if (parsed.jsonOutput) {
            final ArrayList<Map<String, Object>> results = new ArrayList<>(top.size());
            for (final McpBridgeHelpCodec.ScoredHit h : top) {
                results.add(h.payload);
            }
            final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
            root.put("ok", true);
            root.put("query", query);
            root.put("scope", parsed.scope);
            root.put("total", total);
            root.put("limit", boundedLimit);
            root.put("results", results);
            out.println(toJson(root));
        } else {
            out.println("Search \"" + query + "\" (scope=" + parsed.scope + ", total=" + total + ", showing="
                    + top.size() + "):");
            for (final McpBridgeHelpCodec.ScoredHit h : top) {
                if ("operation".equals(h.type)) {
                    out.println("  [" + h.score + "] operation " + h.payload.get("name") + " ("
                            + h.payload.get("effect") + ") - " + h.payload.get("title"));
                } else {
                    out.println("  [" + h.score + "] guide " + h.payload.get("guideId") + " :: "
                            + h.payload.get("heading") + " (L" + h.payload.get("startLine") + "-L"
                            + h.payload.get("endLine") + ")");
                }
                final String snippet = str(h.payload.get("snippet"));
                if (!snippet.isEmpty()) {
                    out.println("      " + snippet);
                }
            }
        }
        return 0;
    }

    private static int handleGuide(
            final Map<String, Object> catalog, final HelpArgs parsed, final PrintStream out, final PrintStream err) {
        final List<Map<String, Object>> guides = listOfMaps(catalog.get("guides"));
        if (parsed.positionals.isEmpty()) {
            final ArrayList<Map<String, Object>> items = new ArrayList<>(guides.size());
            for (final Map<String, Object> g : guides) {
                final LinkedHashMap<String, Object> item = new LinkedHashMap<>();
                item.put("id", str(g.get("id")));
                item.put("uri", str(g.get("uri")));
                item.put("title", str(g.get("title")));
                item.put("description", str(g.get("description")));
                item.put("lineCount", intVal(g.get("lineCount"), 0));
                item.put("sectionCount", listOfMaps(g.get("sections")).size());
                item.put("relatedOperations", listOfStrings(g.get("relatedOperations")));
                items.add(item);
            }
            if (parsed.jsonOutput) {
                final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
                root.put("ok", true);
                root.put("total", items.size());
                root.put("guides", items);
                out.println(toJson(root));
            } else {
                out.println("Bundled guides (" + items.size() + "):");
                for (final Map<String, Object> item : items) {
                    out.println("  " + item.get("id") + " (" + item.get("sectionCount") + " sections, "
                            + item.get("lineCount") + " lines) - " + item.get("title"));
                }
            }
            return 0;
        }

        final String requested = parsed.positionals.get(0);
        final Map<String, Object> guide = findGuide(guides, requested);
        if (guide == null) {
            emitError(parsed.jsonOutput, "GUIDE_NOT_FOUND", "Unknown guide: " + requested, null, out, err);
            return 1;
        }
        final List<Map<String, Object>> sections = listOfMaps(guide.get("sections"));
        final List<Map<String, Object>> toc = buildToc(sections);

        if (parsed.section == null || parsed.section.isBlank()) {
            String content = null;
            int startLine = 1;
            int endLine = intVal(guide.get("lineCount"), 0);
            if (parsed.startLine != null || parsed.endLine != null) {
                final StringBuilder full = new StringBuilder();
                for (int i = 0; i < sections.size(); i++) {
                    if (i > 0) {
                        full.append('\n');
                    }
                    full.append(str(sections.get(i).get("content")));
                }
                final int[] range = new int[2];
                content = clipLines(full.toString(), 1, endLine, parsed.startLine, parsed.endLine, range);
                startLine = range[0];
                endLine = range[1];
            }
            return emitGuideResponse(
                    guide,
                    null,
                    startLine,
                    endLine,
                    content,
                    listOfStrings(guide.get("relatedOperations")),
                    toc,
                    parsed.jsonOutput,
                    out);
        }

        final int matchIndex = findSectionIndex(sections, parsed.section.strip());
        if (matchIndex < 0) {
            emitError(
                    parsed.jsonOutput,
                    "SECTION_NOT_FOUND",
                    "Section '" + parsed.section.strip() + "' was not found in guide '" + str(guide.get("id")) + "'.",
                    toc,
                    out,
                    err);
            return 1;
        }

        final Map<String, Object> primary = sections.get(matchIndex);
        final StringBuilder combined = new StringBuilder(str(primary.get("content")));
        final int baseStart = intVal(primary.get("startLine"), 1);
        int blockEnd = intVal(primary.get("endLine"), baseStart);
        final TreeSet<String> relatedOps = new TreeSet<>(listOfStrings(primary.get("relatedOperations")));
        if (intVal(primary.get("level"), 2) == 2) {
            for (int i = matchIndex + 1; i < sections.size(); i++) {
                final Map<String, Object> next = sections.get(i);
                if (intVal(next.get("level"), 2) <= 2) {
                    break;
                }
                combined.append('\n').append(str(next.get("content")));
                blockEnd = intVal(next.get("endLine"), blockEnd);
                relatedOps.addAll(listOfStrings(next.get("relatedOperations")));
            }
        }
        final int[] range = new int[2];
        final String content =
                clipLines(combined.toString(), baseStart, blockEnd, parsed.startLine, parsed.endLine, range);
        return emitGuideResponse(
                guide, primary, range[0], range[1], content, List.copyOf(relatedOps), toc, parsed.jsonOutput, out);
    }

    private static int emitGuideResponse(
            final Map<String, Object> guide,
            final Map<String, Object> section,
            final int startLine,
            final int endLine,
            final String content,
            final List<String> relatedOps,
            final List<Map<String, Object>> toc,
            final boolean jsonOutput,
            final PrintStream out) {
        if (jsonOutput) {
            final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
            root.put("ok", true);
            root.put("guideId", str(guide.get("id")));
            root.put("uri", str(guide.get("uri")));
            root.put("title", str(guide.get("title")));
            root.put("description", str(guide.get("description")));
            root.put("lineCount", intVal(guide.get("lineCount"), 0));
            root.put("startLine", startLine);
            root.put("endLine", endLine);
            root.put("relatedOperations", relatedOps);
            root.put("availableSections", toc);
            if (section != null) {
                root.put("sectionId", str(section.get("id")));
                root.put("sectionHeading", str(section.get("heading")));
                root.put("sectionLevel", intVal(section.get("level"), 2));
            }
            if (content != null) {
                root.put("content", content);
            }
            out.println(toJson(root));
        } else if (content != null) {
            out.println(content);
        } else {
            out.println(str(guide.get("title")) + " (" + str(guide.get("id")) + ", " + intVal(guide.get("lineCount"), 0)
                    + " lines)");
            for (final Map<String, Object> item : toc) {
                final String indent = intVal(item.get("level"), 2) >= 3 ? "    " : "  ";
                out.println(indent + str(item.get("heading")) + " [#" + str(item.get("id")) + ", L"
                        + item.get("startLine") + "-L" + item.get("endLine") + "]");
            }
        }
        return 0;
    }

    private static void printUsage(final Map<String, Object> catalog, final boolean jsonOutput, final PrintStream out) {
        final int opCount = listOfMaps(catalog.get("operations")).size();
        final int guideCount = listOfMaps(catalog.get("guides")).size();
        final List<String> commands = List.of(
                "help domains [--scope <scope>] [--output json|text]",
                "help domain <domain> [--scope <scope>] [--limit <n>] [--output json|text]",
                "help operation <name> [--scope <scope>] [--output json|text]",
                "help search <keywords...> [--type all|operation|guide] [--domain <domain>] [--scope <scope>] [--limit <n>] [--output json|text]",
                "help guide [<guide_id>] [--section <heading>] [--start-line <n>] [--end-line <n>] [--output json|text]");
        if (jsonOutput) {
            final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
            root.put("ok", true);
            root.put("operationCount", opCount);
            root.put("guideCount", guideCount);
            root.put("commands", commands);
            out.println(toJson(root));
        } else {
            out.println("Turboism MCP Offline Help (" + opCount + " operations, " + guideCount + " guides)");
            for (final String cmd : commands) {
                out.println("  " + cmd);
            }
        }
    }

    private static void emitError(
            final boolean jsonOutput,
            final String code,
            final String message,
            final List<Map<String, Object>> availableSections,
            final PrintStream out,
            final PrintStream err) {
        if (jsonOutput) {
            final LinkedHashMap<String, Object> errObj = new LinkedHashMap<>();
            errObj.put("code", code);
            errObj.put("message", message);
            final LinkedHashMap<String, Object> root = new LinkedHashMap<>();
            root.put("ok", false);
            root.put("error", errObj);
            if (availableSections != null && !availableSections.isEmpty()) {
                root.put("availableSections", availableSections);
            }
            out.println(toJson(root));
        } else {
            err.println(message);
        }
    }

    private static boolean matchesScope(final Map<String, Object> op, final String scope) {
        if ("all".equals(scope)) {
            return true;
        }
        if ("read_only".equals(scope)) {
            return Boolean.TRUE.equals(op.get("readOnly"));
        }
        return listOfStrings(op.get("scopes")).contains(scope);
    }

    private static Map<String, Object> findGuide(final List<Map<String, Object>> guides, final String idOrUri) {
        final String trimmed = idOrUri.strip();
        for (final Map<String, Object> g : guides) {
            if (trimmed.equals(str(g.get("id"))) || trimmed.equals(str(g.get("uri")))) {
                return g;
            }
        }
        final String lower = trimmed.toLowerCase(Locale.ROOT);
        for (final Map<String, Object> g : guides) {
            if (str(g.get("id")).toLowerCase(Locale.ROOT).equals(lower)
                    || str(g.get("title")).toLowerCase(Locale.ROOT).equals(lower)) {
                return g;
            }
        }
        return null;
    }

    private static List<Map<String, Object>> buildToc(final List<Map<String, Object>> sections) {
        final ArrayList<Map<String, Object>> toc = new ArrayList<>(sections.size());
        for (final Map<String, Object> s : sections) {
            final LinkedHashMap<String, Object> item = new LinkedHashMap<>();
            item.put("id", str(s.get("id")));
            item.put("heading", str(s.get("heading")));
            item.put("level", intVal(s.get("level"), 2));
            item.put("parentHeading", str(s.get("parentHeading")));
            item.put("startLine", intVal(s.get("startLine"), 1));
            item.put("endLine", intVal(s.get("endLine"), 1));
            item.put("relatedOperations", listOfStrings(s.get("relatedOperations")));
            toc.add(item);
        }
        return toc;
    }

    private static int findSectionIndex(final List<Map<String, Object>> sections, final String query) {
        final String lower = query.toLowerCase(Locale.ROOT);
        final String slug = slugify(query);
        for (int i = 0; i < sections.size(); i++) {
            final Map<String, Object> s = sections.get(i);
            final String id = str(s.get("id"));
            if (id.equalsIgnoreCase(lower)
                    || id.equals(slug)
                    || str(s.get("heading")).toLowerCase(Locale.ROOT).equals(lower)) {
                return i;
            }
        }
        for (int i = 0; i < sections.size(); i++) {
            final Map<String, Object> s = sections.get(i);
            if (str(s.get("heading")).toLowerCase(Locale.ROOT).startsWith(lower)
                    || str(s.get("id")).startsWith(slug)) {
                return i;
            }
        }
        for (int i = 0; i < sections.size(); i++) {
            if (str(sections.get(i).get("heading")).toLowerCase(Locale.ROOT).contains(lower)) {
                return i;
            }
        }
        return -1;
    }

    private static String clipLines(
            final String content,
            final int baseStart,
            final int baseEnd,
            final Integer reqStart,
            final Integer reqEnd,
            final int[] outRange) {
        if (reqStart == null && reqEnd == null) {
            outRange[0] = baseStart;
            outRange[1] = baseEnd;
            return content;
        }
        final String[] lines = content.split("\n", -1);
        final int effectiveStart = reqStart == null ? baseStart : Math.max(baseStart, reqStart);
        final int effectiveEnd = reqEnd == null ? baseEnd : Math.min(baseEnd, reqEnd);
        if (effectiveStart > effectiveEnd) {
            outRange[0] = effectiveStart;
            outRange[1] = effectiveEnd;
            return "";
        }
        final int fromIdx = Math.max(0, effectiveStart - baseStart);
        final int toIdx = Math.min(lines.length - 1, effectiveEnd - baseStart);
        final StringBuilder out = new StringBuilder();
        for (int i = fromIdx; i <= toIdx; i++) {
            if (i > fromIdx) {
                out.append('\n');
            }
            out.append(lines[i]);
        }
        outRange[0] = baseStart + fromIdx;
        outRange[1] = baseStart + toIdx;
        return out.toString();
    }

    private static List<String> tokenize(final String lowerQuery) {
        return McpBridgeHelpCodec.tokenize(lowerQuery);
    }

    private static String slugify(final String heading) {
        return McpBridgeHelpCodec.slugify(heading);
    }

    private static HelpArgs parseHelpArgs(final Path defaultStateDir, final String[] args) {
        Path stateDir = defaultStateDir;
        int start = 0;
        if (args.length > 0 && "help".equals(args[0])) {
            start = 1;
        } else if (args.length >= 2 && "help".equals(args[1])) {
            if (args[0] != null && !args[0].isBlank()) {
                stateDir = Path.of(args[0]);
            }
            start = 2;
        }
        String subcommand = "";
        final ArrayList<String> positionals = new ArrayList<>();
        boolean jsonOutput = false;
        String scope = "all";
        int limit = DEFAULT_LIMIT;
        String domain = null;
        String type = "all";
        String section = null;
        Integer startLine = null;
        Integer endLine = null;
        String catalogPath = null;

        for (int i = start; i < args.length; i++) {
            final String arg = args[i];
            if (arg == null || arg.isBlank()) {
                continue;
            }
            if ("--output".equals(arg)) {
                jsonOutput = parseOutput(reqVal(arg, args, ++i));
            } else if (arg.startsWith("--output=")) {
                jsonOutput = parseOutput(arg.substring("--output=".length()));
            } else if ("--scope".equals(arg)) {
                scope = parseScope(reqVal(arg, args, ++i));
            } else if (arg.startsWith("--scope=")) {
                scope = parseScope(arg.substring("--scope=".length()));
            } else if ("--limit".equals(arg)) {
                limit = parseInt("--limit", reqVal(arg, args, ++i), 1, MAX_LIST_LIMIT);
            } else if (arg.startsWith("--limit=")) {
                limit = parseInt("--limit", arg.substring("--limit=".length()), 1, MAX_LIST_LIMIT);
            } else if ("--domain".equals(arg)) {
                domain = reqVal(arg, args, ++i);
            } else if (arg.startsWith("--domain=")) {
                domain = reqInline("--domain", arg.substring("--domain=".length()));
            } else if ("--type".equals(arg)) {
                type = parseType(reqVal(arg, args, ++i));
            } else if (arg.startsWith("--type=")) {
                type = parseType(arg.substring("--type=".length()));
            } else if ("--section".equals(arg)) {
                section = reqVal(arg, args, ++i);
            } else if (arg.startsWith("--section=")) {
                section = reqInline("--section", arg.substring("--section=".length()));
            } else if ("--start-line".equals(arg)) {
                startLine = parseInt("--start-line", reqVal(arg, args, ++i), 1, Integer.MAX_VALUE);
            } else if (arg.startsWith("--start-line=")) {
                startLine = parseInt("--start-line", arg.substring("--start-line=".length()), 1, Integer.MAX_VALUE);
            } else if ("--end-line".equals(arg)) {
                endLine = parseInt("--end-line", reqVal(arg, args, ++i), 1, Integer.MAX_VALUE);
            } else if (arg.startsWith("--end-line=")) {
                endLine = parseInt("--end-line", arg.substring("--end-line=".length()), 1, Integer.MAX_VALUE);
            } else if ("--state-dir".equals(arg)) {
                stateDir = Path.of(reqVal(arg, args, ++i));
            } else if (arg.startsWith("--state-dir=")) {
                stateDir = Path.of(reqInline("--state-dir", arg.substring("--state-dir=".length())));
            } else if ("--catalog".equals(arg)) {
                catalogPath = reqVal(arg, args, ++i);
            } else if (arg.startsWith("--catalog=")) {
                catalogPath = reqInline("--catalog", arg.substring("--catalog=".length()));
            } else if (arg.startsWith("--")) {
                throw new IllegalArgumentException("Unknown option: " + arg);
            } else if (subcommand.isEmpty()) {
                subcommand = arg.strip().toLowerCase(Locale.ROOT);
            } else {
                positionals.add(arg.strip());
            }
        }
        return new HelpArgs(
                stateDir,
                catalogPath,
                subcommand,
                List.copyOf(positionals),
                jsonOutput,
                scope,
                limit,
                domain,
                type,
                section,
                startLine,
                endLine);
    }

    private static String reqVal(final String flag, final String[] args, final int idx) {
        if (idx >= args.length || args[idx] == null || args[idx].isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return args[idx].strip();
    }

    private static String reqInline(final String flag, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return value.strip();
    }

    private static boolean parseOutput(final String value) {
        final String norm = value.strip().toLowerCase(Locale.ROOT);
        if ("json".equals(norm)) {
            return true;
        }
        if ("text".equals(norm)) {
            return false;
        }
        throw new IllegalArgumentException("Unsupported --output value: '" + value + "' (expected json or text)");
    }

    private static String parseScope(final String value) {
        final String norm = value.strip().toLowerCase(Locale.ROOT);
        if (VALID_SCOPES.contains(norm)) {
            return norm;
        }
        throw new IllegalArgumentException("Unsupported --scope value: '" + value
                + "' (expected read_only, modeling, animation, authoring, or all)");
    }

    private static String parseType(final String value) {
        final String norm = value.strip().toLowerCase(Locale.ROOT);
        if (VALID_TYPES.contains(norm)) {
            return norm;
        }
        throw new IllegalArgumentException(
                "Unsupported --type value: '" + value + "' (expected all, operation, or guide)");
    }

    private static int parseInt(final String flag, final String value, final int min, final int max) {
        final int parsed;
        try {
            parsed = Integer.parseInt(value.strip());
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(flag + " must be an integer: '" + value + "'", failure);
        }
        if (parsed < min || parsed > max) {
            throw new IllegalArgumentException(flag + " must be between " + min + " and " + max);
        }
        return parsed;
    }

    private static String str(final Object value) {
        return McpBridgeHelpCodec.str(value);
    }

    private static int intVal(final Object value, final int fallback) {
        return McpBridgeHelpCodec.intVal(value, fallback);
    }

    private static List<Map<String, Object>> listOfMaps(final Object raw) {
        return McpBridgeHelpCodec.listOfMaps(raw);
    }

    private static List<String> listOfStrings(final Object raw) {
        return McpBridgeHelpCodec.listOfStrings(raw);
    }

    private static String toJson(final Object value) {
        return McpBridgeHelpCodec.toJson(value);
    }

    private static final class HelpArgs {
        final Path stateDir;
        final String catalogPath;
        final String subcommand;
        final List<String> positionals;
        final boolean jsonOutput;
        final String scope;
        final int limit;
        final String domain;
        final String type;
        final String section;
        final Integer startLine;
        final Integer endLine;

        HelpArgs(
                final Path stateDir,
                final String catalogPath,
                final String subcommand,
                final List<String> positionals,
                final boolean jsonOutput,
                final String scope,
                final int limit,
                final String domain,
                final String type,
                final String section,
                final Integer startLine,
                final Integer endLine) {
            this.stateDir = stateDir;
            this.catalogPath = catalogPath;
            this.subcommand = subcommand;
            this.positionals = positionals;
            this.jsonOutput = jsonOutput;
            this.scope = scope;
            this.limit = limit;
            this.domain = domain;
            this.type = type;
            this.section = section;
            this.startLine = startLine;
            this.endLine = endLine;
        }
    }
}
