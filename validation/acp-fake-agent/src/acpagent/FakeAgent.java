package acpagent;

import dev.turboism.sdk.json.Json;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scripted ACP agent for the {@code acp} exact-host validation capability.
 *
 * <p>On the ACP side it answers the minimal v1 handshake, asserts that {@code session/new}
 * carries exactly one credential-free stdio MCP server, then drives that bridge end to end:
 * initialize, tool discovery, one {@code rename} mutation through
 * {@code turboism.model_objects.apply}, resource readback, guarded history undo, restored
 * readback, and a balanced history position. Every step lands in the assertion ledger that the
 * probe and the runner judge.</p>
 */
public final class FakeAgent {

    private final Scenario scenario;
    private final Ledger ledger = new Ledger();
    private Map<String, Object> stdioServer;
    private boolean scenarioStarted;
    private Writer protocolOutput;
    private final java.util.concurrent.CompletableFuture<String> permissionDecision =
            new java.util.concurrent.CompletableFuture<>();

    private FakeAgent(final Scenario scenario) {
        this.scenario = scenario;
    }

    /** Runs the agent against stdio; returns only after stdin EOF. */
    public static void main(final String[] args) throws Exception {
        final FakeAgent agent = new FakeAgent(Scenario.load());
        agent.serve(System.in, System.out);
    }

