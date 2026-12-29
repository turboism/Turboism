package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Offline CLI entry point shipped inside the MCP plugin JAR.
 *
 * <p>Reads the bundled {@code META-INF/turboism/mcp/help-catalog.json} snapshot (or an explicit
 * {@code --catalog <path>} file) without starting Cubism Editor or opening any network socket.</p>
 */
public final class McpHelpCli {

    private static final Set<String> VALID_SCOPES = Set.of("all", "read_only", "modeling", "animation", "authoring");
    private static final Set<String> VALID_TYPES = Set.of("all", "operation", "guide", "guide_section");

    private McpHelpCli() {}

    /**
     * Standalone CLI entry point for querying the bundled MCP help catalog from the plugin JAR.
     *
     * @param args CLI arguments (for example {@code domains}, {@code search "blend shape" --output json},
     *     {@code operation turboism.blend_shapes.write}, {@code guide modeling-reference --section Head})
     */
    public static void main(final String[] args) {
        final PrintStream utf8Out = new PrintStream(System.out, true, java.nio.charset.StandardCharsets.UTF_8);
        final PrintStream utf8Err = new PrintStream(System.err, true, java.nio.charset.StandardCharsets.UTF_8);
        final int exitCode = execute(args, utf8Out, utf8Err);
        if (exitCode != 0) {
            throw new IllegalStateException("turboism-mcp-help exited with status " + exitCode);
        }
    }

