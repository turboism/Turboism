package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.transport.McpAccessToken;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpProtocol;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
                    "### Resources"),
            new ReadmeSpec(
                    "README_zh.md",
                    Pattern.compile("\\|\\s*公开目录\\s*\\|\\s*(\\d+)\\s*个工具\\s*·\\s*(\\d+)\\s*个资源"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### 工具",
                    "### 资源"),
            new ReadmeSpec(
                    "README_ja.md",
                    Pattern.compile("\\|\\s*公開カタログ\\s*\\|\\s*(\\d+)\\s*ツール\\s*·\\s*(\\d+)\\s*リソース"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### ツール",
                    "### リソース"),
            new ReadmeSpec(
                    "README_ko.md",
                    Pattern.compile("\\|\\s*공개 카탈로그\\s*\\|\\s*(\\d+)\\s*도구\\s*·\\s*(\\d+)\\s*리소스"),
                    Pattern.compile("\\|\\s*`mcp\\.tools`\\s*\\|[^|\\n]*?(\\d+)[^|\\n]*\\|"),
                    "### 도구",
                    "### 리소스"));

    private static final List<String> REQUIRED_IDEMPOTENCY_TOKENS = List.of(
            "OUTCOME_UNKNOWN",
            "retryWithSameId",
            "REQUEST_IN_FLIGHT",
            "IDEMPOTENCY_CONFLICT",
            "REPLAY_PAYLOAD_TOO_LARGE",
            "SESSION_CLOSED");

    private static final Pattern TOOL_ROW_PATTERN = Pattern.compile("^\\|\\s*`(turboism\\.[a-z0-9_.]+)`\\s*\\|");
    private static final Pattern RESOURCE_ROW_PATTERN = Pattern.compile("^\\|\\s*`(turboism://[^`]+)`\\s*\\|");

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
        }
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

            return new LiveCatalog(List.copyOf(toolNames), List.copyOf(resourceUris));
        }
    }

    private static HttpResponse<byte[]> postJsonRpc(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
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
            String resourcesSectionHeading) {}

    private record TableExtractionResult(boolean sectionFound, Set<String> entries, List<String> duplicates) {}

    private record LiveCatalog(List<String> toolNames, List<String> resourceUris) {}
}
