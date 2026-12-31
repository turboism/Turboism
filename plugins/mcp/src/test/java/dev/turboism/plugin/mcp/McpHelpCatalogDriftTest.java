package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.support.McpBundledGuides;
import dev.turboism.plugin.mcp.support.McpHelpCatalog;
import dev.turboism.plugin.mcp.support.McpHelpCli;
import dev.turboism.plugin.mcp.support.McpHelpSnapshotCodec;
import dev.turboism.plugin.mcp.transport.McpAccessToken;
import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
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
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Automated drift and cross-surface parity tests for {@code META-INF/turboism/mcp/help-catalog.json}.
 *
 * <p>Verifies that the checked-in static help catalog snapshot matches the headless live
 * {@link McpHttpServer} tool catalog and all bundled guides 100%, and that search and section-level
 * guide reading produce identical results across online MCP meta-discovery, the plugin JAR
 * {@link McpHelpCli}, and standalone {@code java TurboismMcpBridge.java help ...}.</p>
 */
final class McpHelpCatalogDriftTest {

    private static final Pattern GUIDE_TURBOISM_REF_PATTERN =
            Pattern.compile("(?<![a-zA-Z0-9_.-])(turboism\\.[a-z0-9_]+(?:\\.[a-z0-9_-]+)+(?:\\.\\*)?)");

    /**
     * Explicit allowlist of non-tool {@code turboism.*} identifiers (manifest formats, system
     * properties, and Python SDK module paths) legitimately referenced in bundled developer guides.
     */
    private static final Set<String> ALLOWED_NON_TOOL_GUIDE_IDENTIFIERS = Set.of(
            "turboism.plugin.meta", "turboism.python.executable", "turboism.cubism.id", "turboism.plugin_cli.__all__");

    @TempDir
    Path tempDir;