    /**
     * Executes a help CLI invocation, loading either {@code --catalog <path>} or the JAR-bundled
     * snapshot.
     *
     * @param args raw CLI arguments
     * @param out stdout stream
     * @param err stderr stream
     * @return process exit code ({@code 0} on success, non-zero on error)
     */
    public static int execute(final String[] args, final PrintStream out, final PrintStream err) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        final ParsedArgs parsed;
        try {
            parsed = parseArgs(args);
        } catch (IllegalArgumentException failure) {
            err.println("turboism-mcp-help: " + failure.getMessage());
            return 2;
        }
        final McpHelpCatalog catalog;
        try {
            if (parsed.catalogPath() != null) {
                catalog = McpHelpSnapshotCodec.decode(Files.readAllBytes(Path.of(parsed.catalogPath())));
            } else {
                catalog = McpHelpSnapshotCodec.loadBundled();
            }
        } catch (IOException failure) {
            err.println("turboism-mcp-help: unable to load help catalog snapshot: " + failure.getMessage());
            return 1;
        }
        return run(catalog, parsed, out, err);
    }

    /**
     * Executes a help CLI invocation against an already-loaded {@link McpHelpCatalog}.
     *
     * @param catalog loaded help catalog
     * @param args raw CLI arguments
     * @param out stdout stream
     * @param err stderr stream
     * @return process exit code ({@code 0} on success, non-zero on error)
     */
    public static int run(
            final McpHelpCatalog catalog, final String[] args, final PrintStream out, final PrintStream err) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        final ParsedArgs parsed;
        try {
            parsed = parseArgs(args);
        } catch (IllegalArgumentException failure) {
            err.println("turboism-mcp-help: " + failure.getMessage());
            return 2;
        }
        return run(catalog, parsed, out, err);
    }

    private static int run(
            final McpHelpCatalog catalog, final ParsedArgs parsed, final PrintStream out, final PrintStream err) {
        final String subcommand = parsed.subcommand();
        return switch (subcommand) {
            case "", "usage" -> {
                printUsage(parsed.jsonOutput(), catalog, out);
                yield 0;
            }
            case "domains" -> handleDomains(catalog, parsed, out);
            case "domain" -> handleDomain(catalog, parsed, out, err);
            case "operation", "op" -> handleOperation(catalog, parsed, out, err);
            case "search" -> handleSearch(catalog, parsed, out, err);
            case "guide", "guides" -> handleGuide(catalog, parsed, out, err);
            default -> {
                err.println("turboism-mcp-help: unknown subcommand '" + subcommand
                        + "' (expected domains, domain, operation, search, or guide)");
                yield 2;
            }
        };
    }

    private static int handleDomains(final McpHelpCatalog catalog, final ParsedArgs parsed, final PrintStream out) {
        final ArrayList<Map<String, Object>> items = new ArrayList<>();
        for (final McpHelpCatalog.DomainEntry d : catalog.domains()) {
            int count = 0;
            int read = 0;
            int write = 0;
            for (final McpHelpCatalog.OperationEntry op : catalog.operationsInDomain(d.domain())) {
                if (!matchesScope(op, parsed.scope())) {
                    continue;
                }
                count++;
                if (op.readOnly()) {
                    read++;
                } else {
                    write++;
                }
            }
            if (count == 0) {
                continue;
            }
            items.add(linked(
                    entry("domain", d.domain()),
                    entry("toolCount", count),
                    entry("readCount", read),
                    entry("writeCount", write),
                    entry("scopes", d.scopes())));
        }
        if (parsed.jsonOutput()) {
            out.println(Json.stringify(linked(
                    entry("ok", true),
                    entry("scope", parsed.scope()),
                    entry("total", items.size()),
                    entry("domains", items))));
        } else {
            out.println("Domains (scope=" + parsed.scope() + ", total=" + items.size() + "):");
            for (final Map<String, Object> item : items) {
                out.println("  " + item.get("domain") + " (" + item.get("toolCount") + " ops: " + item.get("readCount")
                        + " read, " + item.get("writeCount") + " write)");
            }
        }
        return 0;
    }

    private static int handleDomain(
            final McpHelpCatalog catalog, final ParsedArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals().isEmpty()) {
            err.println("turboism-mcp-help: domain name is required (usage: help domain <domain>)");
            return 2;
        }
        final String requestedDomain = parsed.positionals().get(0);
        final List<McpHelpCatalog.OperationEntry> ops = catalog.operationsInDomain(requestedDomain);
        if (ops.isEmpty()) {
            final Map<String, Object> errorPayload = linked(
                    entry("ok", false),
                    entry(
                            "error",
                            linked(
                                    entry("code", "UNKNOWN_DOMAIN"),
                                    entry("message", "Unknown domain: " + requestedDomain))));
            if (parsed.jsonOutput()) {
                out.println(Json.stringify(errorPayload));
            } else {
                err.println("Unknown domain: " + requestedDomain);
            }
            return 1;
        }
        final ArrayList<Map<String, Object>> filtered = new ArrayList<>();
        for (final McpHelpCatalog.OperationEntry op : ops) {
            if (!matchesScope(op, parsed.scope())) {
                continue;
            }
            filtered.add(linked(
                    entry("name", op.name()),
                    entry("portableName", op.portableName()),
                    entry("op", op.op()),
                    entry("title", op.title()),
                    entry("description", op.description()),
                    entry("effect", op.effect()),
                    entry("readOnly", op.readOnly()),
                    entry("scopes", op.scopes()),
                    entry(
                            "relatedGuides",
                            op.relatedGuides().stream()
                                    .map(McpHelpSnapshotCodec::encodeGuideRef)
                                    .toList())));
        }
        final int total = filtered.size();
        final List<Map<String, Object>> limited =
                total <= parsed.limit() ? filtered : filtered.subList(0, parsed.limit());
        if (parsed.jsonOutput()) {
            out.println(Json.stringify(linked(
                    entry("ok", true),
                    entry("domain", ops.get(0).domain()),
                    entry("scope", parsed.scope()),
                    entry("total", total),
                    entry("limit", parsed.limit()),
                    entry("operations", limited))));
        } else {
            out.println("Domain " + ops.get(0).domain() + " (scope=" + parsed.scope() + ", total=" + total + "):");
            for (final Map<String, Object> op : limited) {
                out.println("  " + op.get("name") + " [" + op.get("effect") + "] - " + op.get("title"));
            }
        }
        return 0;
    }

    private static int handleOperation(
            final McpHelpCatalog catalog, final ParsedArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals().isEmpty()) {
            err.println("turboism-mcp-help: operation name is required (usage: help operation <name>)");
            return 2;
        }
        final String requested = parsed.positionals().get(0);
        final McpHelpCatalog.OperationEntry op = catalog.findOperation(requested);
        if (op == null) {
            if (parsed.jsonOutput()) {
                out.println(Json.stringify(linked(
                        entry("ok", false),
                        entry(
                                "error",
                                linked(
                                        entry("code", "UNKNOWN_OPERATION"),
                                        entry("message", "Unknown operation: " + requested))))));
            } else {
                err.println("Unknown operation: " + requested);
            }
            return 1;
        }
        final boolean inScope = matchesScope(op, parsed.scope());
        final LinkedHashMap<String, Object> payload = linked(
                entry("ok", true),
                entry("name", op.name()),
                entry("portableName", op.portableName()),
                entry("domain", op.domain()),
                entry("op", op.op()),
                entry("familyTool", op.familyTool()),
                entry("title", op.title()),
                entry("description", op.description()),
                entry("effect", op.effect()),
                entry("readOnly", op.readOnly()),
                entry("inScope", inScope),
                entry("scopes", op.scopes()),
                entry("inputSchema", op.inputSchema()));
        if (op.outputSchema() != null) {
            payload.put("outputSchema", op.outputSchema());
        }
        payload.put(
                "relatedGuides",
                op.relatedGuides().stream()
                        .map(McpHelpSnapshotCodec::encodeGuideRef)
                        .toList());
        if (parsed.jsonOutput()) {
            out.println(Json.stringify(payload));
        } else {
            out.println(op.name() + " (" + op.portableName() + ")");
            out.println("  Domain: " + op.domain() + " | Effect: " + op.effect() + " | Scopes: "
                    + String.join(", ", op.scopes()));
            out.println("  Title: " + op.title());
            if (!op.description().isEmpty()) {
                out.println("  Description: " + op.description());
            }
            if (!op.inputFields().isEmpty()) {
                out.println("  Input fields:");
                for (final McpHelpCatalog.FieldSummary field : op.inputFields()) {
                    out.println("    - " + field.name() + " (" + field.type()
                            + (field.required() ? ", required" : "") + ")"
                            + (field.description().isEmpty() ? "" : ": " + field.description()));
                }
            }
            if (!op.relatedGuides().isEmpty()) {
                out.println("  Related guides:");
                for (final McpHelpCatalog.GuideRef ref : op.relatedGuides()) {
                    out.println("    - " + ref.guideId() + " :: " + ref.sectionHeading());
                }
            }
        }
        return 0;
    }

    private static int handleSearch(
            final McpHelpCatalog catalog, final ParsedArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals().isEmpty()) {
            err.println("turboism-mcp-help: search keywords are required (usage: help search <keywords...>)");
            return 2;
        }
        final String query = String.join(" ", parsed.positionals());
        final boolean readOnly = "read_only".equals(parsed.scope());
        final McpHelpSearchEngine.SearchResult result = McpHelpSearchEngine.search(
                catalog,
                new McpHelpSearchEngine.SearchRequest(
                        query, parsed.type(), parsed.domain(), parsed.scope(), readOnly, false, parsed.limit()));
        if (parsed.jsonOutput()) {
            final ArrayList<Map<String, Object>> hitMaps =
                    new ArrayList<>(result.hits().size());
            for (final McpHelpSearchEngine.SearchHit hit : result.hits()) {
                hitMaps.add(encodeSearchHit(hit));
            }
            out.println(Json.stringify(linked(
                    entry("ok", true),
                    entry("query", result.query()),
                    entry("scope", parsed.scope()),
                    entry("total", result.total()),
                    entry("limit", result.limit()),
                    entry("results", hitMaps))));
        } else {
            out.println("Search \"" + result.query() + "\" (scope=" + parsed.scope() + ", total=" + result.total()
                    + ", showing=" + result.hits().size() + "):");
            for (final McpHelpSearchEngine.SearchHit hit : result.hits()) {
                if ("operation".equals(hit.type())) {
                    final McpHelpCatalog.OperationEntry op = hit.operation();
                    out.println("  [" + hit.score() + "] operation " + op.name() + " (" + op.effect() + ") - "
                            + op.title());
                } else {
                    out.println("  [" + hit.score() + "] guide " + hit.guide().id() + " :: "
                            + hit.section().heading() + " (L" + hit.section().startLine() + "-L"
                            + hit.section().endLine() + ")");
                }
                if (!hit.snippet().isEmpty()) {
                    out.println("      " + hit.snippet());
                }
            }
        }
        return 0;
    }

    private static int handleGuide(
            final McpHelpCatalog catalog, final ParsedArgs parsed, final PrintStream out, final PrintStream err) {
        if (parsed.positionals().isEmpty()) {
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
                        entry("relatedOperations", g.relatedOperations())));
            }
            if (parsed.jsonOutput()) {
                out.println(Json.stringify(
                        linked(entry("ok", true), entry("total", guides.size()), entry("guides", guides))));
            } else {
                out.println("Bundled guides (" + guides.size() + "):");
                for (final McpHelpCatalog.GuideEntry g : catalog.guides()) {
                    out.println("  " + g.id() + " (" + g.sections().size() + " sections, " + g.lineCount()
                            + " lines) - " + g.title());
                }
            }
            return 0;
        }
        final String guideId = parsed.positionals().get(0);
        final McpHelpGuideReader.GuideReadResult read =
                McpHelpGuideReader.read(catalog, guideId, parsed.section(), parsed.startLine(), parsed.endLine());
        if (!read.ok()) {
            final LinkedHashMap<String, Object> errorPayload = linked(
                    entry("ok", false),
                    entry("error", linked(entry("code", read.errorCode()), entry("message", read.errorMessage()))));
            if (!read.availableSections().isEmpty()) {
                errorPayload.put("availableSections", encodeToc(read.availableSections()));
            }
            if (parsed.jsonOutput()) {
                out.println(Json.stringify(errorPayload));
            } else {
                err.println(read.errorMessage());
            }
            return 1;
        }
        final McpHelpCatalog.GuideEntry guide = read.guide();
        final LinkedHashMap<String, Object> payload = linked(
                entry("ok", true),
                entry("guideId", guide.id()),
                entry("uri", guide.uri()),
                entry("title", guide.title()),
                entry("description", guide.description()),
                entry("lineCount", guide.lineCount()),
                entry("startLine", read.startLine()),
                entry("endLine", read.endLine()),
                entry("relatedOperations", read.relatedOperations()),
                entry("availableSections", encodeToc(read.availableSections())));
        if (read.section() != null) {
            payload.put("sectionId", read.section().id());
            payload.put("sectionHeading", read.section().heading());
            payload.put("sectionLevel", read.section().level());
        }
        if (read.content() != null) {
            payload.put("content", read.content());
        }
        if (parsed.jsonOutput()) {
            out.println(Json.stringify(payload));
        } else if (read.content() != null) {
            out.println(read.content());
        } else {
            out.println(guide.title() + " (" + guide.id() + ", " + guide.lineCount() + " lines)");
            for (final McpHelpGuideReader.SectionTocItem item : read.availableSections()) {
                final String indent = item.level() >= 3 ? "    " : "  ";
                out.println(indent + item.heading() + " [#" + item.id() + ", L" + item.startLine() + "-L"
                        + item.endLine() + "]");
            }
        }
        return 0;
    }

    /**
     * Encodes a {@link McpHelpSearchEngine.SearchHit} into a JSON-ready map shared by CLI and MCP.
     *
     * @param hit search hit to encode
     * @return ordered map representation
     */
    public static Map<String, Object> encodeSearchHit(final McpHelpSearchEngine.SearchHit hit) {
        if ("operation".equals(hit.type())) {
            final McpHelpCatalog.OperationEntry op = hit.operation();
            return linked(
                    entry("type", "operation"),
                    entry("score", hit.score()),
                    entry("matchedFields", hit.matchedFields()),
                    entry("snippet", hit.snippet()),
                    entry("name", op.name()),
                    entry("portableName", op.portableName()),
                    entry("domain", op.domain()),
                    entry("op", op.op()),
                    entry("familyTool", op.familyTool()),
                    entry("title", op.title()),
                    entry("description", op.description()),
                    entry("effect", op.effect()),
                    entry("readOnly", op.readOnly()),
                    entry("inScope", hit.inScope()),
                    entry("scopes", op.scopes()),
                    entry(
                            "relatedGuides",
                            op.relatedGuides().stream()
                                    .map(McpHelpSnapshotCodec::encodeGuideRef)
                                    .toList()));
        }
        final McpHelpCatalog.GuideEntry guide = hit.guide();
        final McpHelpCatalog.GuideSection section = hit.section();
        return linked(
                entry("type", "guide_section"),
                entry("score", hit.score()),
                entry("matchedFields", hit.matchedFields()),
                entry("snippet", hit.snippet()),
                entry("guideId", guide.id()),
                entry("guideUri", guide.uri()),
                entry("guideTitle", guide.title()),
                entry("sectionId", section.id()),
                entry("heading", section.heading()),
                entry("level", section.level()),
                entry("startLine", section.startLine()),
                entry("endLine", section.endLine()),
                entry("relatedOperations", section.relatedOperations()));
    }

    /**
     * Encodes a guide TOC list into JSON-ready maps.
     *
     * @param toc section TOC items
     * @return list of ordered maps
     */
    public static List<Map<String, Object>> encodeToc(final List<McpHelpGuideReader.SectionTocItem> toc) {
        final ArrayList<Map<String, Object>> out = new ArrayList<>(toc.size());
        for (final McpHelpGuideReader.SectionTocItem item : toc) {
            out.add(linked(
                    entry("id", item.id()),
                    entry("heading", item.heading()),
                    entry("level", item.level()),
                    entry("parentHeading", item.parentHeading()),
                    entry("startLine", item.startLine()),
                    entry("endLine", item.endLine()),
                    entry("relatedOperations", item.relatedOperations())));
        }
        return out;
    }

    private static void printUsage(final boolean jsonOutput, final McpHelpCatalog catalog, final PrintStream out) {
        if (jsonOutput) {
            out.println(
                    Json.stringify(
                            linked(
                                    entry("ok", true),
                                    entry("operationCount", catalog.operations().size()),
                                    entry("guideCount", catalog.guides().size()),
                                    entry(
                                            "commands",
                                            List.of(
                                                    "help domains [--scope <scope>] [--output json|text]",
                                                    "help domain <domain> [--scope <scope>] [--limit <n>] [--output json|text]",
                                                    "help operation <name> [--scope <scope>] [--output json|text]",
                                                    "help search <keywords...> [--type all|operation|guide] [--domain <domain>] [--scope <scope>] [--limit <n>] [--output json|text]",
                                                    "help guide [<guide_id>] [--section <heading>] [--start-line <n>] [--end-line <n>] [--output json|text]")))));
        } else {
            out.println("Turboism MCP Offline Help (" + catalog.operations().size() + " operations, "
                    + catalog.guides().size() + " guides)");
            out.println("  help domains [--scope <scope>] [--output json|text]");
            out.println("  help domain <domain> [--scope <scope>] [--limit <n>] [--output json|text]");
            out.println("  help operation <name> [--scope <scope>] [--output json|text]");
            out.println(
                    "  help search <keywords...> [--type all|operation|guide] [--domain <domain>] [--scope <scope>] [--limit <n>] [--output json|text]");
            out.println(
                    "  help guide [<guide_id>] [--section <heading>] [--start-line <n>] [--end-line <n>] [--output json|text]");
        }
    }

    private static boolean matchesScope(final McpHelpCatalog.OperationEntry op, final String scope) {
        if ("all".equals(scope)) {
            return true;
        }
        if ("read_only".equals(scope)) {
            return op.readOnly();
        }
        return op.scopes().contains(scope);
    }

    private static ParsedArgs parseArgs(final String[] rawArgs) {
        int startIndex = 0;
        if (rawArgs != null && rawArgs.length > 0 && "help".equals(rawArgs[0])) {
            startIndex = 1;
        }
        String subcommand = "";
        final ArrayList<String> positionals = new ArrayList<>();
        boolean jsonOutput = false;
        String scope = "all";
        int limit = McpHelpSearchEngine.DEFAULT_LIMIT;
        String domain = null;
        String type = "all";
        String section = null;
        Integer startLine = null;
        Integer endLine = null;
        String catalogPath = null;

        if (rawArgs != null) {
            for (int i = startIndex; i < rawArgs.length; i++) {
                final String arg = rawArgs[i];
                if (arg == null || arg.isBlank()) {
                    continue;
                }
                if ("--output".equals(arg)) {
                    jsonOutput = parseOutputFormat(requireValue(arg, rawArgs, ++i));
                } else if (arg.startsWith("--output=")) {
                    jsonOutput = parseOutputFormat(arg.substring("--output=".length()));
                } else if ("--scope".equals(arg)) {
                    scope = parseScope(requireValue(arg, rawArgs, ++i));
                } else if (arg.startsWith("--scope=")) {
                    scope = parseScope(arg.substring("--scope=".length()));
                } else if ("--limit".equals(arg)) {
                    limit = parsePositiveInt("--limit", requireValue(arg, rawArgs, ++i), 1, 256);
                } else if (arg.startsWith("--limit=")) {
                    limit = parsePositiveInt("--limit", arg.substring("--limit=".length()), 1, 256);
                } else if ("--domain".equals(arg)) {
                    domain = requireValue(arg, rawArgs, ++i);
                } else if (arg.startsWith("--domain=")) {
                    domain = requireInlineValue("--domain", arg.substring("--domain=".length()));
                } else if ("--type".equals(arg)) {
                    type = parseType(requireValue(arg, rawArgs, ++i));
                } else if (arg.startsWith("--type=")) {
                    type = parseType(arg.substring("--type=".length()));
                } else if ("--section".equals(arg)) {
                    section = requireValue(arg, rawArgs, ++i);
                } else if (arg.startsWith("--section=")) {
                    section = requireInlineValue("--section", arg.substring("--section=".length()));
                } else if ("--start-line".equals(arg)) {
                    startLine = parsePositiveInt("--start-line", requireValue(arg, rawArgs, ++i), 1, Integer.MAX_VALUE);
                } else if (arg.startsWith("--start-line=")) {
                    startLine = parsePositiveInt(
                            "--start-line", arg.substring("--start-line=".length()), 1, Integer.MAX_VALUE);
                } else if ("--end-line".equals(arg)) {
                    endLine = parsePositiveInt("--end-line", requireValue(arg, rawArgs, ++i), 1, Integer.MAX_VALUE);
                } else if (arg.startsWith("--end-line=")) {
                    endLine =
                            parsePositiveInt("--end-line", arg.substring("--end-line=".length()), 1, Integer.MAX_VALUE);
                } else if ("--catalog".equals(arg)) {
                    catalogPath = requireValue(arg, rawArgs, ++i);
                } else if (arg.startsWith("--catalog=")) {
                    catalogPath = requireInlineValue("--catalog", arg.substring("--catalog=".length()));
                } else if (arg.startsWith("--")) {
                    throw new IllegalArgumentException("Unknown option: " + arg);
                } else if (subcommand.isEmpty()) {
                    subcommand = arg.strip().toLowerCase(Locale.ROOT);
                } else {
                    positionals.add(arg.strip());
                }
            }
        }
        return new ParsedArgs(
                subcommand,
                List.copyOf(positionals),
                jsonOutput,
                scope,
                limit,
                domain,
                type,
                section,
                startLine,
                endLine,
                catalogPath);
    }

    private static String requireValue(final String flag, final String[] args, final int index) {
        if (index >= args.length || args[index] == null || args[index].isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return args[index].strip();
    }

    private static String requireInlineValue(final String flag, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return value.strip();
    }

    private static boolean parseOutputFormat(final String value) {
        final String normalized = value.strip().toLowerCase(Locale.ROOT);
        if ("json".equals(normalized)) {
            return true;
        }
        if ("text".equals(normalized)) {
            return false;
        }
        throw new IllegalArgumentException("Unsupported --output value: '" + value + "' (expected json or text)");
    }

    private static String parseScope(final String value) {
        final String normalized = value.strip().toLowerCase(Locale.ROOT);
        if (VALID_SCOPES.contains(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException("Unsupported --scope value: '" + value
                + "' (expected read_only, modeling, animation, authoring, or all)");
    }

    private static String parseType(final String value) {
        final String normalized = value.strip().toLowerCase(Locale.ROOT);
        if (VALID_TYPES.contains(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException(
                "Unsupported --type value: '" + value + "' (expected all, operation, or guide)");
    }

    private static int parsePositiveInt(final String flag, final String value, final int min, final int max) {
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

    private record ParsedArgs(
            String subcommand,
            List<String> positionals,
            boolean jsonOutput,
            String scope,
            int limit,
            String domain,
            String type,
            String section,
            Integer startLine,
            Integer endLine,
            String catalogPath) {}
}