    private void serve(final InputStream input, final java.io.OutputStream output) {
        final Writer stdout = new OutputStreamWriter(output, StandardCharsets.UTF_8);
        protocolOutput = stdout;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank()) continue;
                try {
                    handle(line, stdout);
                } catch (RuntimeException failure) {
                    System.err.println("acp-fake-agent: " + failure);
                }
            }
        } catch (IOException failure) {
            System.err.println("acp-fake-agent: stdin failed: " + failure);
        }
    }

    private synchronized void handle(final String line, final Writer stdout) throws IOException {
        final Map<String, ?> message;
        try {
            message = Json.parseObject(line);
        } catch (IllegalArgumentException malformed) {
            return;
        }
        final Object id = message.get("id");
        final Object method = message.get("method");
        if (!(method instanceof String name)) {
            if (Long.valueOf(7001L).equals(id) || Integer.valueOf(7001).equals(id)) {
                final Map<String, Object> res = objectValue(message.get("result"));
                final Map<String, Object> outcome = objectValue(res.get("outcome"));
                permissionDecision.complete(String.valueOf(outcome.getOrDefault("optionId", outcome.get("outcome"))));
            }
            return;
        }
        if (id == null) return;
        final Map<String, Object> params = objectValue(message.get("params"));
        if ("session/prompt".equals(name)) {
            final Thread promptThread =
                    new Thread(() -> handleUiShowcasePrompt(id, stdout), "turboism-acp-fake-prompt");
            promptThread.setDaemon(true);
            promptThread.start();
            return;
        }
        final Map<String, Object> result =
                switch (name) {
                    case "initialize" -> initializeResult();
                    case "session/new", "session/load" -> newSessionResult(params);
                    case "session/list" ->
                        Map.of(
                                "sessions",
                                List.of(
                                        Map.of("sessionId", "foreign-cli-session", "title", "Created outside Turboism"),
                                        Map.of("sessionId", "fake-session-1", "title", "Turboism-owned session")));
                    case "session/set_config_option" ->
                        Map.of(
                                "configOptions",
                                showcaseConfigOptions(
                                        String.valueOf(params.getOrDefault("value", "claude-sonnet-4-5"))));
                    default -> new LinkedHashMap<>();
                };
        final LinkedHashMap<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("result", result);
        sendLine(stdout, Json.stringify(response));
        // Publish the session identity before any scenario notifications.
        if ((name.equals("session/new") || name.equals("session/load")) && !scenarioStarted) {
            scenarioStarted = true;
            final Thread scenarioThread = new Thread(this::runScenario, "turboism-acp-fake-scenario");
            scenarioThread.setDaemon(true);
            scenarioThread.start();
        }
    }

    private Map<String, Object> initializeResult() {
        final LinkedHashMap<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("loadSession", true);
        capabilities.put("sessionCapabilities", Map.of("list", Map.of()));
        final LinkedHashMap<String, Object> agentInfo = new LinkedHashMap<>();
        agentInfo.put("name", "acp-fake-agent");
        agentInfo.put("title", "ACP Fake Validation Agent");
        agentInfo.put("version", "0.0.0");
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", 1L);
        result.put("agentCapabilities", capabilities);
        result.put("agentInfo", agentInfo);
        return result;
    }

    private Map<String, Object> newSessionResult(final Map<String, Object> params) {
        assertStdioAttachment(params);
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("sessionId", "fake-session-1");
        return result;
    }

    private void assertStdioAttachment(final Map<String, Object> params) {
        final List<Object> servers = listValue(params.get("mcpServers"));
        if (servers.size() != 1) {
            ledger.fail("mcpServersStdio", "expected_exactly_one_mcp_server_got_" + servers.size());
            return;
        }
        final Map<String, Object> server = objectValue(servers.get(0));
        if (!"turboism".equals(server.get("name"))) {
            ledger.fail("mcpServersStdio", "server_name_is_not_turboism");
            return;
        }
        if (!(server.get("command") instanceof String command) || command.isBlank()) {
            ledger.fail("mcpServersStdio", "missing_stdio_command");
            return;
        }
        final List<Object> args = listValue(server.get("args"));
        if (!(server.get("env") instanceof List<?> env) || !env.isEmpty()) {
            ledger.fail("mcpServersStdio", "stdio_env_is_not_empty");
            return;
        }
        final LinkedHashMap<String, Object> captured = new LinkedHashMap<>();
        captured.put("command", command);
        captured.put("args", new ArrayList<>(args));
        stdioServer = captured;
        ledger.pass("mcpServersStdio");
        assertPayloadCredentialFree(captured);
    }

    private void assertPayloadCredentialFree(final Map<String, Object> server) {
        final String tokenText = readTokenText();
        if (tokenText == null || tokenText.isBlank()) {
            ledger.fail("payloadCredentialFree", "token_file_unreadable_for_negative_check");
            return;
        }
        final String payload = Json.stringify(server);
        if (payload.contains(tokenText) || payload.contains("Authorization")) {
            ledger.fail("payloadCredentialFree", "payload_contains_token_material");
            return;
        }
        ledger.pass("payloadCredentialFree");
    }

    private String readTokenText() {
        try {
            return Files.readString(scenario.tokenFile, StandardCharsets.UTF_8).strip();
        } catch (IOException unreadable) {
            return null;
        }
    }

    private void runScenario() {
        try {
            driveBridge();
        } catch (RuntimeException | IOException failure) {
            ledger.fail(
                    "bridgeMcpInitialize",
                    "scenario_error_" + failure.getClass().getSimpleName());
        }
        try {
            ledger.write(scenario.resultFile, scenario.runId);
        } catch (IOException failure) {
            System.err.println("acp-fake-agent: could not write result file " + scenario.resultFile + ": " + failure);
        }
    }

    private void driveBridge() throws IOException {
        if (stdioServer == null) {
            ledger.fail("bridgeMcpInitialize", "no_stdio_server_was_attached");
            return;
        }
        final List<String> command = List.of(String.valueOf(stdioServer.get("command")));
        final List<String> args = stringList(stdioServer.get("args"));
        final long timeout = scenario.stepTimeoutSeconds;
        try (BridgeClient bridge = BridgeClient.start(command, args)) {
            final LinkedHashMap<String, Object> initializeParams = new LinkedHashMap<>();
            initializeParams.put("protocolVersion", "2025-06-18");
            initializeParams.put("capabilities", new LinkedHashMap<String, Object>());
            initializeParams.put("clientInfo", Map.of("name", "acp-fake-agent", "version", "0.0.0"));
            final Map<String, Object> initialized;
            try {
                initialized = bridge.request("initialize", initializeParams, timeout);
            } catch (IOException failure) {
                ledger.fail("bridgeMcpInitialize", describe("initialize", failure, bridge));
                return;
            }
            if (String.valueOf(initialized.get("protocolVersion")).isBlank()) {
                ledger.fail("bridgeMcpInitialize", "initialize_missing_protocol_version");
                return;
            }
            ledger.pass("bridgeMcpInitialize");
            bridge.notify("notifications/initialized", new LinkedHashMap<>());

            final var names = new java.util.HashSet<String>();
            final var cursors = new java.util.HashSet<String>();
            String cursor = null;
            for (int page = 0; page < 16; page++) {
                final var tools =
                        bridge.request("tools/list", cursor == null ? Map.of() : Map.of("cursor", cursor), timeout);
                for (var tool : listValue(tools.get("tools")))
                    names.add(String.valueOf(objectValue(tool).get("name")));
                cursor = tools.get("nextCursor") instanceof String value && !value.isBlank() ? value : null;
                if (cursor == null) break;
                if (!cursors.add(cursor) || page == 15) throw new IOException("Invalid tool pagination");
            }
            if (!names.contains("turboism.model_objects.apply")) {
                ledger.fail("toolsListHasApply", "apply_tool_missing");
                return;
            }
            ledger.pass("toolsListHasApply");
            if (scenario.nativeRender
                    && !names.containsAll(List.of("turboism.render.state", "turboism.render.capture"))) {
                ledger.fail("nativeRenderTypedImage", "render_tools_missing");
                return;
            }

            final Map<String, Object> historyBefore;
            try {
                historyBefore = snapshotOf(
                        structured(bridge.request("tools/call", toolCall("turboism.history.read", Map.of()), timeout)));
            } catch (IOException failure) {
                failRenameChain("history_read_before_failed");
                return;
            }
            final long positionBefore = number(historyBefore.get("position"), -1L);
            if (positionBefore < 0) {
                failRenameChain("history_position_unavailable");
                return;
            }
            ledger.data("historyPositionBefore", Long.toString(positionBefore));

            final Map<String, Object> overview = readOverview(bridge, timeout);
            if (overview == null) {
                failRenameChain("overview_read_failed");
                return;
            }
            final Map<String, Object> target = selectTarget(overview);
            if (target == null) {
                failRenameChain("no_model_object_found");
                return;
            }
            final String id = String.valueOf(target.get("id"));
            final String kind = String.valueOf(target.get("kind"));
            final String originalName = String.valueOf(target.get("name"));
            final String newName = scenario.newName();

            final Map<String, Object> rename;
            try {
                rename = structured(bridge.request(
                        "tools/call",
                        toolCall(
                                "turboism.model_objects.apply",
                                Map.of(
                                        "operations",
                                        List.of(Map.of(
                                                "operation", "rename",
                                                "kind", kind,
                                                "id", id,
                                                "name", newName)))),
                        timeout));
            } catch (IOException failure) {
                failRenameChain("rename_call_failed");
                return;
            }
            if (!applied(rename)) {
                failRenameChain(sanitize("rename_not_applied_" + Json.stringify(rename)));
                return;
            }
            ledger.pass("renameApplied");

            final Map<String, Object> renamedOverview = readOverview(bridge, timeout);
            if (renamedOverview == null || !objectNameEquals(renamedOverview, id, newName)) {
                ledger.fail("renameReadback", "renamed_name_not_visible");
                return;
            }
            ledger.pass("renameReadback");

            final Map<String, Object> historyAfterRename;
            try {
                historyAfterRename = snapshotOf(
                        structured(bridge.request("tools/call", toolCall("turboism.history.read", Map.of()), timeout)));
            } catch (IOException failure) {
                ledger.fail("undoRestored", "history_read_after_rename_failed");
                return;
            }
            final long positionAfterRename = number(historyAfterRename.get("position"), -1L);
            if (positionAfterRename != positionBefore + 1) {
                ledger.fail("undoRestored", "unexpected_history_position_after_rename");
                return;
            }
            final LinkedHashMap<String, Object> undoParams = new LinkedHashMap<>();
            undoParams.put("expectedGeneration", number(historyAfterRename.get("generation"), 0L));
            undoParams.put("expectedRevision", number(historyAfterRename.get("revision"), 0L));
            undoParams.put("steps", 1L);
            final Map<String, Object> undo;
            try {
                undo = structured(bridge.request("tools/call", toolCall("turboism.history.undo", undoParams), timeout));
            } catch (IOException failure) {
                ledger.fail("undoRestored", "undo_call_failed");
                return;
            }
            if (!Boolean.TRUE.equals(undo.get("ok"))) {
                ledger.fail("undoRestored", "undo_rejected");
                return;
            }

            final Map<String, Object> restoredOverview = readOverview(bridge, timeout);
            if (restoredOverview == null || !objectNameEquals(restoredOverview, id, originalName)) {
                ledger.fail("undoRestored", "original_name_not_restored");
                return;
            }
            ledger.pass("undoRestored");

            final Map<String, Object> historyAfterUndo;
            try {
                historyAfterUndo = snapshotOf(
                        structured(bridge.request("tools/call", toolCall("turboism.history.read", Map.of()), timeout)));
            } catch (IOException failure) {
                ledger.fail("historyPositionBalanced", "history_read_after_undo_failed");
                return;
            }
            if (number(historyAfterUndo.get("position"), -1L) != positionBefore) {
                ledger.fail("historyPositionBalanced", "history_position_not_balanced");
                return;
            }
            ledger.pass("historyPositionBalanced");

            if (scenario.nativeRender) {
                try {
                    final var capture = NativeRender.capture(bridge, timeout);
                    Files.write(scenario.resultFile.resolveSibling("agent-native-render.png"), capture.png());
                    Files.writeString(
                            scenario.resultFile.resolveSibling("agent-native-render.json"),
                            Json.stringify(capture.metadata()) + "\n");
                    ledger.data(
                            "nativeRenderSha256",
                            String.valueOf(capture.metadata().get("sha256")));
                    ledger.pass("nativeRenderTypedImage");
                    final String key = "validation-native-render";
                    sendUpdate(Map.of(
                            "sessionUpdate",
                            "tool_call",
                            "toolCallId",
                            key,
                            "title",
                            "turboism.render.capture",
                            "kind",
                            "read",
                            "status",
                            "in_progress"));
                    sendUpdate(Map.of(
                            "sessionUpdate",
                            "tool_call_update",
                            "toolCallId",
                            key,
                            "status",
                            "completed",
                            "rawOutput",
                            capture.rawOutput()));
                    ledger.data("nativeRenderAcpFormat", "RAW_OUTPUT_ONLY");
                    ledger.pass("nativeRenderAcpForwarded");
                } catch (IOException | IllegalArgumentException failure) {
                    ledger.fail(
                            "nativeRenderTypedImage",
                            "render_validation_" + failure.getClass().getSimpleName());
                    return;
                }
            }
            final Integer exit = bridge.closeAndWait(timeout);
            if (exit == null || exit != 0) {
                ledger.fail("bridgeClosed", "bridge_exit_" + (exit == null ? "timeout" : exit));
                return;
            }
            ledger.pass("bridgeClosed");
        }
    }

    private void sendUpdate(final Map<String, Object> update) throws IOException {
        sendLine(
                protocolOutput,
                Json.stringify(Map.of(
                        "jsonrpc",
                        "2.0",
                        "method",
                        "session/update",
                        "params",
                        Map.of("sessionId", "fake-session-1", "update", update))));
    }

    private void handleUiShowcasePrompt(final Object promptId, final Writer stdout) {
        try {
            sendUpdate(Map.of(
                    "sessionUpdate",
                    "config_option_update",
                    "configOptions",
                    showcaseConfigOptions("claude-sonnet-4-5")));
            sendUpdate(Map.of(
                    "sessionUpdate",
                    "plan",
                    "entries",
                    List.of(
                            Map.of("content", "读取当前模型与图层结构", "status", "completed"),
                            Map.of("content", "调整呼吸参数与头部曲面", "status", "in_progress", "activeForm", "正在调整呼吸参数与头部曲面"),
                            Map.of("content", "捕获视口预览并复核细节", "status", "pending"))));
            sendUpdate(Map.of(
                    "sessionUpdate",
                    "agent_thought_chunk",
                    "content",
                    Map.of("type", "text", "text", "先读取当前工程图层与参数范围，确认 ParamAngleX 与 ParamBreath 的关键帧分布。")));
            sendUpdate(Map.of(
                    "sessionUpdate", "tool_call",
                    "toolCallId", "showcase-tool-read",
                    "title", "turboism.parameters.read",
                    "kind", "read",
                    "status", "completed",
                    "rawInput", Map.of("limit", 24)));
            sendUpdate(Map.of(
                    "sessionUpdate",
                    "agent_thought_chunk",
                    "content",
                    Map.of("type", "text", "text", "参数范围正常，下面申请修改呼吸与角度参数并重命名目标部件。")));
            sendUpdate(Map.of(
                    "sessionUpdate", "tool_call",
                    "toolCallId", "showcase-tool-apply",
                    "title", "turboism.parameters.apply",
                    "kind", "edit",
                    "status", "in_progress",
                    "rawInput",
                            Map.of(
                                    "operations",
                                    List.of(
                                            Map.of("operation", "set_value", "id", "ParamAngleX", "value", 12.5),
                                            Map.of("operation", "set_value", "id", "ParamBreath", "value", 0.65)))));

            final LinkedHashMap<String, Object> permReq = new LinkedHashMap<>();
            permReq.put("jsonrpc", "2.0");
            permReq.put("id", 7001L);
            permReq.put("method", "session/request_permission");
            permReq.put(
                    "params",
                    Map.of(
                            "sessionId", "fake-session-1",
                            "toolCall",
                                    Map.of(
                                            "toolCallId", "showcase-tool-apply",
                                            "title", "turboism.parameters.apply",
                                            "kind", "edit",
                                            "rawInput",
                                                    Map.of(
                                                            "operations",
                                                            List.of(
                                                                    Map.of(
                                                                            "operation",
                                                                            "set_value",
                                                                            "id",
                                                                            "ParamAngleX",
                                                                            "value",
                                                                            12.5),
                                                                    Map.of(
                                                                            "operation",
                                                                            "set_value",
                                                                            "id",
                                                                            "ParamBreath",
                                                                            "value",
                                                                            0.65)))),
                            "options",
                                    List.of(
                                            Map.of(
                                                    "optionId",
                                                    "allow_once",
                                                    "name",
                                                    "Allow once",
                                                    "kind",
                                                    "allow_once"),
                                            Map.of(
                                                    "optionId",
                                                    "allow_always",
                                                    "name",
                                                    "Allow for session",
                                                    "kind",
                                                    "allow_always"),
                                            Map.of(
                                                    "optionId",
                                                    "reject_once",
                                                    "name",
                                                    "Reject",
                                                    "kind",
                                                    "reject_once"))));
            sendLine(stdout, Json.stringify(permReq));
            try {
                permissionDecision.get(25L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // Continue even if permission timed out so the host run never hangs.
            }

            sendUpdate(Map.of(
                    "sessionUpdate", "tool_call_update",
                    "toolCallId", "showcase-tool-apply",
                    "status", "completed",
                    "content",
                            List.of(Map.of(
                                    "content", Map.of("type", "text", "text", "Applied 2 parameter updates.")))));

            final String[] chunks = {
                "已完成当前模型的参数检查与调整：\n\n",
                "1. **头部角度与呼吸曲线**：已更新 `ParamAngleX` 与 `ParamBreath` 的默认采样点，过渡更平滑。\n",
                "2. **图层与网格核验**：检查了眼部、眉部与发丝部件的变形器层级，未发现越界顶点。\n",
                "3. **视口快照对比**：上方活动组内已分层折叠思考过程与工具调用，可随时展开查看详细输入输出。\n\n",
                "如需继续细化口型（`ParamMouthOpenY`）或物理摆动组，请直接告诉我。"
            };
            for (String chunk : chunks) {
                Thread.sleep(240L);
                sendUpdate(Map.of(
                        "sessionUpdate", "agent_message_chunk", "content", Map.of("type", "text", "text", chunk)));
            }
            sendUpdate(Map.of("sessionUpdate", "usage_update", "outputTokens", 96L));

            final LinkedHashMap<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0");
            response.put("id", promptId);
            response.put("result", Map.of("stopReason", "end_turn"));
            sendLine(stdout, Json.stringify(response));
        } catch (Exception failure) {
            System.err.println("acp-fake-agent showcase prompt failed: " + failure);
        }
    }

    private static List<Map<String, Object>> showcaseConfigOptions(final String currentModel) {
        final List<String[]> models = List.of(
                new String[] {"anthropic/claude-sonnet-4-5", "Claude Sonnet 4.5"},
                new String[] {"anthropic/claude-opus-4-6", "Claude Opus 4.6"},
                new String[] {"openai/gpt-5.4", "GPT-5.4"},
                new String[] {"openai/gpt-5.3-codex", "GPT-5.3 Codex"},
                new String[] {"mistral/codestral-2508", "Codestral 25.08"},
                new String[] {"mistral/codestral-latest", "Codestral (latest)"},
                new String[] {"mistral/deepseek-v4.1-flash-1017", "DeepSeek V4.1 Flash 1017"},
                new String[] {"mistral/devstral-2512", "Devstral 2"},
                new String[] {"google/gemini-3.1-pro", "Gemini 3.1 Pro"},
                new String[] {"google/gemini-3.0-flash", "Gemini 3.0 Flash"},
                new String[] {"deepseek/deepseek-r1", "DeepSeek R1"},
                new String[] {"qwen/qwen-3-coder", "Qwen 3 Coder"},
                new String[] {"zai/glm-5", "GLM-5"},
                new String[] {"moonshot/kimi-k2.5", "Kimi K2.5"});
        final List<Map<String, Object>> modelChoices = new ArrayList<>();
        for (String[] pair : models) {
            modelChoices.add(Map.of("value", pair[0], "name", pair[1], "description", pair[0]));
        }
        final String resolvedCurrent =
                "claude-sonnet-4-5".equals(currentModel) ? "anthropic/claude-sonnet-4-5" : currentModel;
        return List.of(
                Map.of(
                        "id", "model",
                        "name", "Model",
                        "category", "model",
                        "type", "select",
                        "currentValue", resolvedCurrent,
                        "options", modelChoices),
                Map.of(
                        "id", "effort",
                        "name", "Thinking Effort",
                        "category", "thought_level",
                        "type", "select",
                        "currentValue", "high",
                        "options",
                                List.of(
                                        Map.of("value", "low", "name", "Low"),
                                        Map.of("value", "medium", "name", "Medium"),
                                        Map.of("value", "high", "name", "High"))),
                Map.of(
                        "id", "permission",
                        "name", "Permissions",
                        "category", "permission",
                        "type", "select",
                        "currentValue", "ask",
                        "options",
                                List.of(
                                        Map.of("value", "ask", "name", "Ask permissions"),
                                        Map.of("value", "allow-session", "name", "Session trusted"))));
    }

    private void failRenameChain(final String reason) {
        ledger.fail("renameApplied", reason);
    }

    private String describe(final String step, final Exception failure, final BridgeClient bridge) {
        final String stderr = bridge == null ? "" : bridge.stderrText();
        final String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        return sanitize(step + "_" + message + (stderr.isBlank() ? "" : "_stderr_" + stderr));
    }

    private static String sanitize(final String text) {
        final String truncated = text.substring(0, Math.min(400, text.length()));
        return truncated.replaceAll("[\\s\"]+", "_");
    }

    private Map<String, Object> readOverview(final BridgeClient bridge, final long timeout) throws IOException {
        final Map<String, Object> response =
                bridge.request("resources/read", Map.of("uri", "turboism://active/model/overview"), timeout);
        final List<Object> contents = listValue(response.get("contents"));
        if (contents.size() != 1) return null;
        final Map<String, Object> content = objectValue(contents.get(0));
        if (!"application/json".equals(content.get("mimeType"))) return null;
        try {
            final Map<String, ?> parsed = Json.parseObject(String.valueOf(content.get("text")));
            final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
            parsed.forEach((key, value) -> copy.put(key, value));
            return copy;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private Map<String, Object> selectTarget(final Map<String, Object> overview) {
        for (Object item : listValue(overview.get("objects"))) {
            final Map<String, Object> object = objectValue(item);
            if (String.valueOf(object.get("id")).isBlank()) continue;
            if (scenario.objectKind != null && !scenario.objectKind.equals(object.get("kind"))) continue;
            return object;
        }
        return null;
    }

    private static boolean objectNameEquals(final Map<String, Object> overview, final String id, final String name) {
        for (Object item : listValue(overview.get("objects"))) {
            final Map<String, Object> object = objectValue(item);
            if (id.equals(String.valueOf(object.get("id")))) {
                return name.equals(String.valueOf(object.get("name")));
            }
        }
        return false;
    }

    private static boolean containsTool(final Map<String, Object> tools, final String name) {
        for (Object item : listValue(tools.get("tools"))) {
            if (name.equals(objectValue(item).get("name"))) return true;
        }
        return false;
    }

    private static Map<String, Object> toolCall(final String name, final Map<String, Object> arguments) {
        final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        params.put("name", name);
        params.put("arguments", arguments);
        return params;
    }

    private static Map<String, Object> structured(final Map<String, Object> toolResponse) {
        final Object structured = toolResponse.get("structuredContent");
        if (structured instanceof Map<?, ?> map) {
            final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, value) -> copy.put(String.valueOf(key), value));
            return copy;
        }
        final List<Object> contents = listValue(toolResponse.get("content"));
        if (contents.size() == 1) {
            final Map<String, Object> block = objectValue(contents.get(0));
            try {
                final Map<String, ?> parsed = Json.parseObject(String.valueOf(block.get("text")));
                final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
                parsed.forEach((key, value) -> copy.put(key, value));
                return copy;
            } catch (IllegalArgumentException malformed) {
                return new LinkedHashMap<>();
            }
        }
        return new LinkedHashMap<>();
    }

    /**
     * Whether the batch-apply envelope reports one applied rename: the batch-level {@code ok}
     * flag plus the single operation's {@code outcome} nested under {@code results[0].result}.
     */
    private static boolean applied(final Map<String, Object> rename) {
        if (!Boolean.TRUE.equals(rename.get("ok"))) return false;
        final List<Object> results = listValue(rename.get("results"));
        if (results.isEmpty()) return false;
        final Map<String, Object> first =
                objectValue(objectValue(results.get(0)).get("result"));
        return "APPLIED".equals(first.get("outcome"));
    }

    /** Unwraps the {@code snapshot} member the history domain nests inside its tool envelope. */
    private static Map<String, Object> snapshotOf(final Map<String, Object> structured) {
        final Object snapshot = structured.get("snapshot");
        return snapshot instanceof Map<?, ?> map ? objectValue(snapshot) : structured;
    }

    private static long number(final Object value, final long fallback) {
        return value instanceof Number number ? number.longValue() : fallback;
    }

    private static List<Object> listValue(final Object value) {
        return value instanceof List<?> list ? new ArrayList<>(list) : List.of();
    }

    private static Map<String, Object> objectValue(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, nested) -> copy.put(String.valueOf(key), nested));
            return copy;
        }
        return new LinkedHashMap<>();
    }

    private static List<String> stringList(final Object value) {
        final ArrayList<String> list = new ArrayList<>();
        for (Object item : listValue(value)) list.add(String.valueOf(item));
        return list;
    }

    private void sendLine(final Writer stdout, final String line) throws IOException {
        synchronized (stdout) {
            stdout.write(line);
            stdout.write('\n');
            stdout.flush();
        }
    }
}
