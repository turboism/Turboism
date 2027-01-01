package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpGuideResources;
import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOutputSchemas;
import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.json.Json;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Public MCP contract for the expanded tool/resource/prompt surface. */
final class McpExpandedProtocolTest {

    @Test
    void initializeAdvertisesToolsResourcesAndPrompts() {
        final McpProtocol protocol = McpProtocol.forCatalogs(
                McpToolCatalog.empty(), McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final McpProtocol.Outcome outcome = protocol.handle(Map.of(
                "jsonrpc",
                "2.0",
                "id",
                1,
                "method",
                "initialize",
                "params",
                Map.of(
                        "protocolVersion", McpProtocol.VERSION,
                        "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "test", "version", "1"))));

        assertEquals(200, outcome.status());
        final Map<String, Object> response = object(outcome.body());
        final Map<String, Object> result = object(response.get("result"));
        final Map<String, Object> capabilities = object(result.get("capabilities"));
        assertTrue(capabilities.containsKey("tools"));
        assertTrue(capabilities.containsKey("resources"));
        assertTrue(capabilities.containsKey("prompts"));
        final String instructions = (String) result.get("instructions");
        assertTrue(instructions.contains("resources/list"));
        assertTrue(instructions.contains("turboism://active/document"));
        assertTrue(instructions.contains("turboism://active/model/overview"));
        assertTrue(instructions.contains(McpGuideResources.MODELING_REFERENCE));
        assertTrue(instructions.contains(McpGuideResources.ADVANCED_RIGGING_REFERENCE));
        assertTrue(instructions.contains(McpGuideResources.FACE_HEAD_REFINEMENT_REFERENCE));
        assertTrue(instructions.contains(McpGuideResources.LIVE2D_CONCEPTS));
        assertTrue(instructions.contains(McpGuideResources.CUBISM5_ADVANCED_FEATURES));
        assertTrue(instructions.contains(McpGuideResources.LIVE2D_ANIMATION_REFERENCE));
        assertTrue(instructions.contains(McpGuideResources.PLUGIN_DEVELOPMENT));
    }

    @Test
    void toolCatalogAddsOutputContractAndRejectsUnknownToolsAtProtocolLevel() {
        final McpToolCatalog tools = new McpToolCatalog(
                java.util.List.of(Map.of(
                        "name", "known",
                        "description", "Known test tool",
                        "inputSchema", Map.of("type", "object"))),
                (name, arguments) -> Map.of(
                        "content", java.util.List.of(),
                        "structuredContent", Map.of("ok", true),
                        "isError", false));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(tools, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final Map<String, Object> listed = result(protocol.handle(request(1, "tools/list", Map.of())));
        assertTrue(object(list(listed.get("tools")).get(0)).containsKey("outputSchema"));

        final Map<String, Object> envelope =
                object(protocol.handle(request(2, "tools/call", Map.of("name", "missing", "arguments", Map.of())))
                        .body());
        assertEquals(-32602L, ((Number) object(envelope.get("error")).get("code")).longValue());
    }

    @Test
    void toolListDeclaresObjectRootsAndPreservesUnionBranches() {
        final Map<String, Object> branch = McpSchemas.object(Map.of("ok", Map.of("const", true)));
        final Map<String, Object> alternative = McpSchemas.object(Map.of("ok", Map.of("const", false)));
        final Map<String, Object> union = McpSchemas.oneOf(branch, alternative);
        final McpToolCatalog tools = new McpToolCatalog(
                java.util.List.of(Map.of("name", "union", "inputSchema", union, "outputSchema", union)),
                (name, arguments) -> toolEnvelope(arguments));
        final McpProtocol protocol =
                McpProtocol.forCatalogs(tools, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final Map<String, Object> listed = result(protocol.handle(request(1, "tools/list", Map.of())));
        final Map<String, Object> tool = object(list(listed.get("tools")).get(0));
        final Map<String, Object> expected = Map.of("type", "object", "oneOf", union.get("oneOf"));
        assertEquals(expected, tool.get("inputSchema"));
        assertEquals(expected, tool.get("outputSchema"));
        assertFalse(union.containsKey("type"));
    }

    @Test
    void toolCatalogValidatesAdvertisedOutputAndTextEquivalence() {
        final Map<String, Object> outputSchema = Map.of(
                "type",
                "object",
                "properties",
                Map.of(
                        "ok", Map.of("const", true),
                        "value", Map.of("type", "string")),
                "required",
                java.util.List.of("ok", "value"),
                "additionalProperties",
                false);
        final McpToolCatalog valid = new McpToolCatalog(
                java.util.List.of(Map.of(
                        "name", "validated", "inputSchema", Map.of("type", "object"), "outputSchema", outputSchema)),
                (name, arguments) -> toolEnvelope(Map.of("ok", true, "value", "actual")));

        final Map<String, Object> validEnvelope = valid.call("validated", Map.of());
        assertEquals(
                validEnvelope.get("structuredContent"),
                Json.parseObject(
                        ((String) object(list(validEnvelope.get("content")).get(0))
                                        .get("text"))
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        final McpToolCatalog invalid = new McpToolCatalog(
                java.util.List.of(Map.of(
                        "name", "invalid", "inputSchema", Map.of("type", "object"), "outputSchema", outputSchema)),
                (name, arguments) -> toolEnvelope(Map.of("ok", true, "value", 7)));
        final Map<String, Object> invalidEnvelope = invalid.call("invalid", Map.of());
        assertTrue((Boolean) invalidEnvelope.get("isError"));
        final Map<String, Object> invalidOutput = object(invalidEnvelope.get("structuredContent"));
        assertFalse((Boolean) invalidOutput.get("ok"));
        assertEquals(
                "INTERNAL_OUTPUT_INVALID", object(invalidOutput.get("error")).get("code"));
    }

    @Test
    void productionSchemasAreStandardMcpObjectSchemas() {
        for (Map<String, Object> schema : java.util.List.of(
                McpOutputSchemas.modelObjectBatch(),
                McpOutputSchemas.parameterBatch(),
                McpOutputSchemas.bindingBatch(),
                McpOutputSchemas.historyMove(),
                McpOutputSchemas.editorCommand())) {
            assertEquals("object", schema.get("type"));
            assertTrue(schema.containsKey("oneOf"));
        }
        final Map<String, Object> editorInput = object(new McpHistoryCommandDomain(
                        dev.turboism.sdk.cubism.history.CubismHistory.unavailable(),
                        dev.turboism.sdk.cubism.command.EditorCommandService.unavailable())
                .tools().definitions().stream()
                        .filter(definition ->
                                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE.equals(definition.get("name")))
                        .findFirst()
                        .orElseThrow()
                        .get("inputSchema"));
        assertEquals("object", editorInput.get("type"));
        assertTrue(editorInput.containsKey("oneOf"));
    }

    @Test
    void productionOutputSchemasRejectUnknownNestedOperationPayloads() {
        final McpToolCatalog catalog = new McpToolCatalog(
                java.util.List.of(Map.of(
                        "name", "parameter-batch",
                        "inputSchema", Map.of("type", "object"),
                        "outputSchema", McpOutputSchemas.parameterBatch())),
                (name, arguments) -> toolEnvelope(Map.of(
                        "ok",
                        true,
                        "stopOnError",
                        false,
                        "results",
                        java.util.List.of(Map.of(
                                "index",
                                0,
                                "operation",
                                "set_value",
                                "ok",
                                true,
                                "result",
                                Map.of("unexpected", true))),
                        "parameters",
                        java.util.List.of())));

        final Map<String, Object> envelope = catalog.call("parameter-batch", Map.of());
        assertTrue((Boolean) envelope.get("isError"));
        assertEquals(
                "INTERNAL_OUTPUT_INVALID",
                object(object(envelope.get("structuredContent")).get("error")).get("code"));
    }

    @Test
    void listCursorsAreOpaqueAndBoundToTheSessionAndMethod() {
        final int total = McpProtocol.DEFAULT_PAGE_SIZE + 5;
        final java.util.List<Map<String, Object>> definitions = new java.util.ArrayList<>();
        for (int index = 0; index < total; index++) {
            definitions.add(Map.of(
                    "name", "tool_" + index,
                    "description", "Tool " + index,
                    "inputSchema", Map.of("type", "object")));
        }
        final McpProtocol protocol = McpProtocol.forCatalogs(
                new McpToolCatalog(definitions, (name, arguments) -> Map.of()),
                McpResourceCatalog.empty(),
                McpPromptCatalog.defaults());

        final Map<String, Object> first = result(protocol.handle(request(1, "tools/list", Map.of()), "session-a"));
        assertEquals(McpProtocol.DEFAULT_PAGE_SIZE, list(first.get("tools")).size());
        final String cursor = (String) first.get("nextCursor");

        final Map<String, Object> second =
                result(protocol.handle(request(2, "tools/list", Map.of("cursor", cursor)), "session-a"));
        assertEquals(5, list(second.get("tools")).size());
        assertTrue(!second.containsKey("nextCursor"));

        final Map<String, Object> wrongSession =
                object(protocol.handle(request(3, "tools/list", Map.of("cursor", cursor)), "session-b")
                        .body());
        assertEquals(-32602L, ((Number) object(wrongSession.get("error")).get("code")).longValue());

        final Map<String, Object> wrongMethod =
                object(protocol.handle(request(4, "prompts/list", Map.of("cursor", cursor)), "session-a")
                        .body());
        assertEquals(-32602L, ((Number) object(wrongMethod.get("error")).get("code")).longValue());
    }

    @Test
    void cancellationNotificationCancelsMatchingActiveRequest() throws Exception {
        final McpRequestRegistry requests = new McpRequestRegistry();
        final McpProtocol protocol = McpProtocol.forCatalogs(
                McpToolCatalog.empty(), McpResourceCatalog.empty(), McpPromptCatalog.defaults(), requests);
        final java.util.concurrent.CountDownLatch active = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch released = new java.util.concurrent.CountDownLatch(1);
        final Thread worker = new Thread(() -> {
            try (McpRequestRegistry.Scope ignored = requests.enter("session-a", 7)) {
                active.countDown();
                while (!McpRequestRegistry.cancelled()) Thread.onSpinWait();
            } finally {
                released.countDown();
            }
        });
        worker.start();
        assertTrue(active.await(5, java.util.concurrent.TimeUnit.SECONDS));

        final McpProtocol.Outcome outcome = protocol.handle(
                Map.of(
                        "jsonrpc", "2.0",
                        "method", "notifications/cancelled",
                        "params", Map.of("requestId", 7, "reason", "test")),
                "session-a");
        assertEquals(202, outcome.status());
        assertTrue(released.await(5, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(!requests.cancel("session-a", 7));
    }

    @Test
    void cancelledToolRequestReturnsStableToolErrorEnvelope() {
        final McpToolCatalog tools = new McpToolCatalog(
                java.util.List.of(Map.of("name", "cancelled", "inputSchema", Map.of("type", "object"))),
                (name, arguments) -> {
                    throw new java.util.concurrent.CancellationException();
                });
        final McpProtocol protocol =
                McpProtocol.forCatalogs(tools, McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final Map<String, Object> result =
                result(protocol.handle(request(8, "tools/call", Map.of("name", "cancelled", "arguments", Map.of()))));
        assertTrue((Boolean) result.get("isError"));
        final Map<String, Object> output = object(result.get("structuredContent"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("CANCELLED", object(output.get("error")).get("code"));
    }

    @Test
    void cancelledResourceRequestUsesJsonRpcErrorRatherThanToolEnvelope() {
        final McpResourceCatalog resources = new McpResourceCatalog(java.util.List.of(), java.util.List.of(), uri -> {
            throw new java.util.concurrent.CancellationException();
        });
        final McpProtocol protocol =
                McpProtocol.forCatalogs(McpToolCatalog.empty(), resources, McpPromptCatalog.defaults());

        final Map<String, Object> envelope =
                object(protocol.handle(request(9, "resources/read", Map.of("uri", "turboism://active/document")))
                        .body());
        final Map<String, Object> error = object(envelope.get("error"));
        assertEquals(-32800L, ((Number) error.get("code")).longValue());
        assertEquals("Request cancelled", error.get("message"));
        assertFalse(envelope.containsKey("result"));
    }

    @Test
    void initializeNegotiatesSupportedAndUnknownProtocolVersions() {
        final McpProtocol protocol = McpProtocol.forCatalogs(
                McpToolCatalog.empty(), McpResourceCatalog.empty(), McpPromptCatalog.defaults());

        final Map<String, Object> supported = result(protocol.handle(initializeRequest(1, "2025-06-18")));
        assertEquals("2025-06-18", supported.get("protocolVersion"));

        final Map<String, Object> unknown = result(protocol.handle(initializeRequest(2, "2099-01-01")));
        assertEquals(McpProtocol.VERSION, unknown.get("protocolVersion"));
    }

    @Test
    void exposesResourcesAndWorkflowPrompts() {
        final McpResourceCatalog resources = new McpResourceCatalog(
                java.util.List.of(Map.of(
                        "uri", "turboism://active/document",
                        "name", "active-document",
                        "mimeType", "application/json")),
                java.util.List.of(),
                uri -> {
                    if (!"turboism://active/document".equals(uri)) {
                        throw new McpResourceCatalog.ResourceNotFound(uri);
                    }
                    return java.util.List.of(Map.of(
                            "uri", uri,
                            "mimeType", "application/json",
                            "text", "{\"ok\":true}"));
                });
        final McpProtocol protocol =
                McpProtocol.forCatalogs(McpToolCatalog.empty(), resources, McpPromptCatalog.defaults());

        final Map<String, Object> listedResources = result(protocol.handle(request(1, "resources/list", Map.of())));
        assertEquals(1, list(listedResources.get("resources")).size());

        final Map<String, Object> read =
                result(protocol.handle(request(2, "resources/read", Map.of("uri", "turboism://active/document"))));
        assertEquals(
                "turboism://active/document",
                object(list(read.get("contents")).get(0)).get("uri"));

        final Map<String, Object> listedPrompts = result(protocol.handle(request(3, "prompts/list", Map.of())));
        assertEquals(11, list(listedPrompts.get("prompts")).size());
        final java.util.Set<Object> promptNames = list(listedPrompts.get("prompts")).stream()
                .map(McpExpandedProtocolTest::object)
                .map(definition -> definition.get("name"))
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(promptNames.contains("diagnose_environment"));
        assertTrue(promptNames.contains("inspect_model_diagnostics"));
        assertTrue(promptNames.contains("rig_live2d_model"));
        assertTrue(promptNames.contains("animate_live2d_model"));
        assertTrue(promptNames.contains("develop_turboism_plugin"));

        final Map<String, Object> rigPrompt =
                result(protocol.handle(request(61, "prompts/get", Map.of("name", "rig_live2d_model"))));
        final String rigText =
                (String) object(object(list(rigPrompt.get("messages")).get(0)).get("content"))
                        .get("text");
        assertTrue(rigText.contains(McpGuideResources.MODELING_REFERENCE));
        assertTrue(rigText.contains(McpGuideResources.ADVANCED_RIGGING_REFERENCE));
        assertTrue(rigText.contains(McpGuideResources.FACE_HEAD_REFINEMENT_REFERENCE));
        assertTrue(rigText.contains(McpGuideResources.LIVE2D_CONCEPTS));
        assertTrue(rigText.contains(McpGuideResources.CUBISM5_ADVANCED_FEATURES));

        final Map<String, Object> pluginPrompt =
                result(protocol.handle(request(65, "prompts/get", Map.of("name", "develop_turboism_plugin"))));
        final String pluginPromptText = (String)
                object(object(list(pluginPrompt.get("messages")).get(0)).get("content"))
                        .get("text");
        assertTrue(pluginPromptText.contains(McpGuideResources.PLUGIN_DEVELOPMENT));
        assertTrue(pluginPromptText.contains("https://turboism.dev/docs/en/build-a-plugin/overview"));
        assertTrue(pluginPromptText.contains("https://turboism.dev/docs/en/reference/sdk-api"));
        assertTrue(pluginPromptText.contains("Python plugin"));
        assertTrue(pluginPromptText.contains("Python script"));
        assertTrue(pluginPromptText.contains("plugin.json"));
        assertTrue(pluginPromptText.contains("https://turboism.dev/plugins/submit"));

        final Map<String, Object> animationPrompt =
                result(protocol.handle(request(67, "prompts/get", Map.of("name", "animate_live2d_model"))));
        final String animationPromptText = (String)
                object(object(list(animationPrompt.get("messages")).get(0)).get("content"))
                        .get("text");
        assertTrue(animationPromptText.contains(McpGuideResources.LIVE2D_ANIMATION_REFERENCE));
        assertTrue(animationPromptText.contains(McpGuideResources.LIVE2D_CONCEPTS));

        final McpProtocol guideProtocol = McpProtocol.forCatalogs(
                McpToolCatalog.empty(), McpGuideResources.catalog(), McpPromptCatalog.defaults());
        final Map<String, Object> guideRead = result(guideProtocol.handle(
                request(62, "resources/read", Map.of("uri", McpGuideResources.MODELING_REFERENCE))));
        final Map<String, Object> guideContent =
                object(list(guideRead.get("contents")).get(0));
        assertEquals("text/markdown", guideContent.get("mimeType"));
        final String guideText = (String) guideContent.get("text");
        assertTrue(guideText.contains("Nose_Warp_XY"));
        assertTrue(guideText.contains("Ears_Warp_XY"));
        assertTrue(guideText.contains("<Object>[-Physics]-<Action>"));

        final Map<String, Object> advancedRead = result(guideProtocol.handle(
                request(63, "resources/read", Map.of("uri", McpGuideResources.ADVANCED_RIGGING_REFERENCE))));
        final String advancedText =
                (String) object(list(advancedRead.get("contents")).get(0)).get("text");
        assertTrue(advancedText.contains("Chin_Erase_Mask"));
        assertTrue(advancedText.contains("Sweater_ArmL_GlueHelper"));

        final Map<String, Object> conceptsRead = result(
                guideProtocol.handle(request(64, "resources/read", Map.of("uri", McpGuideResources.LIVE2D_CONCEPTS))));
        final String conceptsText =
                (String) object(list(conceptsRead.get("contents")).get(0)).get("text");
        assertTrue(conceptsText.contains("ParamAngleX"));
        assertTrue(conceptsText.contains(".motionsync3.json"));
        assertTrue(conceptsText.contains("Offscreen Drawing"));

        final Map<String, Object> pluginGuideRead = result(guideProtocol.handle(
                request(66, "resources/read", Map.of("uri", McpGuideResources.PLUGIN_DEVELOPMENT))));
        final Map<String, Object> pluginGuideContent =
                object(list(pluginGuideRead.get("contents")).get(0));
        assertEquals("text/markdown", pluginGuideContent.get("mimeType"));
        final String pluginGuideText = (String) pluginGuideContent.get("text");
        assertTrue(pluginGuideText.contains("https://turboism.dev/docs/en/build-a-plugin/llm-coding-context"));
        assertTrue(pluginGuideText.contains("https://github.com/turboism/turboism-plugin-template"));
        assertTrue(pluginGuideText.contains("https://turboism.dev/docs/en/reference/sdk-api"));
        assertTrue(pluginGuideText.contains("compileOnly"));
        assertTrue(pluginGuideText.contains("Python SDK"));
        assertTrue(pluginGuideText.contains("Python plugin"));
        assertTrue(pluginGuideText.contains("Python script"));
        assertTrue(pluginGuideText.contains("script.json"));
        assertTrue(pluginGuideText.contains("https://turboism.dev/plugins/submit"));
        assertTrue(pluginGuideText.contains("ActionRegistry.Action.of"));
        assertTrue(pluginGuideText.contains("find_by_id"));
        assertTrue(pluginGuideText.contains("turboism.cubism.model.write"));
        final int scriptExampleIndex = pluginGuideText.indexOf("\"id\": \"demo.batch-angle-check\"");
        assertTrue(scriptExampleIndex >= 0);
        assertTrue(pluginGuideText.substring(scriptExampleIndex).contains("\"turboism.cubism.model.write\""));
        assertTrue(pluginGuideText.contains("32 MiB"));
        assertTrue(pluginGuideText.contains("16 MiB"));
        assertTrue(pluginGuideText.contains("128 MiB"));
        assertTrue(pluginGuideText.contains("2048"));
        assertTrue(pluginGuideText.contains("requiresPython"));
        assertTrue(pluginGuideText.contains("vendorDir"));
        assertTrue(pluginGuideText.contains("https://turboism.dev/docs/en/beta/build-a-plugin/python-sdk"));
        assertTrue(pluginGuideText.contains("https://turboism.dev/docs/en/beta/build-a-plugin/local-development"));
        assertTrue(pluginGuideText.contains("https://turboism.dev/docs/python-sdk/index.html"));
        assertTrue(pluginGuideText.contains("https://github.com/turboism/Turboism/blob/main/docs/RELEASING.md"));
        assertTrue(pluginGuideText.contains("`format`"));
        assertTrue(pluginGuideText.contains("`resources`"));
        assertTrue(pluginGuideText.contains("`i18n`"));
        assertTrue(pluginGuideText.contains("`capabilities`"));
        assertTrue(pluginGuideText.contains("`lifecycle`"));
        assertTrue(pluginGuideText.contains("`category`"));
        assertTrue(pluginGuideText.contains("`tags`"));
        assertTrue(pluginGuideText.contains("`eventExports`"));
        assertTrue(pluginGuideText.contains("`eventImports`"));
        assertTrue(pluginGuideText.contains("`eventContracts`"));
        assertTrue(pluginGuideText.contains("normalizeLegacyV2"));
        assertTrue(pluginGuideText.contains("[0.70.17,)"));
        assertTrue(pluginGuideText.contains("[0.70.19,)"));
        assertTrue(pluginGuideText.contains("PluginCustomEvent"));
        assertTrue(pluginGuideText.contains("BeforeVeto"));
        assertTrue(pluginGuideText.contains("PythonWorkerSandbox"));
        assertTrue(pluginGuideText.contains("SdkFuture"));
        assertTrue(pluginGuideText.contains("SdkInputStream"));
        assertTrue(pluginGuideText.contains("failure_boundary"));
        assertTrue(pluginGuideText.contains("README_ja.md"));
        assertTrue(pluginGuideText.contains("README_ko.md"));
        assertFalse(pluginGuideText.contains("](../../"));
        assertFalse(pluginGuideText.contains("](../"));
        assertFalse(Pattern.compile("\\bfrom turboism\\.action import Action\\b")
                .matcher(pluginGuideText)
                .find());
        assertFalse(pluginGuideText.contains("parameters().find("));

        final Map<String, Object> animationRead = result(guideProtocol.handle(
                request(68, "resources/read", Map.of("uri", McpGuideResources.LIVE2D_ANIMATION_REFERENCE))));
        final Map<String, Object> animationContent =
                object(list(animationRead.get("contents")).get(0));
        assertEquals("text/markdown", animationContent.get("mimeType"));
        final String animationText = (String) animationContent.get("text");
        assertTrue(animationText.contains("Onion Skin Markers"));
        assertTrue(animationText.contains("Loop Editing Support"));
        assertTrue(animationText.contains("Bake Animation from Physics"));

        final Map<String, Object> featuresRead = result(guideProtocol.handle(
                request(69, "resources/read", Map.of("uri", McpGuideResources.CUBISM5_ADVANCED_FEATURES))));
        final Map<String, Object> featuresContent =
                object(list(featuresRead.get("contents")).get(0));
        assertEquals("text/markdown", featuresContent.get("mimeType"));
        final String featuresText = (String) featuresContent.get("text");
        assertTrue(featuresText.contains("Apply 3D Rotation Expression"));
        assertTrue(featuresText.contains("Depth Estimation"));
        assertTrue(featuresText.contains("Paste Inverted Shape"));
        assertTrue(featuresText.contains("VTube Studio"));

        final Map<String, Object> faceRead = result(guideProtocol.handle(
                request(70, "resources/read", Map.of("uri", McpGuideResources.FACE_HEAD_REFINEMENT_REFERENCE))));
        final Map<String, Object> faceContent =
                object(list(faceRead.get("contents")).get(0));
        assertEquals("text/markdown", faceContent.get("mimeType"));
        final String faceText = (String) faceContent.get("text");
        assertTrue(faceText.contains("Face_Line_Underfill"));
        assertTrue(faceText.contains("Chin_Erase_Mask"));
        assertTrue(faceText.contains("Nose_XY"));

        final Map<String, Object> prompt =
                result(protocol.handle(request(4, "prompts/get", Map.of("name", "inspect_active_document"))));
        assertEquals(1, list(prompt.get("messages")).size());
        for (String name : java.util.List.of("diagnose_environment", "inspect_model_diagnostics")) {
            final Map<String, Object> diagnosticPrompt =
                    result(protocol.handle(request(40 + name.length(), "prompts/get", Map.of("name", name))));
            assertEquals(1, list(diagnosticPrompt.get("messages")).size());
        }
        final Map<String, Object> repairPrompt =
                result(protocol.handle(request(60, "prompts/get", Map.of("name", "repair_parameter_bindings"))));
        final String repairText = (String)
                object(object(list(repairPrompt.get("messages")).get(0)).get("content"))
                        .get("text");
        assertTrue(repairText.contains("turboism://active/model/parameter-bindings"));
        assertTrue(repairText.contains("turboism://active/model/parameters/{parameterId}/bindings"));

        final Map<String, Object> missingEnvelope =
                object(protocol.handle(request(5, "resources/read", Map.of("uri", "turboism://missing")))
                        .body());
        assertEquals(-32002L, ((Number) object(missingEnvelope.get("error")).get("code")).longValue());
        final String hint = (String) object(missingEnvelope.get("error")).get("data");
        assertTrue(hint.contains("resources/list"));
        assertTrue(hint.contains("not a connection failure"));
    }

    @Test
    void resourceFailuresHaveStableRpcClassification() {
        final McpProtocol unavailable =
                protocolWithResourceFailure(new UnsupportedOperationException("active model is unavailable"));
        final Map<String, Object> unavailableError = rpcError(unavailable, 1);
        assertEquals(-32003L, ((Number) unavailableError.get("code")).longValue());
        assertEquals("Resource unavailable", unavailableError.get("message"));
        assertEquals("active model is unavailable", unavailableError.get("data"));

        final McpProtocol denied = protocolWithResourceFailure(
                new dev.turboism.sdk.permission.CubismPermissionException("model read permission denied"));
        final Map<String, Object> deniedError = rpcError(denied, 2);
        assertEquals(-32001L, ((Number) deniedError.get("code")).longValue());
        assertEquals("Resource permission denied", deniedError.get("message"));
        assertEquals("model read permission denied", deniedError.get("data"));

        final McpProtocol backend =
                protocolWithResourceFailure(new IllegalStateException("native host state is stale"));
        final Map<String, Object> backendError = rpcError(backend, 3);
        assertEquals(-32603L, ((Number) backendError.get("code")).longValue());
        assertEquals("Internal error", backendError.get("message"));
        assertEquals("resource read failed", backendError.get("data"));

        final McpProtocol timeout = protocolWithResourceFailure(new McpExecutionBridge.ExecutionFailure(
                "MCP operation timed out", new java.util.concurrent.TimeoutException()));
        final Map<String, Object> timeoutError = rpcError(timeout, 4);
        assertEquals(-32004L, ((Number) timeoutError.get("code")).longValue());
        assertEquals("Resource read timed out", timeoutError.get("message"));

        final McpProtocol internalToolDenied = protocolWithResourceOutput(
                Map.of("ok", false, "error", Map.of("code", "PERMISSION_DENIED", "message", "denied")));
        final Map<String, Object> internalToolDeniedError = rpcError(internalToolDenied, 4);
        assertEquals(-32001L, ((Number) internalToolDeniedError.get("code")).longValue());

        final McpProtocol internalToolUnavailable = protocolWithResourceOutput(
                Map.of("ok", false, "error", Map.of("code", "UNAVAILABLE", "message", "unavailable")));
        final Map<String, Object> internalToolUnavailableError = rpcError(internalToolUnavailable, 5);
        assertEquals(-32003L, ((Number) internalToolUnavailableError.get("code")).longValue());

        final McpProtocol staleException = protocolWithResourceFailure(new McpExpectedState.ValidationException(
                "STALE_STATE",
                "Expected state generation/revision no longer matches. " + McpListQuery.STALE_RECOVERY_HINT));
        final Map<String, Object> staleExceptionError = rpcError(staleException, 6);
        assertEquals(-32005L, ((Number) staleExceptionError.get("code")).longValue());
        assertEquals("Resource state stale", staleExceptionError.get("message"));
        assertEquals("STALE_STATE", object(staleExceptionError.get("data")).get("code"));
        assertTrue(object(staleExceptionError.get("data"))
                .get("recovery")
                .toString()
                .contains("page 1"));

        final McpProtocol internalToolStale = protocolWithResourceOutput(
                Map.of("ok", false, "error", Map.of("code", "STALE_STATE", "message", "stale snapshot")));
        final Map<String, Object> internalToolStaleError = rpcError(internalToolStale, 7);
        assertEquals(-32005L, ((Number) internalToolStaleError.get("code")).longValue());
        assertEquals("STALE_STATE", object(internalToolStaleError.get("data")).get("code"));
    }

    private static McpProtocol protocolWithResourceFailure(final RuntimeException failure) {
        return McpProtocol.forCatalogs(
                McpToolCatalog.empty(),
                new McpResourceCatalog(java.util.List.of(), java.util.List.of(), uri -> {
                    throw failure;
                }),
                McpPromptCatalog.defaults());
    }

    private static McpProtocol protocolWithResourceOutput(final Map<String, Object> output) {
        return McpProtocol.forCatalogs(
                McpToolCatalog.empty(),
                new McpResourceCatalog(
                        java.util.List.of(),
                        java.util.List.of(),
                        uri -> java.util.List.of(
                                Map.of("uri", uri, "mimeType", "application/json", "text", Json.stringify(output)))),
                McpPromptCatalog.defaults());
    }

    private static Map<String, Object> rpcError(final McpProtocol protocol, final int id) {
        return object(object(protocol.handle(request(id, "resources/read", Map.of("uri", "turboism://active/document")))
                        .body())
                .get("error"));
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> output) {
        return Map.of(
                "content",
                java.util.List.of(Map.of("type", "text", "text", Json.stringify(output))),
                "structuredContent",
                output,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    private static Map<String, Object> initializeRequest(final int id, final String protocolVersion) {
        return request(
                id,
                "initialize",
                Map.of(
                        "protocolVersion", protocolVersion,
                        "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "test", "version", "1")));
    }

    private static Map<String, Object> request(final int id, final String method, final Map<String, Object> params) {
        return Map.of("jsonrpc", "2.0", "id", id, "method", method, "params", params);
    }

    private static Map<String, Object> result(final McpProtocol.Outcome outcome) {
        return object(object(outcome.body()).get("result"));
    }

    @SuppressWarnings("unchecked")
    private static java.util.List<Object> list(final Object value) {
        return (java.util.List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }
}
