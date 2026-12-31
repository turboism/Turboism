package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpAccessToken;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that the MCP plugin README files stay synchronized with the live public tool and
 * resource catalog exposed by {@link McpHttpServer}.
 */
final class McpReadmeCatalogDriftTest {

    private static final List<ReadmeSpec> README_SPECS = List.of(
            new ReadmeSpec(
                    "README.md",
                    Pattern.compile("\\|\\s*Public catalog\\s*\\|\\s*(\\d+)\\s+tools\\s*·\\s*(\\d+)\\s+resources\\b"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### Tools",
                    "### Resources",
                    "## Changelog"),
            new ReadmeSpec(
                    "README_zh.md",
                    Pattern.compile("\\|\\s*公开目录\\s*\\|\\s*(\\d+)\\s*个工具\\s*·\\s*(\\d+)\\s*个资源"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### 工具",
                    "### 资源",
                    "## 更新日志"),
            new ReadmeSpec(
                    "README_ja.md",
                    Pattern.compile("\\|\\s*公開カタログ\\s*\\|\\s*(\\d+)\\s*ツール\\s*·\\s*(\\d+)\\s*リソース"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### ツール",
                    "### リソース",
                    "## 変更履歴"),
            new ReadmeSpec(
                    "README_ko.md",
                    Pattern.compile("\\|\\s*공개 카탈로그\\s*\\|\\s*(\\d+)\\s*도구\\s*·\\s*(\\d+)\\s*리소스"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### 도구",
                    "### 리소스",
                    "## 변경 이력"));

    private static final List<String> REQUIRED_IDEMPOTENCY_TOKENS = List.of(
            "OUTCOME_UNKNOWN",
            "retryWithSameId",
            "REQUEST_IN_FLIGHT",
            "IDEMPOTENCY_CONFLICT",
            "REPLAY_PAYLOAD_TOO_LARGE",
            "SESSION_CLOSED");

    private static final Set<String> ALLOWED_SYSTEM_PROPERTIES = Set.of(
            "turboism.mcp.port",
            "turboism.mcp.requestsPerMinute",
            "turboism.mcp.requireAuthForRead",
            "turboism.mcp.autoPortFallback",
            "turboism.mcp.maxPortProbeCount",
            "turboism.mcp.bridge.sse");

    private static final Set<String> ALLOWED_UNDECLARED_RUNTIME_PERMISSIONS =
            Set.of("turboism.host.unsafe", "turboism.ui.workspace.modify");

    /**
     * Explicit allowlist of non-parameter protocol, output-concept, filename, or native API tokens
     * that legitimately appear in backticks inside README tool-table descriptions.
     */
    private static final Set<String> ALLOWED_NON_PARAMETER_TABLE_TOKENS = Set.of(
            "transactionEligible",
            "model3.json",
            "model.moc3",
            "export.zip",
            "preview.zip",
            "original.zip",
            "ffmpeg",
            "updateMesh",
            "soloSwitch",
            "bundleScoped",
            "includeAudio",
            "hotReloadSafe",
            "projectLoaded",
            "projectPath",
            "model3JsonName",
            "baseState");

    private static final Set<String> TRANSACTION_META_TOOLS =
            Set.of("turboism.transaction.execute", "turboism.capabilities.read");

    private static final Pattern TOOL_ROW_PATTERN = Pattern.compile("^\\|\\s*`(turboism\\.[a-z0-9_.]+)`\\s*\\|");
    private static final Pattern TOOL_ROW_WITH_DESC_PATTERN =
            Pattern.compile("^\\|\\s*`(turboism\\.[a-z0-9_.]+)`\\s*\\|\\s*(.*?)\\s*\\|$");
    private static final Pattern RESOURCE_ROW_PATTERN = Pattern.compile("^\\|\\s*`(turboism://[^`]+)`\\s*\\|");
    private static final Pattern BACKTICK_SPAN_PATTERN = Pattern.compile("`([^`]+)`");
    private static final Pattern PARAMETER_KEY_PATTERN =
            Pattern.compile("^[a-z][a-zA-Z0-9_]*(\\[\\])?(\\.[a-z][a-zA-Z0-9_]*(\\[\\])?)*$");
    private static final Pattern BACKTICK_TURBOISM_IDENTIFIER_PATTERN =
            Pattern.compile("`(?:-D)?(turboism\\.[a-zA-Z0-9_.*-]+)(?:=[^`\\r\\n]+|\\([^`\\r\\n]*\\))?`");
    private static final Pattern POSITIVE_TX_ELIGIBLE_PATTERN = Pattern.compile(
            "(?:`?transactionEligible`?\\s*(?::\\s*true\\b|为\\s*`?true`?|は\\s*`?true`?|is\\s+`?true`?))");
    private static final Pattern NEGATIVE_TX_ELIGIBLE_PATTERN = Pattern.compile(
            "(?:\\bnot\\s+`?transactionEligible`?|`?transactionEligible`?\\s*(?::\\s*false\\b|为\\s*`?false`?|は\\s*`?false`?|is\\s+`?false`?))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PARENTHESIZED_GROUP_PATTERN = Pattern.compile("\\(([^()]+)\\)");
    private static final Pattern MARKDOWN_HEADING_PATTERN = Pattern.compile("^(#{2,5})\\s+(.+)$");
    private static final Pattern CHANGELOG_VERSION_PATTERN = Pattern.compile("^###\\s+(\\d+\\.\\d+\\.\\d+)$");

    @TempDir
    Path temporaryDirectory;

    @Test
    void readmesMatchLiveMcpServerToolsAndResources() throws Exception {
        final LiveCatalog liveCatalog = queryLiveCatalog();
        final Set<String> liveToolSet = Set.copyOf(liveCatalog.toolNames());
        final Set<String> liveResourceSet = Set.copyOf(liveCatalog.resourceUris());
        final int liveToolCount = liveToolSet.size();
        final int liveResourceCount = liveResourceSet.size();
        assertTrue(liveToolCount > 0, "Live MCP server must expose at least one tool");
        assertTrue(liveResourceCount > 0, "Live MCP server must expose at least one resource");

        final Path mcpDir = resolveRepoRoot().resolve("plugins/mcp");
        for (final ReadmeSpec spec : README_SPECS) {
            final Path readmePath = mcpDir.resolve(spec.fileName());
            assertTrue(Files.isRegularFile(readmePath), "Expected README file at " + readmePath);
            final String content = Files.readString(readmePath, StandardCharsets.UTF_8);

            final Matcher catalogMatcher = spec.catalogSummaryPattern().matcher(content);
            assertTrue(
                    catalogMatcher.find(),
                    spec.fileName() + " must declare a Public catalog summary row with tool and resource counts");
            final int documentedTools = Integer.parseInt(catalogMatcher.group(1));
            final int documentedResources = Integer.parseInt(catalogMatcher.group(2));
            assertEquals(
                    liveToolCount,
                    documentedTools,
                    spec.fileName() + " Public catalog tool count drifted from live McpHttpServer tools/list");
            assertEquals(
                    liveResourceCount,
                    documentedResources,
                    spec.fileName() + " Public catalog resource count drifted from live McpHttpServer resources/list");

            final Matcher capabilityMatcher = spec.mcpToolsCapabilityPattern().matcher(content);
            assertTrue(
                    capabilityMatcher.find(),
                    spec.fileName() + " Capabilities table must include an `mcp.tools` row with a tool count");
            final int capabilityTools = Integer.parseInt(capabilityMatcher.group(1));
            assertEquals(
                    liveToolCount,
                    capabilityTools,
                    spec.fileName() + " Capabilities `mcp.tools` count drifted from live McpHttpServer tools/list");

            final List<String> lines = Files.readAllLines(readmePath, StandardCharsets.UTF_8);

            final TableExtractionResult toolTable =
                    extractTableEntries(lines, spec.toolsSectionHeading(), TOOL_ROW_PATTERN);
            assertTrue(
                    toolTable.sectionFound(),
                    "plugins/mcp/" + spec.fileName() + " is missing tools section heading `"
                            + spec.toolsSectionHeading() + "`");
            assertTrue(
                    toolTable.duplicates().isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " `"
                            + spec.toolsSectionHeading()
                            + "` table contains "
                            + toolTable.duplicates().size()
                            + " duplicate MCP tool(s): "
                            + String.join(
                                    ", ",
                                    toolTable.duplicates().stream().sorted().toList()));

            final List<String> missingTools = liveToolSet.stream()
                    .filter(name -> !toolTable.entries().contains(name))
                    .sorted()
                    .toList();
            assertTrue(
                    missingTools.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " `"
                            + spec.toolsSectionHeading()
                            + "` table is missing "
                            + missingTools.size()
                            + " live MCP tool(s): "
                            + String.join(", ", missingTools));

            final List<String> extraTools = toolTable.entries().stream()
                    .filter(name -> !liveToolSet.contains(name))
                    .sorted()
                    .toList();
            assertTrue(
                    extraTools.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " `"
                            + spec.toolsSectionHeading()
                            + "` table contains "
                            + extraTools.size()
                            + " unregistered/ghost MCP tool(s): "
                            + String.join(", ", extraTools));

            final TableExtractionResult resourceTable =
                    extractTableEntries(lines, spec.resourcesSectionHeading(), RESOURCE_ROW_PATTERN);
            assertTrue(
                    resourceTable.sectionFound(),
                    "plugins/mcp/" + spec.fileName() + " is missing resources section heading `"
                            + spec.resourcesSectionHeading() + "`");
            assertTrue(
                    resourceTable.duplicates().isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " `"
                            + spec.resourcesSectionHeading()
                            + "` table contains "
                            + resourceTable.duplicates().size()
                            + " duplicate MCP resource(s): "
                            + String.join(
                                    ", ",
                                    resourceTable.duplicates().stream().sorted().toList()));

            final List<String> missingResources = liveResourceSet.stream()
                    .filter(uri -> !resourceTable.entries().contains(uri))
                    .sorted()
                    .toList();
            assertTrue(
                    missingResources.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " `"
                            + spec.resourcesSectionHeading()
                            + "` table is missing "
                            + missingResources.size()
                            + " live MCP resource(s): "
                            + String.join(", ", missingResources));

            final List<String> extraResources = resourceTable.entries().stream()
                    .filter(uri -> !liveResourceSet.contains(uri))
                    .sorted()
                    .toList();
            assertTrue(
                    extraResources.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " `"
                            + spec.resourcesSectionHeading()
                            + "` table contains "
                            + extraResources.size()
                            + " unregistered/ghost MCP resource(s): "
                            + String.join(", ", extraResources));

            final List<String> missingProtocolTokens = REQUIRED_IDEMPOTENCY_TOKENS.stream()
                    .filter(token -> !content.contains(token))
                    .toList();
            assertTrue(
                    missingProtocolTokens.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " is missing required write-idempotency / response-replay protocol token(s): "
                            + String.join(", ", missingProtocolTokens));

            final List<String> missingMetaTools = liveCatalog.metaToolNames().stream()
                    .filter(name -> !content.contains("`" + name + "`"))
                    .sorted()
                    .toList();
            assertTrue(
                    missingMetaTools.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " is missing live meta-discovery tool reference(s): "
                            + String.join(", ", missingMetaTools));
        }
    }

    @Test
    void readmesContainNoUnknownTurboismReferences() throws Exception {
        final LiveCatalog liveCatalog = queryLiveCatalog();
        final Set<String> liveToolSet = new LinkedHashSet<>(liveCatalog.toolNames());
        liveToolSet.addAll(liveCatalog.metaToolNames());
        final Path mcpDir = resolveRepoRoot().resolve("plugins/mcp");
        final Set<String> declaredPermissions = loadDeclaredRuntimePermissions(mcpDir);
        assertFalse(declaredPermissions.isEmpty(), "plugin.json must declare at least one runtime permission");

        for (final ReadmeSpec spec : README_SPECS) {
            final Path readmePath = mcpDir.resolve(spec.fileName());
            assertTrue(Files.isRegularFile(readmePath), "Expected README file at " + readmePath);
            final List<String> lines = Files.readAllLines(readmePath, StandardCharsets.UTF_8);

            final Set<String> unknownIdentifiers = new LinkedHashSet<>();
            for (int i = 0; i < lines.size(); i++) {
                final Matcher matcher = BACKTICK_TURBOISM_IDENTIFIER_PATTERN.matcher(lines.get(i));
                while (matcher.find()) {
                    final String identifier = matcher.group(1);
                    if (!liveToolSet.contains(identifier)
                            && !isAllowedNonToolIdentifier(identifier, liveToolSet, declaredPermissions)) {
                        unknownIdentifiers.add(identifier + " (L" + (i + 1) + ")");
                    }
                }
            }

            assertTrue(
                    unknownIdentifiers.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " contains "
                            + unknownIdentifiers.size()
                            + " unregistered/unknown turboism.* reference(s): "
                            + String.join(", ", unknownIdentifiers));
        }
    }

    @Test
    void localizedReadmesMatchEnglishHeadingStructureAndChangelogVersions() throws Exception {
        final Path mcpDir = resolveRepoRoot().resolve("plugins/mcp");
        final ReadmeSpec englishSpec = README_SPECS.get(0);
        final ReadmeStructure englishStructure = parseReadmeStructure(
                Files.readAllLines(mcpDir.resolve(englishSpec.fileName()), StandardCharsets.UTF_8), englishSpec);
        assertTrue(
                englishStructure.changelogSectionFound(),
                "plugins/mcp/" + englishSpec.fileName() + " must contain changelog heading `"
                        + englishSpec.changelogSectionHeading() + "`");
        assertFalse(
                englishStructure.changelogVersions().isEmpty(),
                "plugins/mcp/" + englishSpec.fileName() + " must declare changelog version headings");
        assertTrue(
                englishStructure.duplicateChangelogVersions().isEmpty(),
                "plugins/mcp/" + englishSpec.fileName() + " contains duplicate changelog version(s): "
                        + String.join(", ", englishStructure.duplicateChangelogVersions()));

        final List<Integer> englishLevels = englishStructure.nonChangelogHeadings().stream()
                .map(HeadingEntry::level)
                .toList();
        final Set<String> englishVersionSet = Set.copyOf(englishStructure.changelogVersions());

        for (int i = 1; i < README_SPECS.size(); i++) {
            final ReadmeSpec spec = README_SPECS.get(i);
            final Path readmePath = mcpDir.resolve(spec.fileName());
            final ReadmeStructure localizedStructure =
                    parseReadmeStructure(Files.readAllLines(readmePath, StandardCharsets.UTF_8), spec);
            assertTrue(
                    localizedStructure.changelogSectionFound(),
                    "plugins/mcp/" + spec.fileName() + " is missing changelog heading `"
                            + spec.changelogSectionHeading() + "`");
            assertTrue(
                    localizedStructure.duplicateChangelogVersions().isEmpty(),
                    "plugins/mcp/" + spec.fileName() + " contains duplicate changelog version(s): "
                            + String.join(", ", localizedStructure.duplicateChangelogVersions()));

            final List<Integer> localizedLevels = localizedStructure.nonChangelogHeadings().stream()
                    .map(HeadingEntry::level)
                    .toList();
            assertEquals(
                    englishLevels,
                    localizedLevels,
                    () -> buildHeadingStructureMismatchMessage(
                            spec.fileName(),
                            englishStructure.nonChangelogHeadings(),
                            localizedStructure.nonChangelogHeadings()));

            final Set<String> localizedVersionSet = Set.copyOf(localizedStructure.changelogVersions());
            final List<String> missingVersions = englishStructure.changelogVersions().stream()
                    .filter(version -> !localizedVersionSet.contains(version))
                    .toList();
            assertTrue(
                    missingVersions.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " is missing "
                            + missingVersions.size()
                            + " changelog version(s) present in README.md: "
                            + String.join(", ", missingVersions));

            final List<String> extraVersions = localizedStructure.changelogVersions().stream()
                    .filter(version -> !englishVersionSet.contains(version))
                    .toList();
            assertTrue(
                    extraVersions.isEmpty(),
                    "plugins/mcp/"
                            + spec.fileName()
                            + " contains "
                            + extraVersions.size()
                            + " unexpected changelog version(s) absent from README.md: "
                            + String.join(", ", extraVersions));

            assertEquals(
                    englishStructure.changelogVersions(),
                    localizedStructure.changelogVersions(),
                    "plugins/mcp/" + spec.fileName() + " changelog version ordering drifted from README.md");
        }
    }

    @Test
    void readmesToolTableParameterKeysMatchLiveSchemas() throws Exception {
        final McpToolCatalog catalog = buildProductionToolCatalog();
        final Map<String, SchemaTokens> schemaTokensByTool = new LinkedHashMap<>();
        for (final McpRegisteredTool tool : catalog.registrations()) {
            schemaTokensByTool.put(tool.name(), extractSchemaTokens(tool.publicDefinition()));
        }
        final Path mcpDir = resolveRepoRoot().resolve("plugins/mcp");
        final List<String> violations = new ArrayList<>();

        for (final ReadmeSpec spec : README_SPECS) {
            final Path readmePath = mcpDir.resolve(spec.fileName());
            final List<String> lines = Files.readAllLines(readmePath, StandardCharsets.UTF_8);
            boolean inToolsSection = false;
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i);
                if (line.equals(spec.toolsSectionHeading())) {
                    inToolsSection = true;
                    continue;
                }
                if (inToolsSection && (line.startsWith("### ") || line.startsWith("## "))) {
                    break;
                }
                if (!inToolsSection) {
                    continue;
                }
                final Matcher rowMatcher = TOOL_ROW_WITH_DESC_PATTERN.matcher(line);
                if (!rowMatcher.matches()) {
                    continue;
                }
                final String toolName = rowMatcher.group(1);
                final String description = rowMatcher.group(2);
                final SchemaTokens tokens = schemaTokensByTool.get(toolName);
                if (tokens == null) {
                    continue;
                }
                final Matcher spanMatcher = BACKTICK_SPAN_PATTERN.matcher(description);
                while (spanMatcher.find()) {
                    final String rawToken = spanMatcher.group(1).strip();
                    final String candidateKey = extractParameterKey(rawToken);
                    if (!PARAMETER_KEY_PATTERN.matcher(candidateKey).matches()) {
                        continue;
                    }
                    if (schemaTokensByTool.containsKey(candidateKey)
                            || ALLOWED_NON_PARAMETER_TABLE_TOKENS.contains(candidateKey)) {
                        continue;
                    }
                    final boolean matchesSchema = candidateKey.contains(".") || candidateKey.contains("[]")
                            ? tokens.nestedPaths().contains(candidateKey)
                            : tokens.leafProperties().contains(candidateKey)
                                    || tokens.enumValues().contains(candidateKey);
                    if (!matchesSchema) {
                        violations.add("plugins/mcp/"
                                + spec.fileName()
                                + ":L"
                                + (i + 1)
                                + " ("
                                + toolName
                                + ") documents unknown parameter/field `"
                                + rawToken
                                + "`");
                    }
                }
            }
        }

        assertTrue(
                violations.isEmpty(),
                "MCP README tool tables contain "
                        + violations.size()
                        + " undocumented/mismatched schema parameter key(s):\n - "
                        + String.join("\n - ", violations));
    }

    @Test
    void readmesTransactionEligibleDeclarationsMatchLiveCatalog() throws Exception {
        final McpToolCatalog catalog = buildProductionToolCatalog();
        final Map<String, Boolean> liveEligibility = new LinkedHashMap<>();
        for (final McpRegisteredTool tool : catalog.registrations()) {
            liveEligibility.put(tool.name(), tool.transactionEligible());
        }
        final Path mcpDir = resolveRepoRoot().resolve("plugins/mcp");
        final List<String> violations = new ArrayList<>();

        for (final ReadmeSpec spec : README_SPECS) {
            final Path readmePath = mcpDir.resolve(spec.fileName());
            final List<String> lines = Files.readAllLines(readmePath, StandardCharsets.UTF_8);
            final Map<String, List<String>> positiveDecls = new LinkedHashMap<>();
            final Map<String, List<String>> negativeDecls = new LinkedHashMap<>();
            boolean inCodeBlock = false;
            final Set<String> sectionSubjectTools = new LinkedHashSet<>();

            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i);
                final int lineNumber = i + 1;
                if (line.stripLeading().startsWith("```")) {
                    inCodeBlock = !inCodeBlock;
                    continue;
                }
                if (inCodeBlock) {
                    continue;
                }
                if (line.startsWith("## ") || line.startsWith("### ")) {
                    sectionSubjectTools.clear();
                    continue;
                }
                final Matcher rowMatcher = TOOL_ROW_WITH_DESC_PATTERN.matcher(line);
                if (rowMatcher.matches()) {
                    final String toolName = rowMatcher.group(1);
                    final String desc = rowMatcher.group(2);
                    if (POSITIVE_TX_ELIGIBLE_PATTERN.matcher(desc).find()) {
                        positiveDecls
                                .computeIfAbsent(toolName, ignored -> new ArrayList<>())
                                .add("L" + lineNumber);
                    }
                    if (NEGATIVE_TX_ELIGIBLE_PATTERN.matcher(desc).find()) {
                        negativeDecls
                                .computeIfAbsent(toolName, ignored -> new ArrayList<>())
                                .add("L" + lineNumber);
                    }
                    continue;
                }

                final boolean hasPositive =
                        POSITIVE_TX_ELIGIBLE_PATTERN.matcher(line).find();
                final boolean hasNegative =
                        NEGATIVE_TX_ELIGIBLE_PATTERN.matcher(line).find();
                final List<String> lineTools = extractSubjectToolRefs(line, liveEligibility.keySet());
                if (!hasPositive && !hasNegative) {
                    sectionSubjectTools.addAll(lineTools);
                    continue;
                }

                final String[] sentences = line.split("(?<=[.!?])\\s+|(?<=。)");
                final Set<String> seenInLine = new LinkedHashSet<>();
                for (final String sentence : sentences) {
                    final List<String> allSentenceTools = extractSubjectToolRefs(sentence, liveEligibility.keySet());
                    final Matcher posMatcher = POSITIVE_TX_ELIGIBLE_PATTERN.matcher(sentence);
                    while (posMatcher.find()) {
                        final List<String> precedingTools = extractSubjectToolRefs(
                                sentence.substring(0, posMatcher.start()), liveEligibility.keySet());
                        final Set<String> targets =
                                resolveTransactionTargets(precedingTools, seenInLine, sectionSubjectTools);
                        for (final String target : targets) {
                            positiveDecls
                                    .computeIfAbsent(target, ignored -> new ArrayList<>())
                                    .add("L" + lineNumber);
                        }
                    }
                    final Matcher negMatcher = NEGATIVE_TX_ELIGIBLE_PATTERN.matcher(sentence);
                    while (negMatcher.find()) {
                        final List<String> precedingTools = extractSubjectToolRefs(
                                sentence.substring(0, negMatcher.start()), liveEligibility.keySet());
                        final Set<String> targets =
                                resolveTransactionTargets(precedingTools, seenInLine, sectionSubjectTools);
                        for (final String target : targets) {
                            negativeDecls
                                    .computeIfAbsent(target, ignored -> new ArrayList<>())
                                    .add("L" + lineNumber);
                        }
                    }
                    seenInLine.addAll(allSentenceTools);
                }
                sectionSubjectTools.addAll(lineTools);
            }

            for (final Map.Entry<String, List<String>> entry : positiveDecls.entrySet()) {
                final String toolName = entry.getKey();
                if (!Boolean.TRUE.equals(liveEligibility.get(toolName))) {
                    violations.add("plugins/mcp/"
                            + spec.fileName()
                            + " ("
                            + String.join(", ", entry.getValue())
                            + ") declares `"
                            + toolName
                            + "` as transactionEligible: true, but live catalog reports transactionEligible="
                            + liveEligibility.get(toolName));
                }
            }
            for (final Map.Entry<String, List<String>> entry : negativeDecls.entrySet()) {
                final String toolName = entry.getKey();
                if (!Boolean.FALSE.equals(liveEligibility.get(toolName))) {
                    violations.add("plugins/mcp/"
                            + spec.fileName()
                            + " ("
                            + String.join(", ", entry.getValue())
                            + ") declares `"
                            + toolName
                            + "` as not transactionEligible, but live catalog reports transactionEligible="
                            + liveEligibility.get(toolName));
                }
                if (positiveDecls.containsKey(toolName)) {
                    violations.add("plugins/mcp/"
                            + spec.fileName()
                            + " has contradictory transactionEligible declarations for `"
                            + toolName
                            + "`: positive at "
                            + String.join(", ", positiveDecls.get(toolName))
                            + " vs negative at "
                            + String.join(", ", entry.getValue()));
                }
            }
        }

        assertTrue(
                violations.isEmpty(),
                "MCP README transactionEligible declarations drifted from live catalog:\n - "
                        + String.join("\n - ", violations));
    }

    @Test
    void readmesAwaitTimeoutMsJobListMatchesLiveSchemas() throws Exception {
        final McpToolCatalog catalog = buildProductionToolCatalog();
        final Set<String> liveAwaitTools = new TreeSet<>();
        for (final McpRegisteredTool tool : catalog.registrations()) {
            if (declaresTopLevelInputProperty(tool.publicDefinition(), "awaitTimeoutMs")) {
                liveAwaitTools.add(tool.name());
            }
        }
        assertFalse(liveAwaitTools.isEmpty(), "Live MCP catalog must have at least one tool declaring awaitTimeoutMs");

        final Path mcpDir = resolveRepoRoot().resolve("plugins/mcp");
        final List<String> violations = new ArrayList<>();
        boolean verifiedEnglishList = false;

        for (final ReadmeSpec spec : README_SPECS) {
            final Path readmePath = mcpDir.resolve(spec.fileName());
            final List<String> lines = Files.readAllLines(readmePath, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i);
                if (!line.contains("`awaitTimeoutMs`") || !line.contains("notifications/turboism/job_completed")) {
                    continue;
                }
                final Matcher groupMatcher = PARENTHESIZED_GROUP_PATTERN.matcher(line);
                while (groupMatcher.find()) {
                    final String group = groupMatcher.group(1);
                    final List<String> tokens = new ArrayList<>();
                    final Matcher spanMatcher = BACKTICK_SPAN_PATTERN.matcher(group);
                    while (spanMatcher.find()) {
                        final String tok = spanMatcher.group(1).strip();
                        if (tok.contains(".")) {
                            tokens.add(tok);
                        }
                    }
                    if (tokens.size() < 2) {
                        continue;
                    }
                    if ("README.md".equals(spec.fileName())) {
                        verifiedEnglishList = true;
                    }
                    final int lineNumber = i + 1;
                    final List<String> unprefixed = tokens.stream()
                            .filter(tok -> !tok.startsWith("turboism."))
                            .toList();
                    if (!unprefixed.isEmpty()) {
                        violations.add("plugins/mcp/"
                                + spec.fileName()
                                + ":L"
                                + lineNumber
                                + " awaitTimeoutMs list contains non-canonical unprefixed tool name(s): "
                                + String.join(", ", unprefixed));
                    }
                    final Set<String> documented = new TreeSet<>(tokens);
                    final List<String> missing = liveAwaitTools.stream()
                            .filter(tool -> !documented.contains(tool))
                            .toList();
                    if (!missing.isEmpty()) {
                        violations.add("plugins/mcp/"
                                + spec.fileName()
                                + ":L"
                                + lineNumber
                                + " awaitTimeoutMs list is missing live awaitTimeoutMs tool(s): "
                                + String.join(", ", missing));
                    }
                    final List<String> extra = documented.stream()
                            .filter(tool -> !liveAwaitTools.contains(tool))
                            .toList();
                    if (!extra.isEmpty()) {
                        violations.add("plugins/mcp/"
                                + spec.fileName()
                                + ":L"
                                + lineNumber
                                + " awaitTimeoutMs list contains tool(s) that do not declare awaitTimeoutMs: "
                                + String.join(", ", extra));
                    }
                }
            }
        }

        assertTrue(
                verifiedEnglishList,
                "plugins/mcp/README.md must enumerate the canonical awaitTimeoutMs async job tool list");
        assertTrue(
                violations.isEmpty(),
                "MCP README awaitTimeoutMs async job list drifted from live schemas:\n - "
                        + String.join("\n - ", violations));
    }

