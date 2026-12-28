package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.transport.McpAccessToken;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpPluginDevDomainTest {

    @TempDir
    Path stateDir;

    private String bearer() throws IOException {
        return Files.readString(stateDir.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                .strip();
    }

    @Test
    @SuppressWarnings("unchecked")
    void readOnlyHeaderAllowsReadsAndInspectAndBlocksHotReloadAndSetEnabledWithHttp403() throws Exception {
        final RecordingEventBus bus = new RecordingEventBus();
        final FakeCatalogService catalog = new FakeCatalogService();
        final FakeReloadService reload = new FakeReloadService();
        final UserFileAccessService fakeFiles = immediateGrantFiles();
        final McpServerLauncher.Dependencies deps = dependencies(bus, fakeFiles, catalog, reload);

        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            final HttpClient client = HttpClient.newHttpClient();
            final String token = bearer();
            final String sessionId = initializeSession(client, server.endpoint(), token);

            // Issue a READ grant for a .jar package
            final String grantId = requestApprovedGrant(
                    client, server.endpoint(), token, sessionId, "op-inspect", "READ", List.of("jar"));

            // Read-only header: list, details, dev_contract, inspect_package all succeed (HTTP 200)
            final var listResp = callTool(
                    client, server.endpoint(), token, sessionId, true, 10, McpPluginDevDomain.LIST_TOOL, Map.of());
            assertEquals(200, listResp.statusCode());
            final Map<String, Object> listPayload = toolStructuredContent(listResp);
            assertEquals(1, ((List<?>) listPayload.get("plugins")).size());

            final var detailsResp = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    true,
                    11,
                    McpPluginDevDomain.DETAILS_TOOL,
                    Map.of("pluginId", "example.demo"));
            assertEquals(200, detailsResp.statusCode());
            final Map<String, Object> pluginObj =
                    (Map<String, Object>) toolStructuredContent(detailsResp).get("plugin");
            final Map<String, Object> summaryObj = (Map<String, Object>) pluginObj.get("summary");
            assertEquals("example.demo", summaryObj.get("id"));

            final var contractResp = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    true,
                    12,
                    McpPluginDevDomain.DEV_CONTRACT_TOOL,
                    Map.of());
            assertEquals(200, contractResp.statusCode());
            final Map<String, Object> contractObj =
                    (Map<String, Object>) toolStructuredContent(contractResp).get("contract");
            assertEquals("0.68.41", contractObj.get("frameworkVersion"));

            final var inspectResp = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    true,
                    13,
                    McpPluginDevDomain.INSPECT_PACKAGE_TOOL,
                    Map.of("grantId", grantId));
            assertEquals(200, inspectResp.statusCode());
            final Map<String, Object> inspectionObj =
                    (Map<String, Object>) toolStructuredContent(inspectResp).get("inspection");
            assertEquals(Boolean.TRUE, inspectionObj.get("hotReloadSafe"));

            // Read-only header: hot_reload and set_enabled MUST be blocked with HTTP 403
            final var blockedReload = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    true,
                    14,
                    McpPluginDevDomain.HOT_RELOAD_TOOL,
                    Map.of("grantId", grantId));
            assertEquals(403, blockedReload.statusCode());

            final var blockedSetEnabled = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    true,
                    15,
                    McpPluginDevDomain.SET_ENABLED_TOOL,
                    Map.of("pluginId", "example.demo", "enabled", false));
            assertEquals(403, blockedSetEnabled.statusCode());

            // Without read-only header: hot_reload succeeds and increments generation
            final String reloadGrantId = requestApprovedGrant(
                    client, server.endpoint(), token, sessionId, "op-reload", "READ", List.of("jar"));
            final var okReload = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    false,
                    16,
                    McpPluginDevDomain.HOT_RELOAD_TOOL,
                    Map.of("grantId", reloadGrantId));
            assertEquals(200, okReload.statusCode());
            final Map<String, Object> reloadPayload = toolStructuredContent(okReload);
            assertEquals(Boolean.TRUE, reloadPayload.get("accepted"));
            assertEquals(2L, ((Number) reloadPayload.get("generation")).longValue());

            // Fail-closed rejection of turboism.core and dev.turboism.plugin.mcp
            final var coreReject = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    false,
                    17,
                    McpPluginDevDomain.SET_ENABLED_TOOL,
                    Map.of("pluginId", "turboism.core", "enabled", false));
            assertEquals(200, coreReject.statusCode());
            final Map<String, Object> corePayload = rawStructuredContent(coreReject);
            assertEquals(Boolean.FALSE, corePayload.get("ok"));
            assertEquals("PLUGIN_CORE_PROTECTED", corePayload.get("code"));

            final var mcpReject = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    false,
                    18,
                    McpPluginDevDomain.SET_ENABLED_TOOL,
                    Map.of("pluginId", "dev.turboism.plugin.mcp", "enabled", false));
            assertEquals(200, mcpReject.statusCode());
            final Map<String, Object> mcpPayload = rawStructuredContent(mcpReject);
            assertEquals(Boolean.FALSE, mcpPayload.get("ok"));
            assertEquals("PLUGIN_SELF_PROTECTED", mcpPayload.get("code"));

            // Dynamic resources readable via resources/read
            final Map<String, Object> catalogRes = readJsonResource(
                    client, server.endpoint(), token, sessionId, 19, McpPluginDevDomain.CATALOG_RESOURCE);
            assertNotNull(catalogRes.get("plugins"));
            final Map<String, Object> contractRes = readJsonResource(
                    client, server.endpoint(), token, sessionId, 20, McpPluginDevDomain.DEV_CONTRACT_RESOURCE);
            final Map<String, Object> resContract = (Map<String, Object>) contractRes.get("contract");
            assertEquals("0.68.41", resContract.get("frameworkVersion"));
        }
    }

    @Test
    void rejectsDisallowedFileExtensionOnInspectPackage() throws Exception {
        final RecordingEventBus bus = new RecordingEventBus();
        final McpServerLauncher.Dependencies deps =
                dependencies(bus, immediateGrantFiles(), new FakeCatalogService(), new FakeReloadService());
        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            final HttpClient client = HttpClient.newHttpClient();
            final String token = bearer();
            final String sessionId = initializeSession(client, server.endpoint(), token);
            final String txtGrantId =
                    requestApprovedGrant(client, server.endpoint(), token, sessionId, "op-txt", "READ", List.of("txt"));

            final var resp = callTool(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    false,
                    30,
                    McpPluginDevDomain.INSPECT_PACKAGE_TOOL,
                    Map.of("grantId", txtGrantId));
            assertEquals(200, resp.statusCode());
            final Map<String, Object> payload = rawStructuredContent(resp);
            assertEquals(Boolean.FALSE, payload.get("ok"));
        }
    }

    @Test
    void pushesEventDrivenSseResourceUpdatedNotificationOnPluginLifecycleEvent() throws Exception {
        final RecordingEventBus bus = new RecordingEventBus();
        final McpServerLauncher.Dependencies deps =
                dependencies(bus, immediateGrantFiles(), new FakeCatalogService(), new FakeReloadService());
        final ExecutorService sseReader = Executors.newSingleThreadExecutor();
        try (McpHttpServer server = McpServerLauncher.start(deps)) {
            final HttpClient client = HttpClient.newHttpClient();
            final String token = bearer();
            final String sessionId = initializeSession(client, server.endpoint(), token);

            // Subscribe to turboism://plugins/catalog
            final var subResp = post(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    false,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            40,
                            "method",
                            "resources/subscribe",
                            "params",
                            Map.of("uri", McpPluginDevDomain.CATALOG_RESOURCE)));
            assertEquals(200, subResp.statusCode());

            // Open SSE stream
            final HttpRequest sseReq = HttpRequest.newBuilder(server.endpoint())
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + token)
                    .header("MCP-Session-Id", sessionId)
                    .header("MCP-Protocol-Version", McpProtocol.VERSION)
                    .GET()
                    .build();
            final HttpResponse<InputStream> sseStream = client.send(sseReq, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, sseStream.statusCode());

            final Future<String> notificationFuture = sseReader.submit(() -> {
                try (BufferedReader reader =
                        new BufferedReader(new InputStreamReader(sseStream.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("data: ") && line.contains(McpPluginDevDomain.CATALOG_RESOURCE)) {
                            return line.substring("data: ".length());
                        }
                    }
                    return null;
                }
            });

            // Publish PluginLifecycleEvent directly on EventBus (zero polling!)
            bus.publish(new PluginLifecycleEvent(
                    "example.demo", 2L, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.SUCCEEDED));

            final String data = notificationFuture.get(5, TimeUnit.SECONDS);
            assertNotNull(data, "Expected SSE notifications/resources/updated for turboism://plugins/catalog");
            @SuppressWarnings("unchecked")
            final Map<String, Object> payload = (Map<String, Object>) Json.parseObject(data);
            assertEquals("notifications/resources/updated", payload.get("method"));
            @SuppressWarnings("unchecked")
            final Map<String, Object> params = (Map<String, Object>) payload.get("params");
            assertEquals(McpPluginDevDomain.CATALOG_RESOURCE, params.get("uri"));
        } finally {
            sseReader.shutdownNow();
        }
    }

    private McpServerLauncher.Dependencies dependencies(
            final EventBus eventBus,
            final UserFileAccessService files,
            final PluginCatalogService catalog,
            final PluginDevReloadService reload) {
        final FakeReadServices reads = new FakeReadServices();
        return new McpServerLauncher.Dependencies(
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
                        1200,
                        true,
                        files)
                .withEventBus(eventBus)
                .withPluginDevServices(catalog, reload);
    }

    private static UserFileAccessService immediateGrantFiles() {
        final AtomicInteger counter = new AtomicInteger();
        return (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("isAvailable")) {
                        return true;
                    }
                    if (method.getName().equals("request")) {
                        final UserFileRequest req = (UserFileRequest) args[0];
                        final McpFileGrantDomainTest.Handle handle = new McpFileGrantDomainTest.Handle();
                        handle.mode = req.mode();
                        handle.lifetime = req.lifetime();
                        counter.incrementAndGet();
                        return CompletableFuture.completedFuture(new UserFileRequestResult(
                                UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static String initializeSession(final HttpClient client, final URI endpoint, final String token)
            throws Exception {
        final var init = post(
                client,
                endpoint,
                token,
                null,
                false,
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
                                Map.of("name", "test-client", "version", "1.0.0"))));
        assertEquals(200, init.statusCode());
        final String sessionId = init.headers().firstValue("MCP-Session-Id").orElseThrow();
        final var initialized = post(
                client,
                endpoint,
                token,
                sessionId,
                false,
                Map.of("jsonrpc", "2.0", "method", "notifications/initialized", "params", Map.of()));
        assertEquals(202, initialized.statusCode());
        return sessionId;
    }

    private static final AtomicInteger NEXT_REQUEST_ID = new AtomicInteger(1000);

    private static String requestApprovedGrant(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final String operationId,
            final String mode,
            final List<String> allowedExtensions)
            throws Exception {
        final var reqResp = callTool(
                client,
                endpoint,
                token,
                sessionId,
                false,
                NEXT_REQUEST_ID.getAndIncrement(),
                McpFileGrantDomain.REQUEST,
                Map.of(
                        "operationId",
                        operationId,
                        "mode",
                        mode,
                        "purpose",
                        "Select plugin package",
                        "allowedExtensions",
                        allowedExtensions));
        assertEquals(200, reqResp.statusCode());
        final Map<String, Object> reqData = toolStructuredContent(reqResp);
        if ("GRANTED".equals(reqData.get("state"))) {
            return String.valueOf(reqData.get("grantId"));
        }
        final var statusResp = callTool(
                client,
                endpoint,
                token,
                sessionId,
                false,
                NEXT_REQUEST_ID.getAndIncrement(),
                McpFileGrantDomain.STATUS,
                Map.of("operationId", operationId, "awaitTimeoutMs", 5000));
        assertEquals(200, statusResp.statusCode());
        final Map<String, Object> statusData = toolStructuredContent(statusResp);
        assertEquals("GRANTED", statusData.get("state"));
        return String.valueOf(statusData.get("grantId"));
    }

    private static HttpResponse<String> callTool(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final boolean readOnly,
            final int id,
            final String toolName,
            final Map<String, Object> arguments)
            throws Exception {
        return post(
                client,
                endpoint,
                token,
                sessionId,
                readOnly,
                Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        id,
                        "method",
                        "tools/call",
                        "params",
                        Map.of("name", toolName, "arguments", arguments)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readJsonResource(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final int id,
            final String uri)
            throws Exception {
        final var resp = post(
                client,
                endpoint,
                token,
                sessionId,
                true,
                Map.of("jsonrpc", "2.0", "id", id, "method", "resources/read", "params", Map.of("uri", uri)));
        assertEquals(200, resp.statusCode());
        final Map<String, Object> result = jsonRpcResult(resp);
        final List<Object> contents = (List<Object>) result.get("contents");
        final Map<String, Object> first = (Map<String, Object>) contents.get(0);
        return (Map<String, Object>) Json.parseObject(String.valueOf(first.get("text")));
    }

    private static HttpResponse<String> post(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final boolean readOnly,
            final Map<String, Object> body)
            throws Exception {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("Authorization", "Bearer " + token);
        if (sessionId != null) {
            builder.header("MCP-Session-Id", sessionId);
            builder.header("MCP-Protocol-Version", McpProtocol.VERSION);
        }
        if (readOnly) {
            builder.header("X-Turboism-Read-Only", "true");
        }
        return client.send(
                builder.POST(HttpRequest.BodyPublishers.ofString(Json.stringify(body), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> jsonRpcResult(final HttpResponse<String> response) {
        final Map<String, Object> envelope = (Map<String, Object>) Json.parseObject(response.body());
        final Map<String, Object> result = (Map<String, Object>) envelope.get("result");
        assertNotNull(result, "Expected JSON-RPC result but got: " + response.body());
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> rawStructuredContent(final HttpResponse<String> response) {
        return (Map<String, Object>) jsonRpcResult(response).get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> toolStructuredContent(final HttpResponse<String> response) {
        final Map<String, Object> result = jsonRpcResult(response);
        assertFalse(Boolean.TRUE.equals(result.get("isError")), "Unexpected tool error: " + result);
        return (Map<String, Object>) result.get("structuredContent");
    }

    private static final class FakeCatalogService implements PluginCatalogService {
        private static final PluginSummary DEMO = new PluginSummary(
                "example.demo",
                "Demo",
                "1.0.0",
                "Demo plugin",
                "java",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                true,
                1L,
                "development",
                List.of("demo"));

        @Override
        public List<PluginSummary> listPlugins() {
            return List.of(DEMO);
        }

        @Override
        public Optional<PluginDetail> pluginDetails(final String pluginId) {
            if (!"example.demo".equals(pluginId)) {
                return Optional.empty();
            }
            return Optional.of(new PluginDetail(
                    DEMO,
                    "[0.67.0,1.0.0)",
                    List.of(new Author("Test", Optional.empty())),
                    "MIT",
                    Optional.of("https://example.test"),
                    List.of(),
                    List.of(),
                    List.of(),
                    false,
                    "none",
                    List.of("example.Plugin"),
                    List.of(),
                    "META-INF/turboism/i18n/messages",
                    List.of(),
                    List.of(),
                    List.of(),
                    true,
                    Optional.empty(),
                    Optional.empty()));
        }

        @Override
        public PluginDevContract devContract() {
            return new PluginDevContract(
                    "0.68.41",
                    "0.68.0",
                    "META-INF/turboism/plugin.json",
                    1,
                    List.of("turboism.plugin.catalog.read"),
                    List.of("agent-hook"),
                    List.of("jar", "zip"),
                    1024L * 1024L * 1024L,
                    32L * 1024L * 1024L,
                    true,
                    true,
                    Optional.of("3.12"),
                    Optional.of("5.3.05"),
                    "Hot-reload requires lifecycle.hotReload=true");
        }

        @Override
        public PackageInspectionResult inspectPackage(final UserFileHandle packageHandle) {
            return new PackageInspectionResult(
                    true,
                    "java",
                    "PACKAGE_VALID",
                    "Package is valid and hot-reload safe.",
                    Optional.of(new InspectedDescriptor(
                            "example.demo",
                            "Demo",
                            "1.1.0",
                            "[0.67.0,1.0.0)",
                            "java",
                            true,
                            List.of("example.Plugin"),
                            List.of(),
                            List.of(),
                            Optional.empty())),
                    List.of(),
                    List.of(),
                    true,
                    true,
                    List.of());
        }
    }

    private static final class FakeReloadService implements PluginDevReloadService {
        private final AtomicLong generation = new AtomicLong(1L);
        private final AtomicReference<Boolean> enabled = new AtomicReference<>(true);

        @Override
        public HotReloadOutcome hotReload(final UserFileHandle packageHandle) {
            final long next = generation.incrementAndGet();
            return new HotReloadOutcome(
                    true,
                    "HOT_RELOADED",
                    false,
                    OptionalLong.of(next),
                    Optional.of("example.demo"),
                    Optional.of("1.1.0"),
                    "Plugin hot-reloaded cleanly.");
        }

        @Override
        public HotReloadOutcome setEnabled(final String pluginId, final boolean value) {
            enabled.set(value);
            return new HotReloadOutcome(
                    true,
                    value ? "PLUGIN_ENABLED" : "PLUGIN_DISABLED",
                    false,
                    OptionalLong.of(generation.get()),
                    Optional.of(pluginId),
                    Optional.of("1.0.0"),
                    "Plugin state updated.");
        }
    }
}
