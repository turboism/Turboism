package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit and HTTP integration tests for orthogonal session-level MCP tool shapes, capability scopes,
 * strict scope enforcement, domain family tools, on-demand meta-discovery, and transport parity.
 */
final class McpToolShapeAndScopeTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    @TempDir
    Path stateDir;

    @Test
    void registryIndexesDomainsAndCapabilityScopesOrthogonally() {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final McpRegisteredTool modelRead =
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution);
        final McpRegisteredTool modelWrite = tool(
                "turboism.model_objects.write",
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                execution);
        final McpRegisteredTool animRead =
                tool("turboism.animation.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution);
        final McpRegisteredTool animWrite = tool(
                "turboism.animation.keyframe.write",
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                execution);

        final McpToolRegistry registry = new McpToolRegistry(List.of(modelRead, modelWrite, animRead, animWrite));

        assertEquals(Set.of("model_objects", "animation"), registry.domains());
        assertEquals(2, registry.registrationsByDomain("model_objects").size());
        assertEquals(2, registry.registrationsByDomain("animation").size());
        assertTrue(registry.registrationsByDomain("unknown").isEmpty());

        assertEquals("model_objects", modelRead.domain());
        assertEquals("animation", animWrite.domain());
        assertTrue(modelRead.matchesScope(McpCapabilityScope.READ_ONLY));
        assertFalse(modelWrite.matchesScope(McpCapabilityScope.READ_ONLY));
        assertTrue(modelWrite.matchesScope(McpCapabilityScope.MODELING));
        assertFalse(modelWrite.matchesScope(McpCapabilityScope.ANIMATION));
        assertTrue(animWrite.matchesScope(McpCapabilityScope.ANIMATION));
        assertFalse(animWrite.matchesScope(McpCapabilityScope.MODELING));

        assertEquals(
                2, registry.registrationsForScope(McpCapabilityScope.READ_ONLY).size());
        assertEquals(
                2, registry.registrationsForScope(McpCapabilityScope.MODELING).size());
        assertEquals(
                2, registry.registrationsForScope(McpCapabilityScope.ANIMATION).size());
        assertEquals(4, registry.registrationsForScope(McpCapabilityScope.ALL).size());
    }

    @Test
    void protocolProjectsMinimalGroupedAndFlatShapesWithPortableNamesAndMetaDiscovery() {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final AtomicInteger writeCalls = new AtomicInteger();
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(
                tool("turboism.capabilities.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool(
                        "turboism.model_objects.write", McpExecutionAffinity.UI_THREAD, execution, writeCalls),
                tool("turboism.animation.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool(
                        "turboism.animation.keyframe.write", McpExecutionAffinity.UI_THREAD, execution, writeCalls)));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        // Default (flat + all) exposes all 5 underlying tools
        final List<Map<String, Object>> flatAll = listedTools(protocol.handle(listToolsRequest(1), "s1"));
        assertEquals(5, flatAll.size());

        // Minimal + all exposes core read tools (capabilities.read, model_objects.read) + 5 meta-tools = 7
        final McpSessionToolPolicy minimalAll =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.ALL, false);
        final List<Map<String, Object>> minimalTools =
                listedTools(protocol.handle(listToolsRequest(2), "s2", false, minimalAll, false));
        final List<String> minimalNames = toolNames(minimalTools);
        assertEquals(
                List.of(
                        "turboism.capabilities.read",
                        "turboism.model_objects.read",
                        "turboism.catalog.list_operations",
                        "turboism.catalog.get_operation",
                        "turboism.catalog.search",
                        "turboism.catalog.get_guide_section",
                        "turboism.catalog.call"),
                minimalNames);

        // Grouped + animation exposes animation-scoped core (capabilities.read), animation family, and 5 meta-tools
        final McpSessionToolPolicy groupedAnim =
                new McpSessionToolPolicy(McpToolShape.GROUPED, McpCapabilityScope.ANIMATION, false);
        final List<Map<String, Object>> groupedAnimTools =
                listedTools(protocol.handle(listToolsRequest(3), "s3", false, groupedAnim, false));
        final List<String> groupedAnimNames = toolNames(groupedAnimTools);
        assertTrue(groupedAnimNames.contains("turboism.capabilities.read"));
        assertTrue(groupedAnimNames.contains("turboism.family.animation"));
        assertFalse(groupedAnimNames.contains("turboism.family.model_objects"));
        assertTrue(groupedAnimNames.contains("turboism.catalog.list_operations"));
        assertTrue(groupedAnimNames.contains("turboism.catalog.get_operation"));
        assertTrue(groupedAnimNames.contains("turboism.catalog.search"));
        assertTrue(groupedAnimNames.contains("turboism.catalog.get_guide_section"));
        assertTrue(groupedAnimNames.contains("turboism.catalog.call"));

        // Portable names convert core, family, and catalog meta-tools to underscore names and dispatch back
        final List<Map<String, Object>> portableGrouped =
                listedTools(protocol.handle(listToolsRequest(4), "s4", true, groupedAnim, false));
        final List<String> portableNames = toolNames(portableGrouped);
        assertTrue(portableNames.stream().noneMatch(name -> name.contains(".")));
        assertTrue(portableNames.contains("turboism_family_animation"));
        assertTrue(portableNames.contains("turboism_catalog_list_operations"));
        assertTrue(portableNames.contains("turboism_catalog_get_operation"));
        assertTrue(portableNames.contains("turboism_catalog_search"));
        assertTrue(portableNames.contains("turboism_catalog_get_guide_section"));
        assertTrue(portableNames.contains("turboism_catalog_call"));

        // Invoke family tool via portable name
        final Map<String, Object> familyResp = result(protocol.handle(
                toolCallRequest(
                        5,
                        "turboism_family_animation",
                        Map.of("op", "keyframe.write", "request", Map.of("value", "a"))),
                "s4",
                true,
                groupedAnim,
                false));
        assertFalse(Boolean.TRUE.equals(familyResp.get("isError")));
        assertEquals(1, writeCalls.get());

        // Non-strict scope permits on-demand cross-domain invocation via turboism_catalog_call
        final Map<String, Object> crossDomainResp = result(protocol.handle(
                toolCallRequest(
                        6,
                        "turboism_catalog_call",
                        Map.of("operation", "turboism_model_objects_write", "arguments", Map.of("value", "b"))),
                "s4",
                true,
                groupedAnim,
                false));
        assertFalse(Boolean.TRUE.equals(crossDomainResp.get("isError")));
        assertEquals(2, writeCalls.get());

        // Meta-discovery list_operations & get_operation work with portable names and readOnly filtering
        final Map<String, Object> listedOps = structured(protocol.handle(
                toolCallRequest(7, "turboism_catalog_list_operations", Map.of("query", "animation")),
                "s4",
                true,
                groupedAnim,
                true));
        assertEquals(1, ((Number) listedOps.get("total")).intValue());
        assertEquals(true, listedOps.get("readOnly"));

        final Map<String, Object> opSchema = structured(protocol.handle(
                toolCallRequest(8, "turboism_catalog_get_operation", Map.of("name", "turboism_animation_read")),
                "s4",
                true,
                groupedAnim,
                true));
        assertEquals(true, opSchema.get("ok"));
        assertEquals("turboism.animation.read", opSchema.get("name"));
        assertNotNull(opSchema.get("inputSchema"));
        assertNotNull(opSchema.get("outputSchema"));
        assertNotNull(opSchema.get("relatedGuides"));
    }

    @Test
    void catalogSearchAndGuideSectionRespectReadOnlyScopeStrictScopeAndPortableNames() {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final AtomicInteger writeCalls = new AtomicInteger();
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(
                tool("turboism.capabilities.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool(
                        "turboism.model_objects.write", McpExecutionAffinity.UI_THREAD, execution, writeCalls),
                tool("turboism.animation.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool(
                        "turboism.animation.keyframe.write", McpExecutionAffinity.UI_THREAD, execution, writeCalls)));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final McpSessionToolPolicy minimalAll =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.ALL, false);
        final McpSessionToolPolicy strictAnim =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.ANIMATION, true);

        // Read-only search excludes write operations
        final Map<String, Object> roSearch = structured(protocol.handle(
                toolCallRequest(100, "turboism.catalog.search", Map.of("query", "model_objects", "type", "operation")),
                "s-help",
                false,
                minimalAll,
                true));
        assertEquals(true, roSearch.get("ok"));
        assertEquals(true, roSearch.get("readOnly"));
        final List<?> roResults = (List<?>) roSearch.get("results");
        assertEquals(1, roResults.size());
        assertEquals("turboism.model_objects.read", object(roResults.get(0)).get("name"));

        // Strict scope search hides out-of-scope operations
        final Map<String, Object> strictSearch = structured(protocol.handle(
                toolCallRequest(
                        101, "turboism.catalog.search", Map.of("query", "model_objects write", "type", "operation")),
                "s-help-strict",
                false,
                strictAnim,
                false));
        assertEquals(true, strictSearch.get("ok"));
        final List<?> strictResults = (List<?>) strictSearch.get("results");
        assertTrue(strictResults.stream()
                .map(McpToolShapeAndScopeTest::object)
                .noneMatch(hit -> "turboism.model_objects.write".equals(hit.get("name"))));

        // Portable search exposes portable tool name
        final Map<String, Object> portableSearch = structured(protocol.handle(
                toolCallRequest(102, "turboism_catalog_search", Map.of("query", "animation read", "type", "operation")),
                "s-help-port",
                true,
                minimalAll,
                true));
        assertEquals(true, portableSearch.get("ok"));
        final List<?> portableResults = (List<?>) portableSearch.get("results");
        assertFalse(portableResults.isEmpty());
        assertEquals("turboism.animation.read", object(portableResults.get(0)).get("name"));
        assertEquals("turboism_animation_read", object(portableResults.get(0)).get("portableName"));

        // Guide section listing & section reading via portable name in read-only mode
        final Map<String, Object> guideList = structured(protocol.handle(
                toolCallRequest(103, "turboism_catalog_get_guide_section", Map.of()),
                "s-help-port",
                true,
                minimalAll,
                true));
        assertEquals(true, guideList.get("ok"));
        assertTrue(((Number) guideList.get("total")).intValue() >= 7);

        final Map<String, Object> guideSection = structured(protocol.handle(
                toolCallRequest(
                        104,
                        "turboism.catalog.get_guide_section",
                        Map.of("guide", "modeling-reference", "section", "Workflow")),
                "s-help",
                false,
                minimalAll,
                true));
        assertEquals(true, guideSection.get("ok"));
        assertEquals("modeling-reference", guideSection.get("guideId"));
        assertTrue(String.valueOf(guideSection.get("content")).contains("Workflow"));
        final int secStart = ((Number) guideSection.get("startLine")).intValue();
        final Map<String, Object> clipped = structured(protocol.handle(
                toolCallRequest(
                        106,
                        "turboism.catalog.get_guide_section",
                        Map.of(
                                "guide",
                                "modeling-reference",
                                "section",
                                "Workflow",
                                "startLine",
                                secStart,
                                "endLine",
                                secStart + 3)),
                "s-help",
                false,
                minimalAll,
                true));
        assertEquals(true, clipped.get("ok"));
        assertEquals(secStart, ((Number) clipped.get("startLine")).intValue());
        assertEquals(secStart + 3, ((Number) clipped.get("endLine")).intValue());

        // Unknown section returns structured ok=false with availableSections
        final Map<String, Object> missingSection = structured(protocol.handle(
                toolCallRequest(
                        105,
                        "turboism.catalog.get_guide_section",
                        Map.of("guide", "modeling-reference", "section", "nonexistent-heading-xyz")),
                "s-help",
                false,
                minimalAll,
                true));
        assertEquals(false, missingSection.get("ok"));
        assertNotNull(missingSection.get("availableSections"));
        assertEquals(0, writeCalls.get());
    }

    @Test
    void strictScopeRejectsOutOfScopeCallsAcrossDirectFamilyAndMetaDispatch() {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final AtomicInteger writeCalls = new AtomicInteger();
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool(
                        "turboism.model_objects.write", McpExecutionAffinity.UI_THREAD, execution, writeCalls),
                tool("turboism.animation.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution)));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());
        final McpSessionToolPolicy strictAnim =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.ANIMATION, true);

        // Direct call to out-of-scope tool rejected
        final Map<String, Object> directErr = error(protocol.handle(
                toolCallRequest(1, "turboism.model_objects.write", Map.of("value", "x")),
                "s-strict",
                false,
                strictAnim,
                false));
        assertEquals(-32602, ((Number) directErr.get("code")).intValue());
        assertEquals("SCOPE_DENIED", object(directErr.get("data")).get("code"));
        assertTrue(String.valueOf(object(directErr.get("data")).get("recovery")).contains("X-Turboism-Tool-Scope"));

        // Catalog call to out-of-scope tool rejected
        final Map<String, Object> catalogErr = error(protocol.handle(
                toolCallRequest(
                        2,
                        "turboism.catalog.call",
                        Map.of("operation", "turboism.model_objects.write", "arguments", Map.of("value", "y"))),
                "s-strict",
                false,
                strictAnim,
                false));
        assertEquals("SCOPE_DENIED", object(catalogErr.get("data")).get("code"));

        // Family tool call to out-of-scope tool rejected
        final Map<String, Object> familyErr = error(protocol.handle(
                toolCallRequest(
                        3, "turboism.family.model_objects", Map.of("op", "write", "request", Map.of("value", "z"))),
                "s-strict",
                false,
                strictAnim,
                false));
        assertEquals("SCOPE_DENIED", object(familyErr.get("data")).get("code"));
        assertEquals(0, writeCalls.get());

        // In-scope tool succeeds
        final Map<String, Object> allowed = result(protocol.handle(
                toolCallRequest(4, "turboism.catalog.call", Map.of("operation", "turboism.animation.read")),
                "s-strict",
                false,
                strictAnim,
                false));
        assertFalse(Boolean.TRUE.equals(allowed.get("isError")));
    }

    @Test
    void productionHttpServerNegotiatesShapesScopesStrictScopeAndSecurityBoundaries() throws Exception {
        final McpHttpServer server = McpServerLauncher.start(productionDependencies());
        try {
            final HttpClient client = HttpClient.newHttpClient();
            final String token = bearer(server);

            // 1. Invalid header values return HTTP 400 with JSON-RPC -32602
            final HttpResponse<byte[]> badShape = post(
                    client,
                    server.endpoint(),
                    Map.of(McpProtocolConstants.TOOL_SHAPE_HEADER, "invalid_shape"),
                    initializeBody(1));
            assertEquals(400, badShape.statusCode());
            assertEquals(-32602, ((Number) errorBody(badShape).get("code")).intValue());

            final HttpResponse<byte[]> badScope = post(
                    client,
                    server.endpoint(),
                    Map.of(McpProtocolConstants.TOOL_SCOPE_HEADER, "unknown_scope"),
                    initializeBody(2));
            assertEquals(400, badScope.statusCode());

            final HttpResponse<byte[]> badStrict = post(
                    client,
                    server.endpoint(),
                    Map.of(McpProtocolConstants.STRICT_SCOPE_HEADER, "maybe"),
                    initializeBody(3));
            assertEquals(400, badStrict.statusCode());

            // 2. Default (no new headers) -> flat full catalog (215 tools)
            final String flatSession = initializeAndReady(client, server.endpoint(), Map.of());
            final List<Map<String, Object>> flatTools = listedToolsBody(post(
                    client, server.endpoint(), sessionHeaders(flatSession, token, Map.of()), listToolsRequest(10)));
            final int fullCount = flatTools.size();
            assertTrue(fullCount >= 200, "Default flat catalog should expose full tool set, got " + fullCount);

            // 3. Minimal shape -> ~8-12 core + meta tools
            final String minimalSession = initializeAndReady(
                    client, server.endpoint(), Map.of(McpProtocolConstants.TOOL_SHAPE_HEADER, "minimal"));
            final List<Map<String, Object>> minimalTools = listedToolsBody(post(
                    client, server.endpoint(), sessionHeaders(minimalSession, token, Map.of()), listToolsRequest(11)));
            assertTrue(
                    minimalTools.size() >= 8 && minimalTools.size() <= 12,
                    "Minimal shape should expose 8-12 tools, got " + minimalTools.size());

            // 4. Grouped + animation + portable names
            final String groupedAnimSession = initializeAndReady(
                    client,
                    server.endpoint(),
                    Map.of(
                            McpProtocolConstants.TOOL_SHAPE_HEADER, "grouped",
                            McpProtocolConstants.TOOL_SCOPE_HEADER, "animation",
                            McpProtocolConstants.STRICT_SCOPE_HEADER, "true"));
            final List<Map<String, Object>> groupedPortableTools = listedToolsBody(post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAnimSession, token, Map.of(McpProtocolConstants.PORTABLE_HEADER, "true")),
                    listToolsRequest(12)));
            assertTrue(groupedPortableTools.size() < fullCount / 4);
            assertTrue(toolNames(groupedPortableTools).stream().noneMatch(name -> name.contains(".")));
            assertTrue(toolNames(groupedPortableTools).contains("turboism_family_animation"));
            assertFalse(toolNames(groupedPortableTools).contains("turboism_family_authoring"));
            assertTrue(toolNames(groupedPortableTools).contains("turboism_catalog_call"));

            // 5. Strict scope rejects out-of-scope tool via turboism.catalog.call
            final HttpResponse<byte[]> strictRejected = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAnimSession, token, Map.of()),
                    toolCallRequest(
                            13,
                            "turboism.catalog.call",
                            Map.of("operation", "turboism.model_objects.read", "arguments", Map.of())));
            assertEquals(200, strictRejected.statusCode());
            assertEquals(
                    "SCOPE_DENIED",
                    object(errorBody(strictRejected).get("data")).get("code"));

            // 6. Read-only interception (HTTP 403) & Bearer auth (HTTP 401) parity for family and catalog.call
            final String groupedAllSession = initializeAndReady(
                    client, server.endpoint(), Map.of(McpProtocolConstants.TOOL_SHAPE_HEADER, "grouped"));

            // Read-only header blocks write via family tool with 403
            final HttpResponse<byte[]> readOnlyFamily = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAllSession, token, Map.of(McpProtocolConstants.READ_ONLY_HEADER, "true")),
                    toolCallRequest(14, "turboism.family.model_objects", Map.of("op", "write", "request", Map.of())));
            assertEquals(403, readOnlyFamily.statusCode());

            // Read-only header blocks write via turboism.catalog.call with 403
            final HttpResponse<byte[]> readOnlyCatalog = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAllSession, token, Map.of(McpProtocolConstants.READ_ONLY_HEADER, "true")),
                    toolCallRequest(
                            15,
                            "turboism.catalog.call",
                            Map.of("operation", "turboism.model_objects.write", "arguments", Map.of())));
            assertEquals(403, readOnlyCatalog.statusCode());

            // Missing Bearer token blocks write via family tool with 401
            final HttpResponse<byte[]> unauthFamily = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAllSession, null, Map.of()),
                    toolCallRequest(16, "turboism.family.model_objects", Map.of("op", "write", "request", Map.of())));
            assertEquals(401, unauthFamily.statusCode());

            // Missing Bearer token blocks write via turboism.catalog.call with 401
            final HttpResponse<byte[]> unauthCatalog = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAllSession, null, Map.of()),
                    toolCallRequest(
                            17,
                            "turboism.catalog.call",
                            Map.of("operation", "turboism.model_objects.write", "arguments", Map.of())));
            assertEquals(401, unauthCatalog.statusCode());

            // Read-only header excludes non-READ operations from tools/list and list_operations
            final Map<String, Object> readOnlyListedOps = structuredBody(post(
                    client,
                    server.endpoint(),
                    sessionHeaders(groupedAllSession, token, Map.of(McpProtocolConstants.READ_ONLY_HEADER, "true")),
                    toolCallRequest(18, "turboism.catalog.list_operations", Map.of("domain", "model_objects"))));
            final List<?> ops = (List<?>) readOnlyListedOps.get("operations");
            assertFalse(ops.isEmpty());
            for (final Object rawOp : ops) {
                assertEquals(true, object(rawOp).get("readOnly"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    void familyAndCatalogCallShareHostWorkLaneJobAwaitLaneAndWriteIdempotency() throws Exception {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final CountDownLatch hostEntered = new CountDownLatch(1);
        final CountDownLatch hostRelease = new CountDownLatch(1);
        final CountDownLatch awaitEntered = new CountDownLatch(1);
        final CountDownLatch awaitRelease = new CountDownLatch(1);
        final AtomicInteger writeExecutions = new AtomicInteger();

        final McpRegisteredTool hostTool = McpRegisteredTool.typed(
                definition("turboism.model_objects.write", closedInputSchema("value")),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.unscoped(),
                execution,
                args -> {
                    writeExecutions.incrementAndGet();
                    hostEntered.countDown();
                    try {
                        hostRelease.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return envelope(Map.of("ok", true, "echo", args.get("value")));
                });

        final McpRegisteredTool awaitTool = McpRegisteredTool.typed(
                definition(
                        "turboism.atlas.result",
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                Map.of(McpJobAwait.PARAM, Map.of("type", "integer")),
                                "additionalProperties",
                                false)),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                execution,
                args -> {
                    awaitEntered.countDown();
                    try {
                        awaitRelease.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return envelope(Map.of("ok", true));
                });

        final McpToolCatalog catalog = McpToolCatalog.of(List.of(hostTool, awaitTool));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());
        final McpHttpServer server = McpHttpServer.start(
                new McpHttpServer.TransportConfig(new CapturingLogger(), stateDir, 0, 2400, false, 30),
                () -> new McpHttpServer.Surface(
                        protocol,
                        catalog,
                        new McpSessionRegistry(),
                        new McpConnectionHistory(),
                        new McpEventBroker(),
                        List.of(),
                        List.of()),
                new McpHttpServer.StartupStage());

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final HttpClient client = HttpClient.newHttpClient();
            final String token = bearer(server);
            final String session = initializeAndReady(
                    client, server.endpoint(), Map.of(McpProtocolConstants.TOOL_SHAPE_HEADER, "grouped"));

            // 1. waitsOnHost parity via turboism.family.model_objects
            final Future<HttpResponse<byte[]>> hostCall = pool.submit(() -> post(
                    client,
                    server.endpoint(),
                    sessionHeaders(session, token, Map.of()),
                    toolCallRequest(
                            101,
                            "turboism.family.model_objects",
                            Map.of("op", "write", "request", Map.of("value", "first")))));
            assertTrue(hostEntered.await(5, TimeUnit.SECONDS));
            assertEquals(1, server.hostWorkInFlight(), "Family tool write must enter HOST_WORK_SLOTS");
            hostRelease.countDown();
            final HttpResponse<byte[]> firstResp = hostCall.get(5, TimeUnit.SECONDS);
            assertEquals(200, firstResp.statusCode());
            assertEquals(1, writeExecutions.get());

            // 2. Write idempotency replay & conflict parity across family and turboism.catalog.call
            final HttpResponse<byte[]> replayResp = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(session, token, Map.of()),
                    toolCallRequest(
                            101,
                            "turboism.catalog.call",
                            Map.of(
                                    "operation",
                                    "turboism.model_objects.write",
                                    "arguments",
                                    Map.of("value", "first"))));
            assertEquals(200, replayResp.statusCode());
            assertEquals(1, writeExecutions.get(), "Same-id retry via catalog.call must replay without re-executing");

            final HttpResponse<byte[]> conflictResp = post(
                    client,
                    server.endpoint(),
                    sessionHeaders(session, token, Map.of()),
                    toolCallRequest(
                            101,
                            "turboism.catalog.call",
                            Map.of(
                                    "operation",
                                    "turboism.model_objects.write",
                                    "arguments",
                                    Map.of("value", "different"))));
            assertEquals(200, conflictResp.statusCode());
            assertEquals(
                    "IDEMPOTENCY_CONFLICT",
                    object(errorBody(conflictResp).get("data")).get("code"));

            // 3. awaitsJob parity via turboism.catalog.call
            final Future<HttpResponse<byte[]>> awaitCall = pool.submit(() -> post(
                    client,
                    server.endpoint(),
                    sessionHeaders(session, token, Map.of()),
                    toolCallRequest(
                            102,
                            "turboism.catalog.call",
                            Map.of(
                                    "operation",
                                    "turboism.atlas.result",
                                    "arguments",
                                    Map.of(McpJobAwait.PARAM, 2000)))));
            assertTrue(awaitEntered.await(5, TimeUnit.SECONDS));
            assertEquals(1, server.awaitRequestsInFlight(), "catalog.call to awaitable tool must enter awaitLane");
            assertEquals(0, server.hostWorkInFlight());
            awaitRelease.countDown();
            assertEquals(200, awaitCall.get(5, TimeUnit.SECONDS).statusCode());
        } finally {
            pool.shutdownNow();
            server.close();
        }
    }

    @Test
    void policyParsersValidateValuesAndDefaultSafely() {
        assertEquals(McpToolShape.FLAT, McpToolShape.parse(null));
        assertEquals(McpToolShape.FLAT, McpToolShape.parse("  "));
        assertEquals(McpToolShape.MINIMAL, McpToolShape.parse("MINIMAL"));
        assertEquals(McpToolShape.GROUPED, McpToolShape.parse("grouped"));
        assertThrows(IllegalArgumentException.class, () -> McpToolShape.parse("compact"));

        assertEquals(McpCapabilityScope.ALL, McpCapabilityScope.parse(null));
        assertEquals(McpCapabilityScope.READ_ONLY, McpCapabilityScope.parse("read_only"));
        assertEquals(McpCapabilityScope.MODELING, McpCapabilityScope.parse("MODELING"));
        assertEquals(McpCapabilityScope.ANIMATION, McpCapabilityScope.parse("animation"));
        assertEquals(McpCapabilityScope.AUTHORING, McpCapabilityScope.parse("authoring"));
        assertThrows(IllegalArgumentException.class, () -> McpCapabilityScope.parse("invalid"));

        assertFalse(McpSessionToolPolicy.parseStrictScope(null));
        assertTrue(McpSessionToolPolicy.parseStrictScope("true"));
        assertFalse(McpSessionToolPolicy.parseStrictScope("false"));
        assertThrows(IllegalArgumentException.class, () -> McpSessionToolPolicy.parseStrictScope("yes"));
    }

    @Test
    void nestedTransactionExecuteEnforcesStrictScopeAndReadOnlyAcrossUiThreadWithZeroWrites() {
        final ExecutorService uiExecutor = Executors.newSingleThreadExecutor();
        try {
            final dev.turboism.sdk.ui.UiScheduler asyncUiScheduler = new dev.turboism.sdk.ui.UiScheduler() {
                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable action) {
                    final Future<?> future = uiExecutor.submit(action);
                    return () -> future.cancel(false);
                }

                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                        final Runnable action, final Duration delay) {
                    throw new UnsupportedOperationException("runOnUiThreadLater not used in test");
                }
            };
            final McpExecutionBridge execution = new McpExecutionBridge(asyncUiScheduler);
            final AtomicInteger modelWrites = new AtomicInteger();
            final AtomicInteger animWrites = new AtomicInteger();
            final AtomicInteger txExecutions = new AtomicInteger();

            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    txExecutions.incrementAndGet();
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-1",
                            options.label(),
                            HistorySnapshot.unavailable(),
                            HistorySnapshot.unavailable(),
                            java.util.Optional.of("tx-1"));
                    try {
                        return AuthoringTransactionResult.committed(work.run(), receipt);
                    } catch (Exception failure) {
                        return AuthoringTransactionResult.rolledBack(receipt, "tx.failed");
                    }
                }
            };

            final McpToolCatalog base = McpToolCatalog.of(List.of(
                    countingWriteTool(
                            "turboism.model_objects.write", McpExecutionAffinity.UI_THREAD, execution, modelWrites),
                    countingWriteTool(
                            "turboism.animation.keyframe.write",
                            McpExecutionAffinity.UI_THREAD,
                            execution,
                            animWrites)));
            final McpToolCatalog catalog = McpTransactionDomain.attach(base, txService, execution, c -> c);
            final McpProtocol protocol =
                    McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

            final McpSessionToolPolicy animationStrict =
                    new McpSessionToolPolicy(McpToolShape.GROUPED, McpCapabilityScope.ANIMATION, true);

            // Out-of-scope child write inside turboism.transaction.execute must be denied with zero writes.
            final McpProtocol.Outcome deniedTx = protocol.handle(
                    toolCallRequest(
                            1,
                            McpTransactionDomain.TRANSACTION_EXECUTE,
                            Map.of(
                                    "label",
                                    "Bypass Attempt",
                                    "steps",
                                    List.of(Map.of(
                                            "id",
                                            "s1",
                                            "tool",
                                            "turboism.model_objects.write",
                                            "arguments",
                                            Map.of("value", "nope"))))),
                    "s-tx-strict",
                    false,
                    animationStrict,
                    false);
            final Map<String, Object> deniedContent = structured(deniedTx);
            assertEquals(false, deniedContent.get("ok"), deniedContent.toString());
            assertEquals("REJECTED_REQUEST", deniedContent.get("outcome"));
            assertEquals("mcp.transaction.scope_denied", deniedContent.get("diagnosticId"));
            assertEquals(0, txExecutions.get());
            assertEquals(0, modelWrites.get());

            // Defense-in-depth: direct callRaw under strict scope also rejects out-of-scope child tools.
            assertThrows(
                    SecurityException.class,
                    () -> McpRequestRegistry.withToolPolicy(
                            animationStrict,
                            false,
                            () -> catalog.callRaw("turboism.model_objects.write", Map.of("value", "nope"))));
            assertEquals(0, modelWrites.get());

            // In-scope child write inside turboism.transaction.execute succeeds under ANIMATION + strictScope=true.
            final McpProtocol.Outcome allowedTx = protocol.handle(
                    toolCallRequest(
                            2,
                            McpTransactionDomain.TRANSACTION_EXECUTE,
                            Map.of(
                                    "label",
                                    "Valid Anim Tx",
                                    "steps",
                                    List.of(Map.of(
                                            "id",
                                            "s1",
                                            "tool",
                                            "turboism.animation.keyframe.write",
                                            "arguments",
                                            Map.of("value", "ok"))))),
                    "s-tx-strict",
                    false,
                    animationStrict,
                    false);
            final Map<String, Object> allowedContent = structured(allowedTx);
            assertEquals(true, allowedContent.get("ok"), allowedContent.toString());
            assertEquals(1, txExecutions.get());
            assertEquals(1, animWrites.get());
            assertEquals(0, modelWrites.get());
        } finally {
            uiExecutor.shutdownNow();
        }
    }

    @Test
    void readOnlyScopeWithoutStrictScopeAndProtocolReadOnlyAlwaysRejectWrites() throws Exception {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final AtomicInteger writes = new AtomicInteger();
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool("turboism.model_objects.write", McpExecutionAffinity.UI_THREAD, execution, writes)));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        // scope=READ_ONLY with strictScope=false MUST still reject writes (direct, family, catalog.call).
        final McpSessionToolPolicy readOnlyNonStrict =
                new McpSessionToolPolicy(McpToolShape.GROUPED, McpCapabilityScope.READ_ONLY, false);

        final McpProtocol.Outcome readAllowed = protocol.handle(
                toolCallRequest(1, "turboism.model_objects.read", Map.of()),
                "s-ro-scope",
                false,
                readOnlyNonStrict,
                false);
        assertEquals(true, structured(readAllowed).get("ok"));

        final McpProtocol.Outcome directDenied = protocol.handle(
                toolCallRequest(2, "turboism.model_objects.write", Map.of("value", "blocked")),
                "s-ro-scope",
                false,
                readOnlyNonStrict,
                false);
        assertEquals("SCOPE_DENIED", object(error(directDenied).get("data")).get("code"));

        final McpProtocol.Outcome catalogCallDenied = protocol.handle(
                toolCallRequest(
                        3,
                        "turboism.catalog.call",
                        Map.of("operation", "turboism.model_objects.write", "arguments", Map.of("value", "blocked"))),
                "s-ro-scope",
                false,
                readOnlyNonStrict,
                false);
        assertEquals(
                "SCOPE_DENIED", object(error(catalogCallDenied).get("data")).get("code"));

        // Protocol-level readOnly=true MUST also reject writes even with DEFAULT policy (ALL, strictScope=false).
        final McpProtocol.Outcome protocolReadOnlyDenied = protocol.handle(
                toolCallRequest(4, "turboism.model_objects.write", Map.of("value", "blocked")),
                "s-ro-flag",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(-32001, ((Number) error(protocolReadOnlyDenied).get("code")).intValue());
        assertEquals(
                "READ_ONLY_DENIED",
                object(error(protocolReadOnlyDenied).get("data")).get("code"));
        assertEquals(0, writes.get());

        // HTTP-level verification: X-Turboism-Tool-Scope: read_only without X-Turboism-Strict-Scope rejects writes.
        final McpHttpServer server = McpHttpServer.start(
                new McpHttpServer.TransportConfig(new CapturingLogger(), stateDir, 0, 2400, false, 30),
                () -> new McpHttpServer.Surface(
                        protocol,
                        catalog,
                        new McpSessionRegistry(),
                        new McpConnectionHistory(),
                        new McpEventBroker(),
                        List.of(),
                        List.of()),
                new McpHttpServer.StartupStage());
        try {
            final HttpClient client = HttpClient.newHttpClient();
            final URI endpoint = server.endpoint();
            final String token = bearer(server);
            final String sessionId =
                    initializeAndReady(client, endpoint, Map.of(McpProtocolConstants.TOOL_SCOPE_HEADER, "read_only"));

            final HttpResponse<byte[]> writeResp = post(
                    client,
                    endpoint,
                    sessionHeaders(sessionId, token, Map.of()),
                    toolCallRequest(5, "turboism.model_objects.write", Map.of("value", "blocked")));
            assertEquals(200, writeResp.statusCode());
            assertEquals(
                    "SCOPE_DENIED", object(errorBody(writeResp).get("data")).get("code"));
            assertEquals(0, writes.get());
        } finally {
            server.close();
        }
    }

    @Test
    void getOperationRejectsOutOfScopeToolsUnderStrictScopeAndNegativeMetaOrFamilyCallsFailClosed() {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final AtomicInteger writes = new AtomicInteger();
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution),
                countingWriteTool("turboism.model_objects.write", McpExecutionAffinity.UI_THREAD, execution, writes),
                countingWriteTool(
                        "turboism.animation.keyframe.write", McpExecutionAffinity.UI_THREAD, execution, writes)));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final McpSessionToolPolicy modelingStrict =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.MODELING, true);
        final McpSessionToolPolicy modelingNonStrict =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.MODELING, false);

        // Under strictScope=true, get_operation MUST reject out-of-scope tools without leaking schemas.
        final McpProtocol.Outcome deniedSchema = protocol.handle(
                toolCallRequest(
                        1, "turboism.catalog.get_operation", Map.of("name", "turboism.animation.keyframe.write")),
                "s-schema",
                false,
                modelingStrict,
                false);
        assertEquals(true, result(deniedSchema).get("isError"));
        final Map<String, Object> deniedStruct = structured(deniedSchema);
        assertEquals(false, deniedStruct.get("ok"));
        assertEquals("SCOPE_DENIED", object(deniedStruct.get("error")).get("code"));
        assertFalse(deniedStruct.containsKey("inputSchema"));
        assertFalse(deniedStruct.containsKey("outputSchema"));
        assertFalse(deniedStruct.containsKey("annotations"));

        // Under strictScope=false, get_operation still returns schema with inScope=false.
        final McpProtocol.Outcome allowedSchema = protocol.handle(
                toolCallRequest(
                        2, "turboism.catalog.get_operation", Map.of("name", "turboism.animation.keyframe.write")),
                "s-schema",
                false,
                modelingNonStrict,
                false);
        final Map<String, Object> allowedStruct = structured(allowedSchema);
        assertEquals(true, allowedStruct.get("ok"));
        assertEquals(false, allowedStruct.get("inScope"));
        assertNotNull(allowedStruct.get("inputSchema"));

        // Negative security tests: catalog.call targeting meta tools, family tools, and unknown tools.
        for (final String forbiddenTarget : List.of(
                "turboism.catalog.call",
                "turboism.catalog.list_operations",
                "turboism.catalog.get_operation",
                "turboism.family.model_objects",
                "turboism.nonexistent.write")) {
            final McpProtocol.Outcome neg = protocol.handle(
                    toolCallRequest(
                            10, "turboism.catalog.call", Map.of("operation", forbiddenTarget, "arguments", Map.of())),
                    "s-neg",
                    false,
                    McpSessionToolPolicy.DEFAULT,
                    false);
            assertEquals(
                    -32602, ((Number) error(neg).get("code")).intValue(), "Expected -32602 for " + forbiddenTarget);
        }

        // Negative test: family tool with unknown op.
        final McpProtocol.Outcome unknownOp = protocol.handle(
                toolCallRequest(
                        11, "turboism.family.model_objects", Map.of("op", "does_not_exist", "request", Map.of())),
                "s-neg",
                false,
                McpSessionToolPolicy.DEFAULT,
                false);
        assertEquals(-32602, ((Number) error(unknownOp).get("code")).intValue());
        assertTrue(String.valueOf(error(unknownOp).get("data")).contains("Unknown op"));
        assertEquals(0, writes.get());
    }

    @Test
    void everyProductionMcpDomainIsClassifiedByCapabilityScope() throws Exception {
        final McpHttpServer server = McpServerLauncher.start(productionDependencies());
        try {
            final HttpClient client = HttpClient.newHttpClient();
            final URI endpoint = server.endpoint();
            final String sessionId = initializeAndReady(client, endpoint, Map.of());
            final List<Map<String, Object>> allTools = listedToolsBody(
                    post(client, endpoint, sessionHeaders(sessionId, null, Map.of()), listToolsRequest(1)));
            assertFalse(allTools.isEmpty());

            final List<String> unclassifiedDomains = allTools.stream()
                    .map(t -> McpRegisteredTool.domainOf((String) t.get("name")))
                    .distinct()
                    .filter(domain -> !McpCapabilityScope.isClassifiedDomain(domain))
                    .sorted()
                    .toList();
            assertEquals(
                    List.of(),
                    unclassifiedDomains,
                    "Every production MCP domain must be classified in McpCapabilityScope");
        } finally {
            server.close();
        }
    }

    @Test
    void sharedMetaToolHelpersPreserveValidationAndEnvelopeSemantics() {
        // Unicode whitespace stripping via String.strip() (not String.trim())
        assertEquals(
                "modeling-reference",
                McpToolSurfaceProjector.optionalTrimmedString(
                        Map.of("guide", "\u2000\u3000modeling-reference\u2003"), "guide"));
        assertEquals(
                null,
                McpToolSurfaceProjector.optionalTrimmedString(Map.of("guide", "\u2000\u3000\u2003"), "guide"));
        final IllegalArgumentException nonString = assertThrows(
                IllegalArgumentException.class,
                () -> McpToolSurfaceProjector.optionalTrimmedString(Map.of("guide", 42), "guide"));
        assertEquals("guide must be a string", nonString.getMessage());

        // optionalNullableInt & optionalInt range, fractional, non-finite, and type checks
        assertEquals(null, McpToolSurfaceProjector.optionalNullableInt(Map.of(), "startLine", 1, Integer.MAX_VALUE));
        assertEquals(15, McpToolSurfaceProjector.optionalInt(Map.of(), "limit", 15, 1, 100));
        assertEquals(7, McpToolSurfaceProjector.optionalNullableInt(Map.of("startLine", 7.0), "startLine", 1, 100));

        final IllegalArgumentException nonNumber = assertThrows(
                IllegalArgumentException.class,
                () -> McpToolSurfaceProjector.optionalNullableInt(Map.of("startLine", "1"), "startLine", 1, 100));
        assertEquals("startLine must be an integer", nonNumber.getMessage());

        for (final Object badValue : List.of(0, -1, 101, 1.5, Double.NaN, Double.POSITIVE_INFINITY)) {
            final IllegalArgumentException outOfRange = assertThrows(
                    IllegalArgumentException.class,
                    () -> McpToolSurfaceProjector.optionalNullableInt(
                            Map.of("endLine", badValue), "endLine", 1, 100));
            assertEquals("endLine must be an integer between 1 and 100", outOfRange.getMessage());
        }

        // toolEnvelope preserves key ordering: content, structuredContent, isError
        final Map<String, Object> env = McpToolSurfaceProjector.toolEnvelope(Map.of("ok", true), false);
        assertEquals(List.of("content", "structuredContent", "isError"), List.copyOf(env.keySet()));
        assertEquals(false, env.get("isError"));

        // End-to-end meta-tool and protocol rejection for unknown params, startLine/endLine bounds, Unicode strip, and
        // non-boolean includeOutOfScope
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final McpToolCatalog catalog = McpToolCatalog.of(List.of(
                tool("turboism.model_objects.read", McpOperationEffect.READ, McpExecutionAffinity.DIRECT, execution)));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(catalog, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final McpProtocol.Outcome badStartLine = protocol.handle(
                toolCallRequest(
                        201,
                        "turboism.catalog.get_guide_section",
                        Map.of("guide", "modeling-reference", "startLine", 0)),
                "s-helper",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(-32602, ((Number) error(badStartLine).get("code")).intValue());
        assertEquals(
                "startLine must be an integer between 1 and " + Integer.MAX_VALUE,
                error(badStartLine).get("data"));

        final McpProtocol.Outcome badEndLine = protocol.handle(
                toolCallRequest(
                        202,
                        "turboism.catalog.get_guide_section",
                        Map.of("guide", "modeling-reference", "endLine", 2.5)),
                "s-helper",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(-32602, ((Number) error(badEndLine).get("code")).intValue());
        assertEquals(
                "endLine must be an integer between 1 and " + Integer.MAX_VALUE,
                error(badEndLine).get("data"));

        final McpProtocol.Outcome unicodeGuide = protocol.handle(
                toolCallRequest(
                        203,
                        "turboism.catalog.get_guide_section",
                        Map.of("guide", "\u3000modeling-reference\u2000")),
                "s-helper",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(true, structured(unicodeGuide).get("ok"));
        assertEquals("modeling-reference", structured(unicodeGuide).get("guideId"));

        final McpProtocol.Outcome unknownGuideParam = protocol.handle(
                toolCallRequest(204, "turboism.catalog.get_guide_section", Map.of("extra", "nope")),
                "s-helper",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(-32602, ((Number) error(unknownGuideParam).get("code")).intValue());
        assertEquals("unknown parameter: extra", error(unknownGuideParam).get("data"));

        final McpProtocol.Outcome badBoolSearch = protocol.handle(
                toolCallRequest(
                        205, "turboism.catalog.search", Map.of("query", "model", "includeOutOfScope", "yes")),
                "s-helper",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(-32602, ((Number) error(badBoolSearch).get("code")).intValue());
        assertEquals("includeOutOfScope must be a boolean", error(badBoolSearch).get("data"));

        final McpProtocol.Outcome badBoolList = protocol.handle(
                toolCallRequest(
                        206, "turboism.catalog.list_operations", Map.of("includeOutOfScope", "yes")),
                "s-helper",
                false,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(-32602, ((Number) error(badBoolList).get("code")).intValue());
        assertEquals("includeOutOfScope must be a boolean", error(badBoolList).get("data"));

        final McpProtocol.Outcome unknownInitParam = protocol.handle(
                Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        207,
                        "method",
                        "initialize",
                        "params",
                        Map.of("protocolVersion", McpProtocol.VERSION, "extra", 1)),
                "s-helper");
        assertEquals(-32602, ((Number) error(unknownInitParam).get("code")).intValue());
        assertEquals("unknown parameter: extra", error(unknownInitParam).get("data"));
    }

    private McpServerLauncher.Dependencies productionDependencies() {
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
                FakeDirectUiScheduler.direct(),
                stateDir,
                0,
                2400,
                false);
    }

    private static McpRegisteredTool tool(
            final String name,
            final McpOperationEffect effect,
            final McpExecutionAffinity affinity,
            final McpExecutionBridge execution) {
        return McpRegisteredTool.typed(
                definition(name, emptyInputSchema()),
                effect,
                affinity,
                false,
                McpVersionSupport.unscoped(),
                execution,
                args -> envelope(Map.of("ok", true)));
    }

    private static McpRegisteredTool countingWriteTool(
            final String name,
            final McpExecutionAffinity affinity,
            final McpExecutionBridge execution,
            final AtomicInteger counter) {
        return McpRegisteredTool.typed(
                definition(name, closedInputSchema("value")),
                McpOperationEffect.UNDOABLE_WRITE,
                affinity,
                true,
                McpVersionSupport.unscoped(),
                execution,
                args -> {
                    counter.incrementAndGet();
                    return envelope(Map.of("ok", true, "echo", args.get("value")));
                });
    }

    private static Map<String, Object> definition(final String name, final Map<String, Object> inputSchema) {
        return Map.of(
                "name",
                name,
                "title",
                name,
                "description",
                "Test tool " + name,
                "inputSchema",
                inputSchema,
                "outputSchema",
                Map.of(
                        "type",
                        "object",
                        "properties",
                        Map.of("ok", Map.of("type", "boolean"), "echo", Map.of("type", "string")),
                        "required",
                        List.of("ok"),
                        "additionalProperties",
                        false));
    }

    private static Map<String, Object> emptyInputSchema() {
        return Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
    }

    private static Map<String, Object> closedInputSchema(final String field) {
        return Map.of(
                "type",
                "object",
                "properties",
                Map.of(field, Map.of("type", "string")),
                "required",
                List.of(field),
                "additionalProperties",
                false);
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(output))),
                "structuredContent",
                output,
                "isError",
                false);
    }

    private static Map<String, Object> initializeBody(final int id) {
        return Map.of(
                "jsonrpc",
                "2.0",
                "id",
                id,
                "method",
                "initialize",
                "params",
                Map.of(
                        "protocolVersion",
                        McpProtocol.VERSION,
                        "capabilities",
                        Map.of(),
                        "clientInfo",
                        Map.of("name", "shape-scope-test", "version", "1.0")));
    }

    private static Map<String, Object> listToolsRequest(final int id) {
        return Map.of("jsonrpc", "2.0", "id", id, "method", "tools/list", "params", Map.of());
    }

    private static Map<String, Object> toolCallRequest(
            final int id, final String name, final Map<String, Object> arguments) {
        return Map.of(
                "jsonrpc",
                "2.0",
                "id",
                id,
                "method",
                "tools/call",
                "params",
                Map.of("name", name, "arguments", arguments));
    }

    private static String initializeAndReady(
            final HttpClient client, final URI endpoint, final Map<String, String> extraHeaders) throws Exception {
        final HttpResponse<byte[]> initResp = post(client, endpoint, extraHeaders, initializeBody(1));
        assertEquals(200, initResp.statusCode());
        final String sessionId = initResp.headers().firstValue("MCP-Session-Id").orElseThrow();
        final HttpResponse<byte[]> readyResp = post(
                client,
                endpoint,
                Map.of("MCP-Session-Id", sessionId, "MCP-Protocol-Version", McpProtocol.VERSION),
                Map.of("jsonrpc", "2.0", "method", "notifications/initialized", "params", Map.of()));
        assertEquals(202, readyResp.statusCode());
        return sessionId;
    }

    private static Map<String, String> sessionHeaders(
            final String sessionId, final String token, final Map<String, String> extra) {
        final LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        headers.put("MCP-Session-Id", sessionId);
        headers.put("MCP-Protocol-Version", McpProtocol.VERSION);
        if (token != null) {
            headers.put("Authorization", "Bearer " + token);
        }
        headers.putAll(extra);
        return headers;
    }

    private static HttpResponse<byte[]> post(
            final HttpClient client,
            final URI endpoint,
            final Map<String, String> headers,
            final Map<String, Object> body)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json, text/event-stream")
                .header("Content-Type", "application/json");
        headers.forEach(builder::header);
        return client.send(
                builder.POST(HttpRequest.BodyPublishers.ofByteArray(Json.bytes(body)))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String bearer(final McpHttpServer server) throws IOException {
        return Files.readString(
                        server.connectionFile().getParent().resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                .strip();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listedTools(final McpProtocol.Outcome outcome) {
        return (List<Map<String, Object>>) result(outcome).get("tools");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listedToolsBody(final HttpResponse<byte[]> response) {
        assertEquals(200, response.statusCode());
        final Map<String, Object> parsed = object(Json.parseObject(response.body()));
        return (List<Map<String, Object>>) object(parsed.get("result")).get("tools");
    }

    private static List<String> toolNames(final List<Map<String, Object>> tools) {
        return tools.stream().map(t -> (String) t.get("name")).toList();
    }

    private static Map<String, Object> result(final McpProtocol.Outcome outcome) {
        assertEquals(200, outcome.status());
        return object(outcome.body().get("result"));
    }

    private static Map<String, Object> structured(final McpProtocol.Outcome outcome) {
        return object(result(outcome).get("structuredContent"));
    }

    private static Map<String, Object> structuredBody(final HttpResponse<byte[]> response) {
        assertEquals(200, response.statusCode());
        final Map<String, Object> parsed = object(Json.parseObject(response.body()));
        return object(object(parsed.get("result")).get("structuredContent"));
    }

    private static Map<String, Object> error(final McpProtocol.Outcome outcome) {
        return object(outcome.body().get("error"));
    }

    private static Map<String, Object> errorBody(final HttpResponse<byte[]> response) {
        final Map<String, Object> parsed = object(Json.parseObject(response.body()));
        return object(parsed.get("error"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        assertNotNull(value);
        return (Map<String, Object>) value;
    }
}