    private McpToolCatalog buildProductionToolCatalog() {
        final FakeReadServices reads = new FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                new MutableObjects(),
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                reads.cubism,
                reads.cubism.history(),
                WorkspaceService.unavailable(),
                WorkspaceLayoutService.unavailable(),
                McpServerLauncher.Dependencies.emptyDiagnostics(),
                EditorCommandService.unavailable(),
                new FakeDirectUiScheduler(),
                temporaryDirectory,
                0,
                120,
                false);
        return McpServerLauncher.productionToolCatalog(deps);
    }

    private static SchemaTokens extractSchemaTokens(final Map<String, Object> toolDefinition) {
        final Set<String> leafProperties = new LinkedHashSet<>();
        final Set<String> nestedPaths = new LinkedHashSet<>();
        final Set<String> enumValues = new LinkedHashSet<>();
        collectSchemaTokens(toolDefinition.get("inputSchema"), "", leafProperties, nestedPaths, enumValues);
        collectSchemaTokens(toolDefinition.get("outputSchema"), "", leafProperties, nestedPaths, enumValues);
        return new SchemaTokens(Set.copyOf(leafProperties), Set.copyOf(nestedPaths), Set.copyOf(enumValues));
    }

    private static void collectSchemaTokens(
            final Object schemaObj,
            final String prefix,
            final Set<String> leafProperties,
            final Set<String> nestedPaths,
            final Set<String> enumValues) {
        if (!(schemaObj instanceof Map<?, ?> schema)) {
            return;
        }
        final Object enumObj = schema.get("enum");
        if (enumObj instanceof List<?> values) {
            for (final Object value : values) {
                if (value instanceof String text) {
                    enumValues.add(text);
                }
            }
        }
        final Object constObj = schema.get("const");
        if (constObj instanceof String text) {
            enumValues.add(text);
        }
        final Object propsObj = schema.get("properties");
        if (propsObj instanceof Map<?, ?> props) {
            for (final Map.Entry<?, ?> entry : props.entrySet()) {
                final String key = String.valueOf(entry.getKey());
                leafProperties.add(key);
                final String fullPath = prefix.isEmpty() ? key : prefix + "." + key;
                if (!prefix.isEmpty()) {
                    nestedPaths.add(fullPath);
                }
                collectSchemaTokens(entry.getValue(), key, leafProperties, nestedPaths, enumValues);
                if (!prefix.isEmpty()) {
                    collectSchemaTokens(entry.getValue(), fullPath, leafProperties, nestedPaths, enumValues);
                }
            }
        }
        final Object itemsObj = schema.get("items");
        if (itemsObj instanceof Map<?, ?>) {
            final String arrayPrefix = prefix.isEmpty() ? "" : prefix + "[]";
            collectSchemaTokens(itemsObj, arrayPrefix, leafProperties, nestedPaths, enumValues);
        }
        for (final String combinator : List.of("oneOf", "anyOf", "allOf")) {
            final Object subObj = schema.get(combinator);
            if (subObj instanceof List<?> subSchemas) {
                for (final Object sub : subSchemas) {
                    collectSchemaTokens(sub, prefix, leafProperties, nestedPaths, enumValues);
                }
            }
        }
    }

    private static String extractParameterKey(final String rawToken) {
        if (rawToken.contains(":") && !rawToken.startsWith("turboism://")) {
            return rawToken.substring(0, rawToken.indexOf(':')).strip();
        }
        return rawToken;
    }

    private static Set<String> resolveTransactionTargets(
            final List<String> precedingSentenceTools,
            final Set<String> seenInLine,
            final Set<String> sectionSubjectTools) {
        final Set<String> targets = new LinkedHashSet<>();
        if (!precedingSentenceTools.isEmpty()) {
            targets.addAll(precedingSentenceTools);
        } else if (!seenInLine.isEmpty()) {
            targets.addAll(seenInLine);
        } else {
            targets.addAll(sectionSubjectTools);
        }
        return targets;
    }

    private static List<String> extractSubjectToolRefs(final String text, final Set<String> liveToolSet) {
        final List<String> found = new ArrayList<>();
        final Matcher matcher = BACKTICK_TURBOISM_IDENTIFIER_PATTERN.matcher(text);
        while (matcher.find()) {
            final String id = matcher.group(1);
            if (liveToolSet.contains(id) && !TRANSACTION_META_TOOLS.contains(id)) {
                found.add(id);
            }
        }
        return found;
    }

    private static boolean declaresTopLevelInputProperty(
            final Map<String, Object> toolDefinition, final String propertyName) {
        final Object inputSchema = toolDefinition.get("inputSchema");
        if (!(inputSchema instanceof Map<?, ?> schema)) {
            return false;
        }
        final Object props = schema.get("properties");
        return props instanceof Map<?, ?> map && map.containsKey(propertyName);
    }

    private LiveCatalog queryLiveCatalog() throws Exception {
        final FakeReadServices reads = new FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                new MutableObjects(),
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                reads.cubism,
                reads.cubism.history(),
                WorkspaceService.unavailable(),
                WorkspaceLayoutService.unavailable(),
                McpServerLauncher.Dependencies.emptyDiagnostics(),
                EditorCommandService.unavailable(),
                new FakeDirectUiScheduler(),
                temporaryDirectory,
                0,
                120,
                false);
        final HttpClient client =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            final String token = Files.readString(
                            temporaryDirectory.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                    .strip();
            final HttpResponse<byte[]> init = postJsonRpc(
                    client,
                    server.endpoint(),
                    token,
                    null,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            1,
                            "method",
                            "initialize",
                            "params",
                            Map.of(
                                    "protocolVersion",
                                    McpProtocol.VERSION,
                                    "capabilities",
                                    Map.of(),
                                    "clientInfo",
                                    Map.of("name", "readme-drift-test", "version", "1.0"))));
            assertEquals(200, init.statusCode());
            final String sessionId = init.headers().firstValue("MCP-Session-Id").orElseThrow();
            assertFalse(sessionId.isBlank());

            final HttpResponse<byte[]> initialized = postJsonRpc(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    Map.of("jsonrpc", "2.0", "method", "notifications/initialized"));
            assertEquals(202, initialized.statusCode());

            final Set<String> toolNames = new LinkedHashSet<>();
            Object toolCursor = null;
            int requestId = 2;
            do {
                final Map<String, Object> params = toolCursor == null ? Map.of() : Map.of("cursor", toolCursor);
                final HttpResponse<byte[]> response = postJsonRpc(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        Map.of("jsonrpc", "2.0", "id", requestId++, "method", "tools/list", "params", params));
                assertEquals(200, response.statusCode());
                final Map<?, ?> payload = jsonRpcResult(response);
                for (final Object entry : asList(payload.get("tools"))) {
                    toolNames.add(String.valueOf(asMap(entry).get("name")));
                }
                toolCursor = payload.get("nextCursor");
            } while (toolCursor != null);

            final Set<String> resourceUris = new LinkedHashSet<>();
            Object resourceCursor = null;
            do {
                final Map<String, Object> params = resourceCursor == null ? Map.of() : Map.of("cursor", resourceCursor);
                final HttpResponse<byte[]> response = postJsonRpc(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        Map.of("jsonrpc", "2.0", "id", requestId++, "method", "resources/list", "params", params));
                assertEquals(200, response.statusCode());
                final Map<?, ?> payload = jsonRpcResult(response);
                for (final Object entry : asList(payload.get("resources"))) {
                    resourceUris.add(String.valueOf(asMap(entry).get("uri")));
                }
                resourceCursor = payload.get("nextCursor");
            } while (resourceCursor != null);

            final Set<String> metaToolNames = new LinkedHashSet<>();
            final HttpResponse<byte[]> minInit = postJsonRpc(
                    client,
                    server.endpoint(),
                    token,
                    null,
                    Map.of("X-Turboism-Tool-Shape", "minimal"),
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            requestId++,
                            "method",
                            "initialize",
                            "params",
                            Map.of(
                                    "protocolVersion",
                                    McpProtocol.VERSION,
                                    "capabilities",
                                    Map.of(),
                                    "clientInfo",
                                    Map.of("name", "readme-drift-minimal", "version", "1.0"))));
            assertEquals(200, minInit.statusCode());
            final String minSessionId =
                    minInit.headers().firstValue("MCP-Session-Id").orElseThrow();
            assertEquals(
                    202,
                    postJsonRpc(
                                    client,
                                    server.endpoint(),
                                    token,
                                    minSessionId,
                                    Map.of("X-Turboism-Tool-Shape", "minimal"),
                                    Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))
                            .statusCode());
            final HttpResponse<byte[]> minList = postJsonRpc(
                    client,
                    server.endpoint(),
                    token,
                    minSessionId,
                    Map.of("X-Turboism-Tool-Shape", "minimal"),
                    Map.of("jsonrpc", "2.0", "id", requestId++, "method", "tools/list", "params", Map.of()));
            assertEquals(200, minList.statusCode());
            for (final Object entry : asList(jsonRpcResult(minList).get("tools"))) {
                final String name = String.valueOf(asMap(entry).get("name"));
                if (name.startsWith("turboism.catalog.")) {
                    metaToolNames.add(name);
                }
            }

            return new LiveCatalog(List.copyOf(toolNames), List.copyOf(metaToolNames), List.copyOf(resourceUris));
        }
    }

    private static HttpResponse<byte[]> postJsonRpc(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final Map<String, Object> payload)
            throws Exception {
        return postJsonRpc(client, endpoint, token, sessionId, Map.of(), payload);
    }

    private static HttpResponse<byte[]> postJsonRpc(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final Map<String, String> extraHeaders,
            final Map<String, Object> payload)
            throws Exception {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json, text/event-stream")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .header("MCP-Protocol-Version", McpProtocol.VERSION);
        if (sessionId != null) {
            builder.header("MCP-Session-Id", sessionId);
        }
        extraHeaders.forEach(builder::header);
        builder.POST(HttpRequest.BodyPublishers.ofString(Json.stringify(payload), StandardCharsets.UTF_8));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static Map<?, ?> jsonRpcResult(final HttpResponse<byte[]> response) {
        final Map<?, ?> envelope = asMap(Json.parseObject(response.body()));
        return asMap(envelope.get("result"));
    }

    private static Map<?, ?> asMap(final Object value) {
        return assertInstanceOf(Map.class, value);
    }

    private static List<?> asList(final Object value) {
        return assertInstanceOf(List.class, value);
    }

    private static TableExtractionResult extractTableEntries(
            final List<String> lines, final String sectionHeading, final Pattern rowPattern) {
        final Set<String> entries = new LinkedHashSet<>();
        final List<String> duplicates = new ArrayList<>();
        boolean sectionFound = false;
        boolean inSection = false;
        for (final String line : lines) {
            if (line.equals(sectionHeading)) {
                sectionFound = true;
                inSection = true;
                continue;
            }
            if (inSection && (line.startsWith("### ") || line.startsWith("## "))) {
                break;
            }
            if (inSection) {
                final Matcher matcher = rowPattern.matcher(line);
                if (matcher.find()) {
                    final String entry = matcher.group(1);
                    if (!entries.add(entry)) {
                        duplicates.add(entry);
                    }
                }
            }
        }
        return new TableExtractionResult(sectionFound, entries, List.copyOf(duplicates));
    }

    private static Set<String> loadDeclaredRuntimePermissions(final Path mcpDir) throws IOException {
        final Path pluginJsonPath = mcpDir.resolve("src/main/resources/META-INF/turboism/plugin.json");
        assertTrue(Files.isRegularFile(pluginJsonPath), "Expected plugin descriptor at " + pluginJsonPath);
        final Map<?, ?> descriptor = asMap(Json.parseObject(Files.readAllBytes(pluginJsonPath)));
        final Set<String> permissions = new LinkedHashSet<>();
        for (final Object entry : asList(descriptor.get("permissions"))) {
            permissions.add(String.valueOf(asMap(entry).get("id")));
        }
        return Set.copyOf(permissions);
    }

    private static boolean isAllowedNonToolIdentifier(
            final String identifier, final Set<String> liveToolSet, final Set<String> declaredPermissions) {
        if (declaredPermissions.contains(identifier)
                || ALLOWED_UNDECLARED_RUNTIME_PERMISSIONS.contains(identifier)
                || ALLOWED_SYSTEM_PROPERTIES.contains(identifier)) {
            return true;
        }
        if (identifier.endsWith(".*")) {
            final String prefix = identifier.substring(0, identifier.length() - 1);
            return liveToolSet.stream().anyMatch(tool -> tool.startsWith(prefix));
        }
        return false;
    }

    private static ReadmeStructure parseReadmeStructure(final List<String> lines, final ReadmeSpec spec) {
        final List<HeadingEntry> nonChangelogHeadings = new ArrayList<>();
        final List<String> changelogVersions = new ArrayList<>();
        final Set<String> seenVersions = new LinkedHashSet<>();
        final List<String> duplicateVersions = new ArrayList<>();
        boolean inCodeBlock = false;
        boolean changelogSectionFound = false;
        boolean inChangelogSection = false;

        for (int i = 0; i < lines.size(); i++) {
            final String line = lines.get(i);
            if (line.stripLeading().startsWith("```")) {
                inCodeBlock = !inCodeBlock;
                continue;
            }
            if (inCodeBlock) {
                continue;
            }
            final Matcher headingMatcher = MARKDOWN_HEADING_PATTERN.matcher(line);
            if (!headingMatcher.matches()) {
                continue;
            }
            final int level = headingMatcher.group(1).length();
            final int lineNumber = i + 1;
            if (line.equals(spec.changelogSectionHeading())) {
                changelogSectionFound = true;
                inChangelogSection = true;
                nonChangelogHeadings.add(new HeadingEntry(level, lineNumber, line));
                continue;
            }
            if (inChangelogSection) {
                if (level == 2) {
                    inChangelogSection = false;
                    nonChangelogHeadings.add(new HeadingEntry(level, lineNumber, line));
                } else {
                    final Matcher versionMatcher = CHANGELOG_VERSION_PATTERN.matcher(line);
                    if (versionMatcher.matches()) {
                        final String version = versionMatcher.group(1);
                        if (!seenVersions.add(version)) {
                            duplicateVersions.add(version);
                        }
                        changelogVersions.add(version);
                    } else {
                        nonChangelogHeadings.add(new HeadingEntry(level, lineNumber, line));
                    }
                }
            } else {
                nonChangelogHeadings.add(new HeadingEntry(level, lineNumber, line));
            }
        }
        return new ReadmeStructure(
                changelogSectionFound,
                List.copyOf(nonChangelogHeadings),
                List.copyOf(changelogVersions),
                List.copyOf(duplicateVersions));
    }

    private static String buildHeadingStructureMismatchMessage(
            final String fileName,
            final List<HeadingEntry> englishHeadings,
            final List<HeadingEntry> localizedHeadings) {
        final int minSize = Math.min(englishHeadings.size(), localizedHeadings.size());
        for (int i = 0; i < minSize; i++) {
            final HeadingEntry en = englishHeadings.get(i);
            final HeadingEntry loc = localizedHeadings.get(i);
            if (en.level() != loc.level()) {
                return "plugins/mcp/"
                        + fileName
                        + " non-changelog heading hierarchy diverged from README.md at heading #"
                        + (i + 1)
                        + ": README.md has H"
                        + en.level()
                        + " (`"
                        + en.text()
                        + "` at L"
                        + en.lineNumber()
                        + "), while "
                        + fileName
                        + " has H"
                        + loc.level()
                        + " (`"
                        + loc.text()
                        + "` at L"
                        + loc.lineNumber()
                        + ")";
            }
        }
        return "plugins/mcp/"
                + fileName
                + " non-changelog heading count ("
                + localizedHeadings.size()
                + ") differs from README.md ("
                + englishHeadings.size()
                + ")";
    }

    private static Path resolveRepoRoot() throws IOException {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("settings.gradle.kts"))
                    && Files.isDirectory(current.resolve("plugins/mcp"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IOException(
                "Unable to locate repository root from " + Path.of("").toAbsolutePath());
    }

    private record ReadmeSpec(
            String fileName,
            Pattern catalogSummaryPattern,
            Pattern mcpToolsCapabilityPattern,
            String toolsSectionHeading,
            String resourcesSectionHeading,
            String changelogSectionHeading) {}

    private record HeadingEntry(int level, int lineNumber, String text) {}

    private record ReadmeStructure(
            boolean changelogSectionFound,
            List<HeadingEntry> nonChangelogHeadings,
            List<String> changelogVersions,
            List<String> duplicateChangelogVersions) {}

    private record TableExtractionResult(boolean sectionFound, Set<String> entries, List<String> duplicates) {}

    private record SchemaTokens(Set<String> leafProperties, Set<String> nestedPaths, Set<String> enumValues) {}

    private record LiveCatalog(List<String> toolNames, List<String> metaToolNames, List<String> resourceUris) {}
}