    @Test
    void bundledHelpCatalogMatchesLiveHeadlessServerToolsAndBundledGuides() throws Exception {
        final Path snapshotFile =
                resolveRepoRoot().resolve("plugins/mcp/src/main/resources/META-INF/turboism/mcp/help-catalog.json");
        assertTrue(
                Files.isRegularFile(snapshotFile),
                "Missing checked-in help-catalog.json. Run :plugins:mcp:generateMcpHelpCatalog.");

        final byte[] checkedInBytes = Files.readAllBytes(snapshotFile);
        final McpHelpCatalog liveCatalog = McpHelpCatalogGenerator.buildLiveHelpCatalog(tempDir.resolve("gen"));
        assertCheckedInSnapshotMatchesLiveCatalog(checkedInBytes, liveCatalog);

        // Also verify against a live started McpHttpServer over HTTP JSON-RPC.
        final Path serverStateDir = Files.createDirectories(tempDir.resolve("live-server"));
        final McpHelpCatalog bundled = McpHelpSnapshotCodec.loadBundled();
        final Set<String> snapshotOps = new LinkedHashSet<>();
        for (final McpHelpCatalog.OperationEntry op : bundled.operations()) {
            snapshotOps.add(op.name());
        }
        final Set<String> snapshotGuideUris = new LinkedHashSet<>();
        for (final McpHelpCatalog.GuideEntry guide : bundled.guides()) {
            snapshotGuideUris.add(guide.uri());
        }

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
                serverStateDir,
                0,
                120,
                false);
        final HttpClient client =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            assertTrue(
                    Files.isRegularFile(serverStateDir.resolve("help-catalog.json")),
                    "McpHttpServer.start must publish help-catalog.json next to TurboismMcpBridge.java");
            final String token = Files.readString(
                            serverStateDir.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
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
                                    Map.of("name", "help-drift-test", "version", "1.0"))));
            assertEquals(200, init.statusCode());
            final String sessionId = init.headers().firstValue("MCP-Session-Id").orElseThrow();
            assertEquals(
                    202,
                    postJsonRpc(
                                    client,
                                    server.endpoint(),
                                    token,
                                    sessionId,
                                    Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))
                            .statusCode());

            final Set<String> liveTools = new LinkedHashSet<>();
            Object cursor = null;
            int requestId = 2;
            do {
                final Map<String, Object> params = cursor == null ? Map.of() : Map.of("cursor", cursor);
                final HttpResponse<byte[]> resp = postJsonRpc(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        Map.of("jsonrpc", "2.0", "id", requestId++, "method", "tools/list", "params", params));
                assertEquals(200, resp.statusCode());
                final Map<?, ?> payload = jsonRpcResult(resp);
                for (final Object entry : asList(payload.get("tools"))) {
                    liveTools.add(String.valueOf(asMap(entry).get("name")));
                }
                cursor = payload.get("nextCursor");
            } while (cursor != null);
            assertEquals(liveTools, snapshotOps, "Snapshot operations must match live tools/list 100%");

            final Set<String> liveResources = new LinkedHashSet<>();
            cursor = null;
            do {
                final Map<String, Object> params = cursor == null ? Map.of() : Map.of("cursor", cursor);
                final HttpResponse<byte[]> resp = postJsonRpc(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        Map.of("jsonrpc", "2.0", "id", requestId++, "method", "resources/list", "params", params));
                assertEquals(200, resp.statusCode());
                final Map<?, ?> payload = jsonRpcResult(resp);
                for (final Object entry : asList(payload.get("resources"))) {
                    liveResources.add(String.valueOf(asMap(entry).get("uri")));
                }
                cursor = payload.get("nextCursor");
            } while (cursor != null);
            assertEquals(McpBundledGuides.all().size(), bundled.guides().size());
            for (final String guideUri : snapshotGuideUris) {
                assertTrue(liveResources.contains(guideUri), "Live resources/list must contain guide " + guideUri);
            }
        }
    }

    @Test
    void searchAndGuideSectionResultsMatchAcrossOnlineMcpJarCliAndStandaloneBridge() throws Exception {
        final Path stateDir = Files.createDirectories(tempDir.resolve("parity-state"));
        final McpHelpCatalog liveCatalog = McpHelpCatalogGenerator.buildLiveHelpCatalog(stateDir);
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
                stateDir,
                0,
                120,
                false);
        try (McpHttpServer ignored = McpServerLauncher.start(deps)) {
            // Startup publishes both TurboismMcpBridge.java and help-catalog.json into stateDir.
        }
        final Path bridgeFile = stateDir.resolve("TurboismMcpBridge.java");
        final Path catalogFile = stateDir.resolve("help-catalog.json");
        assertTrue(Files.isRegularFile(bridgeFile));
        assertTrue(Files.isRegularFile(catalogFile));

        final McpProtocol protocol = McpProtocol.forCatalogs(
                McpServerLauncher.productionToolCatalog(deps),
                dev.turboism.plugin.mcp.domain.common.McpGuideResources.catalog(),
                dev.turboism.plugin.mcp.domain.common.McpPromptCatalog.defaults());
        final McpSessionToolPolicy minimalAll =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.ALL, false);

        // 1. Search parity for multi-token query "blend shape"
        final Map<?, ?> onlineSearch = structured(protocol.handle(
                Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        10,
                        "method",
                        "tools/call",
                        "params",
                        Map.of(
                                "name",
                                "turboism.catalog.search",
                                "arguments",
                                Map.of("query", "blend shape", "limit", 10))),
                "s-parity",
                false,
                minimalAll,
                false));
        final Map<?, ?> jarSearch = runJarCliJson("search", "blend", "shape", "--limit", "10", "--output", "json");
        final Map<?, ?> bridgeSearch = runStandaloneBridgeJson(
                bridgeFile, "help", "search", "blend", "shape", "--limit", "10", "--output", "json");

        assertEquals(asInt(onlineSearch.get("total")), asInt(jarSearch.get("total")));
        assertEquals(asInt(onlineSearch.get("total")), asInt(bridgeSearch.get("total")));
        assertEquals(searchFingerprints(onlineSearch), searchFingerprints(jarSearch));
        assertEquals(searchFingerprints(onlineSearch), searchFingerprints(bridgeSearch));

        // 2. Guide section parity for modeling-reference section "Workflow"
        final Map<?, ?> onlineGuide = structured(protocol.handle(
                Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        11,
                        "method",
                        "tools/call",
                        "params",
                        Map.of(
                                "name",
                                "turboism.catalog.get_guide_section",
                                "arguments",
                                Map.of("guide", "modeling-reference", "section", "Workflow"))),
                "s-parity",
                false,
                minimalAll,
                false));
        final Map<?, ?> jarGuide =
                runJarCliJson("guide", "modeling-reference", "--section", "Workflow", "--output", "json");
        final Map<?, ?> bridgeGuide = runStandaloneBridgeJson(
                bridgeFile, "help", "guide", "modeling-reference", "--section", "Workflow", "--output", "json");

        assertEquals(true, onlineGuide.get("ok"));
        assertEquals(onlineGuide.get("guideId"), jarGuide.get("guideId"));
        assertEquals(onlineGuide.get("guideId"), bridgeGuide.get("guideId"));
        assertEquals(onlineGuide.get("sectionId"), jarGuide.get("sectionId"));
        assertEquals(onlineGuide.get("sectionId"), bridgeGuide.get("sectionId"));
        assertEquals(asInt(onlineGuide.get("startLine")), asInt(jarGuide.get("startLine")));
        assertEquals(asInt(onlineGuide.get("startLine")), asInt(bridgeGuide.get("startLine")));
        assertEquals(asInt(onlineGuide.get("endLine")), asInt(jarGuide.get("endLine")));
        assertEquals(asInt(onlineGuide.get("endLine")), asInt(bridgeGuide.get("endLine")));
        assertEquals(onlineGuide.get("content"), jarGuide.get("content"));
        assertEquals(onlineGuide.get("content"), bridgeGuide.get("content"));

        // 3. Cross-reference parity: operation with relatedGuides
        assertFalse(liveCatalog.operations().isEmpty());
        final McpHelpCatalog.OperationEntry opWithGuide = liveCatalog.operations().stream()
                .filter(op -> !op.relatedGuides().isEmpty())
                .findFirst()
                .orElseThrow();
        final Map<?, ?> onlineOp = structured(protocol.handle(
                Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        12,
                        "method",
                        "tools/call",
                        "params",
                        Map.of(
                                "name",
                                "turboism.catalog.get_operation",
                                "arguments",
                                Map.of("name", opWithGuide.name()))),
                "s-parity",
                false,
                minimalAll,
                false));
        final Map<?, ?> jarOp = runJarCliJson("operation", opWithGuide.name(), "--output", "json");
        final Map<?, ?> bridgeOp =
                runStandaloneBridgeJson(bridgeFile, "help", "operation", opWithGuide.name(), "--output", "json");
        assertNotNull(onlineOp.get("relatedGuides"));
        assertEquals(onlineOp.get("relatedGuides"), jarOp.get("relatedGuides"));
        assertEquals(onlineOp.get("relatedGuides"), bridgeOp.get("relatedGuides"));
    }

    @Test
    void bundledGuidesContainNoUnknownTurboismToolReferences() throws Exception {
        final List<McpBundledGuides.GuideSource> guides = McpBundledGuides.all();
        assertEquals(7, guides.size(), "Expected all 7 bundled MCP guides to be registered");

        final Path stateDir = Files.createDirectories(tempDir.resolve("guide-refs-state"));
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
                stateDir,
                0,
                120,
                false);
        final var toolCatalog = McpServerLauncher.productionToolCatalog(deps);
        final Set<String> liveTools = new LinkedHashSet<>();
        for (final var registration : toolCatalog.registrations()) {
            liveTools.add(registration.name());
        }
        final McpProtocol protocol = McpProtocol.forCatalogs(
                toolCatalog,
                dev.turboism.plugin.mcp.domain.common.McpGuideResources.catalog(),
                dev.turboism.plugin.mcp.domain.common.McpPromptCatalog.defaults());
        final McpProtocol.Outcome minimalList = protocol.handle(
                Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list", "params", Map.of()),
                "s-guide-refs",
                false,
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.ALL, false),
                false);
        assertEquals(200, minimalList.status());
        final Map<?, ?> minimalResult = asMap(minimalList.body().get("result"));
        for (final Object entry : asList(minimalResult.get("tools"))) {
            liveTools.add(String.valueOf(asMap(entry).get("name")));
        }

        final List<String> violations = new ArrayList<>();
        for (final McpBundledGuides.GuideSource guide : guides) {
            assertNotNull(guide.content(), "Bundled guide content must be readable for " + guide.uri());
            final String[] lines = guide.content().split("\\R", -1);
            for (int i = 0; i < lines.length; i++) {
                final Matcher matcher = GUIDE_TURBOISM_REF_PATTERN.matcher(lines[i]);
                while (matcher.find()) {
                    final String ref = matcher.group(1);
                    if (isAllowedGuideTurboismReference(ref, liveTools)) {
                        continue;
                    }
                    violations.add(guide.id() + " (" + guide.uri() + ") L" + (i + 1) + ": `" + ref + "`");
                }
            }
        }

        assertTrue(
                violations.isEmpty(),
                "Bundled MCP guides contain "
                        + violations.size()
                        + " unknown/removed turboism.* tool reference(s):\n - "
                        + String.join("\n - ", violations));
    }

    @Test
    void rawSnapshotDriftCheckRejectsTamperedTopLevelOperationCountAndGuideCount() throws Exception {
        final McpHelpCatalog liveCatalog = McpHelpCatalogGenerator.buildLiveHelpCatalog(tempDir.resolve("tamper"));
        final String canonicalJson = McpHelpSnapshotCodec.encode(liveCatalog);

        // CRLF-normalized canonical bytes must still pass without false positives on Windows checkouts.
        final byte[] crlfBytes = canonicalJson.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
        assertCheckedInSnapshotMatchesLiveCatalog(crlfBytes, liveCatalog);

        // Tamper top-level operationCount without changing the operations array.
        final int expectedOpCount = liveCatalog.operations().size();
        final String tamperedOpJson = canonicalJson.replaceFirst(
                "\"operationCount\":" + expectedOpCount, "\"operationCount\":" + (expectedOpCount - 2));
        assertFalse(canonicalJson.equals(tamperedOpJson), "Expected operationCount tamper to mutate snapshot");
        final byte[] tamperedOpBytes = tamperedOpJson.getBytes(StandardCharsets.UTF_8);
        assertEquals(
                canonicalJson,
                McpHelpSnapshotCodec.encode(McpHelpSnapshotCodec.decode(tamperedOpBytes)),
                "Codec decode-then-encode remains backward-compatible and recomputes counts");
        assertThrows(
                AssertionError.class,
                () -> assertCheckedInSnapshotMatchesLiveCatalog(tamperedOpBytes, liveCatalog),
                "Raw drift check must reject stale top-level operationCount");

        // Tamper top-level guideCount without changing the guides array.
        final int expectedGuideCount = liveCatalog.guides().size();
        final String tamperedGuideJson = canonicalJson.replaceFirst(
                "\"guideCount\":" + expectedGuideCount, "\"guideCount\":" + (expectedGuideCount - 1));
        assertFalse(canonicalJson.equals(tamperedGuideJson), "Expected guideCount tamper to mutate snapshot");
        final byte[] tamperedGuideBytes = tamperedGuideJson.getBytes(StandardCharsets.UTF_8);
        assertEquals(
                canonicalJson,
                McpHelpSnapshotCodec.encode(McpHelpSnapshotCodec.decode(tamperedGuideBytes)),
                "Codec decode-then-encode remains backward-compatible and recomputes counts");
        assertThrows(
                AssertionError.class,
                () -> assertCheckedInSnapshotMatchesLiveCatalog(tamperedGuideBytes, liveCatalog),
                "Raw drift check must reject stale top-level guideCount");
    }

    static void assertCheckedInSnapshotMatchesLiveCatalog(final byte[] checkedInBytes, final McpHelpCatalog liveCatalog)
            throws IOException {
        final String normalizedRawJson = new String(checkedInBytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
        final Map<String, ?> rawRoot = Json.parseObject(normalizedRawJson);
        assertEquals(
                liveCatalog.operations().size(),
                asInt(rawRoot.get("operationCount")),
                "Checked-in help-catalog.json top-level operationCount drifted from the live headless MCP catalog. "
                        + "Re-run :plugins:mcp:generateMcpHelpCatalog.");
        assertEquals(
                liveCatalog.guides().size(),
                asInt(rawRoot.get("guideCount")),
                "Checked-in help-catalog.json top-level guideCount drifted from the live headless MCP catalog. "
                        + "Re-run :plugins:mcp:generateMcpHelpCatalog.");

        final String expectedCanonical = McpHelpSnapshotCodec.encode(liveCatalog);
        assertEquals(
                Json.stringify(Json.parseObject(expectedCanonical)) + "\n",
                Json.stringify(rawRoot) + "\n",
                "Checked-in help-catalog.json raw JSON drifted from the live headless MCP catalog. "
                        + "Re-run :plugins:mcp:generateMcpHelpCatalog.");

        // Keep codec decode path covered without allowing decode-then-encode to mask raw snapshot drift.
        final McpHelpCatalog checkedInCatalog = McpHelpSnapshotCodec.decode(checkedInBytes);
        assertEquals(
                expectedCanonical,
                McpHelpSnapshotCodec.encode(checkedInCatalog),
                "Decoded help-catalog.json drifted from the live headless MCP catalog. "
                        + "Re-run :plugins:mcp:generateMcpHelpCatalog.");
    }

    private static boolean isAllowedGuideTurboismReference(final String ref, final Set<String> liveTools) {
        if (liveTools.contains(ref)
                || PermissionIds.KNOWN_IDS.contains(ref)
                || ALLOWED_NON_TOOL_GUIDE_IDENTIFIERS.contains(ref)) {
            return true;
        }
        if (ref.endsWith(".*")) {
            final String prefix = ref.substring(0, ref.length() - 1);
            return liveTools.stream().anyMatch(tool -> tool.startsWith(prefix));
        }
        return false;
    }

    private static List<String> searchFingerprints(final Map<?, ?> response) {
        final List<?> results = asList(response.get("results"));
        final ArrayList<String> out = new ArrayList<>(results.size());
        for (final Object item : results) {
            final Map<?, ?> m = asMap(item);
            final String type = String.valueOf(m.get("type"));
            final String id = "operation".equals(type)
                    ? String.valueOf(m.get("name"))
                    : m.get("guideId") + "#" + m.get("sectionId");
            out.add(type + "|" + id + "|" + m.get("score") + "|" + m.get("matchedFields") + "|" + m.get("snippet"));
        }
        return out;
    }

    private static Map<?, ?> runJarCliJson(final String... args) {
        final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        final ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        final int code = McpHelpCli.execute(
                args,
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
        assertEquals(0, code, "McpHelpCli failed: " + stderr.toString(StandardCharsets.UTF_8));
        return asMap(Json.parseObject(stdout.toByteArray()));
    }

    private static Map<?, ?> runStandaloneBridgeJson(final Path bridgeFile, final String... args) throws Exception {
        final String executable = System.getProperty("os.name", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("win")
                ? "java.exe"
                : "java";
        final Path javaBin = Path.of(System.getProperty("java.home"), "bin", executable);
        final ArrayList<String> cmd = new ArrayList<>();
        cmd.add(javaBin.toString());
        cmd.add(bridgeFile.toAbsolutePath().toString());
        cmd.addAll(List.of(args));
        final Process process = new ProcessBuilder(cmd).start();
        final byte[] stdoutBytes = process.getInputStream().readAllBytes();
        final byte[] stderrBytes = process.getErrorStream().readAllBytes();
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Standalone bridge help command timed out");
        assertEquals(
                0,
                process.exitValue(),
                "Standalone bridge help command failed: " + new String(stderrBytes, StandardCharsets.UTF_8));
        return asMap(Json.parseObject(stdoutBytes));
    }

    private static Map<?, ?> structured(final McpProtocol.Outcome outcome) {
        assertEquals(200, outcome.status());
        final Map<?, ?> result = asMap(outcome.body().get("result"));
        return asMap(result.get("structuredContent"));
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

    private static int asInt(final Object value) {
        return assertInstanceOf(Number.class, value).intValue();
    }

    private static Map<?, ?> asMap(final Object value) {
        return assertInstanceOf(Map.class, value);
    }

    private static List<?> asList(final Object value) {
        return assertInstanceOf(List.class, value);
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
        throw new IOException("Unable to locate repository root");
    }
}
