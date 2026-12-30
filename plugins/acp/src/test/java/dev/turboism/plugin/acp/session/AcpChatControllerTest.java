package dev.turboism.plugin.acp.session;

import static dev.turboism.plugin.acp.session.AcpChatControllerTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.protocol.AcpTransport;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentProtocol;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.plugin.FakePluginPaths;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

final class AcpChatControllerTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void sidebarFiltersForeignSessionsUsingHarnessScopedOwnership() throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        final AgentLaunchSpec spec = new AgentLaunchSpec(List.of("our-harness"), temporaryDirectory);
        new LocalSessionIndex(temporaryDirectory.resolve("state/dev.turboism.plugin.acp"), "custom", spec)
                .remember("ours", "Local");
        try (AcpClient source = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "launchSpec", spec);
            set(controller, "activeHarnessId", "custom");
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "ours",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, true, false, false, false, true, false)));
            controller.refreshSessions();
            final var request = transport.request();
            transport.serverStdout.write((dev.turboism.sdk.json.Json.stringify(Map.of(
                                    "jsonrpc",
                                    "2.0",
                                    "id",
                                    request.get("id"),
                                    "result",
                                    Map.of(
                                            "sessions",
                                            List.of(
                                                    Map.of("sessionId", "foreign", "title", "CLI session"),
                                                    Map.of("sessionId", "ours", "title", "Our session")))))
                            + "\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            transport.serverStdout.flush();
            awaitSerial(controller);
            flushUi();
            assertEquals(
                    List.of("ours"),
                    fixture.view.listedSessions.get().stream()
                            .map(AcpSessionSummary::sessionId)
                            .toList());
            assertEquals("Our session", fixture.view.listedSessions.get().get(0).title());
        }
    }

    @Test
    void changingCustomHarnessClearsPreviousSessionBinding() {
        final Fixture fixture = new Fixture();
        final AcpPluginSettings settings = new AcpPluginSettings(fixture.config, fixture.logger);
        assertTrue(settings.writeUserSettings("custom", "/first/agent", ""));
        settings.writeSessionId("first-session");
        assertTrue(settings.writeUserSettings("custom", "/second/agent", ""));
        assertEquals(null, settings.sessionId());
    }

    @Test
    void customCommandPersistsBeforeLaunchFails() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpChatController controller = fixture.controller()) {
            controller.connect("custom", temporaryExecutable().toString(), "");
            fixture.view.awaitFailure("status.executable-start-failed");
        }

        assertEquals("custom", fixture.config.value("agentId"));
        assertEquals(temporaryExecutable().toString(), fixture.config.value("customCommand"));
        assertTrue(fixture.logger.hasErrors());
    }

    @Test
    void failedSettingsPersistencePreventsConnectAndReportsFailure() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.failWrites = true;
        try (AcpChatController controller = fixture.controller()) {
            controller.connect("custom", "agent-exe", "instructions");
            fixture.view.awaitFailure("status.settings-save-failed");
        }

        assertTrue(fixture.config.values.isEmpty());
        assertTrue(fixture.logger.warnings.stream().anyMatch(message -> message.contains("could not be persisted")));
    }

    @Test
    void renamePinAndExportSessionMarkdownRunSeriallyAndRespectPromptingGuard() throws Exception {
        final Fixture fixture = new Fixture();
        final Path stateDir = temporaryDirectory.resolve("state/dev.turboism.plugin.acp");
        final ConversationHistory history = new ConversationHistory(stateDir, failure -> {
            throw new AssertionError(failure);
        });
        history.useAgent("codex", "Codex");
        final var durable = new AcpClient.AcpCapabilities(true, true, false, false, false, false, false);
        history.bind(new AcpSession("native-1", List.of(), durable), false, "hero.cmo3");
        final String firstId = history.id();
        history.append(
                List.of(
                        ConversationHistory.Message.text(ConversationHistory.USER, "Codex", "Hello"),
                        ConversationHistory.Message.text(ConversationHistory.ASSISTANT, "Codex", "Hi there!")),
                true);
        history.select(null);
        history.bind(new AcpSession("native-2", List.of(), durable), false, "second.cmo3");
        final String secondId = history.id();

        try (AcpChatController controller = fixture.controller()) {
            set(controller, "history", history);

            controller.renameSession(firstId, "  Custom Title  ");
            controller.setSessionPinned(firstId, true);
            awaitSerial(controller);
            flushUi();

            final List<AcpSessionSummary> listed = fixture.view.listedSessions.get();
            assertEquals(
                    List.of(firstId, secondId),
                    listed.stream().map(AcpSessionSummary::sessionId).toList());
            assertEquals("Custom Title", listed.get(0).title());
            assertTrue(listed.get(0).pinned());

            // Export non-active first session without switching selection.
            final var exportedRef = new java.util.concurrent.atomic.AtomicReference<
                    dev.turboism.plugin.acp.support.AcpMarkdownExporter.ExportedMarkdown>();
            controller.exportSessionMarkdown(firstId, exportedRef::set);
            awaitSerial(controller);
            flushUi();
            assertTrue(exportedRef.get() != null);
            assertEquals("Custom-Title.md", exportedRef.get().suggestedFileName());
            assertTrue(exportedRef.get().markdown().contains("# Custom Title"));
            assertTrue(exportedRef.get().markdown().contains("Hi there!"));
            assertEquals(secondId, history.id(), "exporting must not change active session");

            // Empty session exports null.
            final var emptyRef = new java.util.concurrent.atomic.AtomicReference<
                    dev.turboism.plugin.acp.support.AcpMarkdownExporter.ExportedMarkdown>(exportedRef.get());
            controller.exportSessionMarkdown(secondId, emptyRef::set);
            awaitSerial(controller);
            flushUi();
            assertEquals(null, emptyRef.get());

            // While prompting, rename and pin are ignored.
            set(controller, "prompting", true);
            controller.renameSession(firstId, "Blocked");
            controller.setSessionPinned(firstId, false);
            awaitSerial(controller);
            assertEquals("Custom Title", history.summary(firstId).title());
            assertTrue(history.summary(firstId).pinned());
        }
    }

    @ParameterizedTest(name = "settings write failure on {0} ({1}) restores previous values")
    @CsvSource({
        "initialPrompt, fail_only",
        "agentId, mutate_then_fail",
        "customCommand, mutate_then_fail",
        "initialPrompt, mutate_then_fail",
        "acpSessionId, mutate_then_fail"
    })
    void settingsWriteFailureRestoresPreviousValues(String failedKey, String mode) throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("agentId", "codex");
        fixture.config.values.put("customCommand", "/old/agent");
        fixture.config.values.put("initialPrompt", "old instructions");
        if ("fail_only".equals(mode)) {
            fixture.config.failKey = failedKey;
        } else {
            fixture.config.mutateThenFailKey = failedKey;
        }
        try (AcpChatController controller = fixture.controller()) {
            controller.connect("custom", "/new/agent", "new instructions");
            fixture.view.awaitFailure("status.settings-save-failed");
            // The failure notification precedes pending-settings cleanup. Let the operation
            // finish before close() can flush that still-pending, one-shot-failed write.
            awaitSerial(controller);
            awaitConfigValue(fixture, "agentId", "codex");
            awaitConfigValue(fixture, "customCommand", "/old/agent");
            awaitConfigValue(fixture, "initialPrompt", "old instructions");
        }

        assertEquals("codex", fixture.config.value("agentId"));
        assertEquals("/old/agent", fixture.config.value("customCommand"));
        assertEquals("old instructions", fixture.config.value("initialPrompt"));
    }

    @Test
    void invalidInitialPromptDoesNotPartiallyPersistOtherSettings() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpChatController controller = fixture.controller()) {
            controller.connect("custom", "/tmp/agent", "invalid\0instructions");
            fixture.view.awaitFailure("status.settings-invalid");
        }

        assertTrue(fixture.config.values.isEmpty());
        assertTrue(fixture.logger.warnings.stream().anyMatch(message -> message.contains("settings were invalid")));
    }

    @Test
    void oversizedPromptIsRejectedBeforeAcpDispatch() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpChatController controller = fixture.controller()) {
            set(controller, "client", inactiveClient());
            set(controller, "session", configuredSession("sess-1"));

            controller.sendPrompt("x".repeat(AcpChatController.MAX_PROMPT_CHARS));
            fixture.view.awaitFailure("status.prompt-failed");

            assertTrue(fixture.logger.warnings.stream().anyMatch(message -> message.contains("ACP text limit")));
            assertTrue(fixture.view.userMessages.isEmpty());
            assertFalse(booleanField(controller, "prompting"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "blank", "stale", "previous"})
    void emptyEndTurnIsReportedInsteadOfSilentlyCompleting(final String output) throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            set(controller, "client", source);
            set(controller, "session", configuredSession("sess-1"));
            if (output.equals("previous")) controller.agentText(source, "sess-1", "Earlier reply");
            controller.sendPrompt("当前你能做什么");
            fixture.view.awaitPrompting();
            final Map<String, Object> request = transport.request();
            if (output.equals("blank") || output.equals("stale")) {
                writeAgentMessage(
                        transport,
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "method",
                                "session/update",
                                "params",
                                Map.of(
                                        "sessionId",
                                        output.equals("stale") ? "other-session" : "sess-1",
                                        "update",
                                        Map.of(
                                                "sessionUpdate",
                                                "agent_message_chunk",
                                                "content",
                                                Map.of(
                                                        "type",
                                                        "text",
                                                        "text",
                                                        output.equals("blank") ? " \n" : "Wrong session")))));
            }
            writeAgentMessage(
                    transport,
                    Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", Map.of("stopReason", "end_turn")));
            fixture.view.awaitFailure("status.prompt-empty-response");
            assertFalse(fixture.view.timeline.contains("complete:end_turn"));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "text,end_turn",
        "thought,end_turn",
        "tool,end_turn",
        "none,cancelled",
        "none,max_tokens",
        "none,refusal"
    })
    void outputAndOtherStopReasonsKeepTheirNormalCompletion(final String output, final String stopReason)
            throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            set(controller, "client", source);
            set(controller, "session", configuredSession("sess-1"));
            controller.sendPrompt("work");
            fixture.view.awaitPrompting();
            final Map<String, Object> request = transport.request();
            if (!output.equals("none")) {
                final Map<String, Object> update = output.equals("tool")
                        ? Map.of(
                                "sessionUpdate",
                                "tool_call",
                                "toolCallId",
                                "call-1",
                                "title",
                                "Inspect",
                                "kind",
                                "read",
                                "status",
                                "completed")
                        : Map.of(
                                "sessionUpdate",
                                output.equals("text") ? "agent_message_chunk" : "agent_thought_chunk",
                                "content",
                                Map.of("type", "text", "text", "Real output"));
                writeAgentMessage(
                        transport,
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "method",
                                "session/update",
                                "params",
                                Map.of("sessionId", "sess-1", "update", update)));
            }
            writeAgentMessage(
                    transport,
                    Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", Map.of("stopReason", stopReason)));
            fixture.view.awaitTimeline("complete:" + stopReason);
            assertTrue(fixture.view.failures.isEmpty());
        }
    }

    private static void writeAgentMessage(final CapturingTransport transport, final Map<String, Object> message)
            throws Exception {
        transport.serverStdout.write((dev.turboism.sdk.json.Json.stringify(message) + "\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        transport.serverStdout.flush();
    }

    @Test
    void changingHarnessAutomaticallySharesOnlyMissingConversationRecords() throws Exception {
        final Fixture fixture = new Fixture();
        final var first = new CapturingTransport();
        final var second = new CapturingTransport();
        final var back = new CapturingTransport();
        final var launches = new java.util.ArrayDeque<>(List.of(first, second, back));
        final String command = temporaryExecutable().toString();
        try (AcpChatController controller = fixture.controller((configuration, listener) -> {
            final var connected = new AcpClient(launches.remove(), listener);
            try {
                setCapabilities(
                        connected, new AcpClient.AcpCapabilities(true, false, false, false, false, true, false));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
            return connected;
        })) {
            controller.connect("custom", command, "");
            respond(first, 0, Map.of("sessionId", "native-a"));
            awaitSerial(controller);
            controller.sendPrompt("Original request");
            first.requestAt(1);
            writeAgentMessage(
                    first,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "method",
                            "session/update",
                            "params",
                            Map.of(
                                    "sessionId",
                                    "native-a",
                                    "update",
                                    Map.of(
                                            "sessionUpdate",
                                            "agent_message_chunk",
                                            "content",
                                            Map.of("type", "text", "text", "Answer A")))));
            respond(first, 1, Map.of("stopReason", "end_turn"));
            fixture.view.awaitTimeline("complete:end_turn");
            awaitSerial(controller);
            flushUi();
            final String conversation = fixture.view.listedSessions.get().get(0).sessionId();
            controller.connect("custom", command + " --second", "");
            respond(second, 0, Map.of("sessionId", "native-b"));
            awaitSerial(controller);
            controller.sendPrompt("New request");
            final String prompt = promptText(second.requestAt(1));
            assertTrue(prompt.contains("Original request"));
            assertTrue(prompt.contains("Answer A"));
            assertEquals("New request", AcpChatController.stripPromptPrefix(prompt));
            respond(second, 1, Map.of("stopReason", "max_tokens"));
            fixture.view.awaitTimeline("complete:max_tokens");

            controller.connect("custom", command, "");
            final var restore = back.requestAt(0);
            assertEquals("session/load", restore.get("method"));
            assertEquals("native-a", object(restore.get("params")).get("sessionId"));
            respond(back, 0, Map.of("configOptions", List.of()));
            awaitSerial(controller);
            controller.sendPrompt("Continue");
            final String delta = promptText(back.requestAt(1));
            assertTrue(delta.contains("Live2D Cubism"));
            assertTrue(delta.contains("New request"));
            assertEquals(
                    1,
                    delta.split("Original request", -1).length - 1,
                    "only the conversation title may repeat the first request: " + delta);
            assertEquals("Continue", AcpChatController.stripPromptPrefix(delta));
            respond(back, 1, Map.of("stopReason", "cancelled"));
            fixture.view.awaitTimeline("complete:cancelled");
            awaitSerial(controller);
            final var reopened = new ConversationHistory(
                    temporaryDirectory.resolve("state/dev.turboism.plugin.acp"),
                    org.junit.jupiter.api.Assertions::fail);
            assertEquals(conversation, reopened.id());
            assertEquals(1, reopened.sessions().size());
            assertEquals(
                    List.of("Original request", "Answer A", "New request", "Continue"),
                    reopened.messages().stream()
                            .map(ConversationHistory.Message::text)
                            .toList());
            controller.newSession();
            respond(back, 2, Map.of("sessionId", "native-new"));
            awaitSerial(controller);
            flushUi();
            assertEquals(2, fixture.view.listedSessions.get().size());
            controller.sendPrompt("Separate question");
            final String fresh = promptText(back.requestAt(3));
            assertFalse(fresh.contains("Original request"));
            assertFalse(fresh.contains("New request"));
            fixture.view.timeline.clear();
            respond(back, 3, Map.of("stopReason", "max_tokens"));
            fixture.view.awaitTimeline("complete:max_tokens");
            awaitSerial(controller);
            flushUi();
            fixture.view.userMessages.clear();
            controller.selectSession(conversation);
            final var pending = back.requestAt(4);
            assertEquals("session/load", pending.get("method"));
            flushUi();
            assertEquals(List.of("Original request", "New request", "Continue"), fixture.view.userMessages);
            fixture.view.userMessages.clear();
            writeAgentMessage(
                    back,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            pending.get("id"),
                            "error",
                            Map.of("code", AcpClient.AUTH_REQUIRED_CODE, "message", "Sign in")));
            awaitSerial(controller);
            flushUi();
            assertEquals("native-new", session(controller).sessionId());
            assertEquals(List.of("Separate question"), fixture.view.userMessages);
            controller.disconnect();
            awaitSerial(controller);
            fixture.view.userMessages.clear();
            controller.selectSession(conversation);
            awaitSerial(controller);
            flushUi();
            assertEquals(List.of("Original request", "New request", "Continue"), fixture.view.userMessages);
        }
    }

    private static String promptText(Map<String, Object> request) {
        return (String)
                object(list(object(request.get("params")).get("prompt")).get(0)).get("text");
    }

    @Test
    void harnessSwitchAnnouncesTheHandoffAndDeliversItOnce() throws Exception {
        final Fixture fixture = new Fixture();
        final var first = new CapturingTransport();
        final var second = new CapturingTransport();
        final var launches = new java.util.ArrayDeque<>(List.of(first, second));
        final String firstCommand = temporaryExecutable("fx-first").toString();
        final String secondCommand = temporaryExecutable("fx-second").toString();
        try (AcpChatController controller = fixture.controller((configuration, listener) -> {
            final var connected = new AcpClient(launches.remove(), listener);
            try {
                setCapabilities(
                        connected, new AcpClient.AcpCapabilities(true, false, false, false, false, true, false));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
            return connected;
        })) {
            controller.connect("custom", firstCommand, "");
            respond(first, 0, Map.of("sessionId", "native-a"));
            awaitSerial(controller);
            controller.sendPrompt("Original request");
            first.requestAt(1);
            writeAgentMessage(
                    first,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "method",
                            "session/update",
                            "params",
                            Map.of(
                                    "sessionId",
                                    "native-a",
                                    "update",
                                    Map.of(
                                            "sessionUpdate",
                                            "agent_message_chunk",
                                            "content",
                                            Map.of("type", "text", "text", "Answer A")))));
            respond(first, 1, Map.of("stopReason", "end_turn"));
            fixture.view.awaitTimeline("complete:end_turn");
            awaitSerial(controller);
            flushUi();

            fixture.view.switchMarkers.clear();
            controller.connect("custom", secondCommand, "");
            respond(second, 0, Map.of("sessionId", "native-b"));
            awaitSerial(controller);
            flushUi();
            assertEquals(
                    List.of("fx-first -> fx-second"),
                    fixture.view.switchMarkers,
                    "the transcript records where the harness changed");

            controller.sendPrompt("New request");
            assertTrue(promptText(second.requestAt(1)).contains("Original request"));
            fixture.view.failures.clear();
            writeAgentMessage(
                    second,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            second.requestAt(1).get("id"),
                            "error",
                            Map.of("code", -32000, "message", "harness failed")));
            fixture.view.awaitFailure("status.prompt-failed");
            awaitSerial(controller);
            flushUi();

            controller.sendPrompt("Retry");
            final String retry = promptText(second.requestAt(2));
            assertFalse(retry.contains("Original request"), "the handoff must not repeat after a failed turn");
            assertEquals("Retry", AcpChatController.stripPromptPrefix(retry));
        }
    }

    private static void respond(CapturingTransport transport, int index, Map<String, Object> result) throws Exception {
        writeAgentMessage(
                transport,
                Map.of("jsonrpc", "2.0", "id", transport.requestAt(index).get("id"), "result", result));
    }

    @Test
    void changingAgentClearsThePreviousDurableSession() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("acpSessionId", "agent-a-session");
        fixture.config.values.put("agentId", "claude");
        try (AcpChatController controller = fixture.controller()) {
            controller.saveSettings("codex", null, "");
            awaitSerial(controller);

            assertEquals("", fixture.config.value("acpSessionId"));
            assertEquals("codex", fixture.config.value("agentId"));
        }
    }

    @Test
    void activatingAnEphemeralSessionDoesNotPersistItsOpaqueId() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("acpSessionId", "saved-session");
        try (AcpChatController controller = fixture.controller()) {
            final java.lang.reflect.Method method =
                    controller.getClass().getDeclaredMethod("activateSession", AcpSession.class);
            method.setAccessible(true);
            method.invoke(controller, new AcpSession("ephemeral-session", List.of(), AcpClient.AcpCapabilities.NONE));

            assertEquals("", fixture.config.value("acpSessionId"));
            assertEquals("ephemeral-session", session(controller).sessionId());
        }
    }

    @Test
    void advertisedCommandsKeepTheirLeadingSlashAndPreserveInitialInstructions() throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        final var received = new java.util.concurrent.CompletableFuture<List<String>>();
        try (AcpClient client = new AcpClient(transport, new AcpListener() {
                    @Override
                    public void availableCommands(AcpClient source, String sessionId, List<String> commands) {
                        received.complete(commands);
                    }
                });
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", client);
            set(controller, "session", configuredSession("sess-1"));
            writeAgentMessage(
                    transport,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "method",
                            "session/update",
                            "params",
                            Map.of(
                                    "sessionId",
                                    "sess-1",
                                    "update",
                                    Map.of(
                                            "sessionUpdate",
                                            "available_commands_update",
                                            "availableCommands",
                                            List.of(Map.of("name", "review"), Map.of("name", "/review"))))));
            assertEquals(List.of("/review"), received.get(2, java.util.concurrent.TimeUnit.SECONDS));
            controller.sendPrompt("/review changes");
            final var request = transport.request();
            assertEquals("/review changes", promptText(request));
            writeAgentMessage(
                    transport,
                    Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", Map.of("stopReason", "end_turn")));
            fixture.view.awaitTimeline("complete:end_turn");
            controller.sendPrompt("/reviewer");
            final String nonCommandPrompt = promptText(transport.requestAt(1));
            assertTrue(nonCommandPrompt.startsWith("/reviewer"));
            assertTrue(nonCommandPrompt.contains(AcpChatController.SYSTEM_BOUNDARY));
        }
    }

    @Test
    void availableCommandsUpdateForwardsStructuredDescriptorsToView() throws Exception {
        final Fixture fixture = new Fixture();
        final var delivered = new java.util.concurrent.CompletableFuture<
                List<dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor>>();
        final AcpChatController.View descriptorView = new AcpChatController.View() {
            @Override
            public void showConnecting(String agentLabel) {}

            @Override
            public void showConnected(
                    AcpClient.AcpAgentInfo agentInfo,
                    List<AcpConfigOption> options,
                    boolean durableSessionsAvailable,
                    AcpClient.McpAttachment mcpAttachment) {}

            @Override
            public void showAuthRequired(List<dev.turboism.plugin.acp.support.AcpAuthMethod> methods) {}

            @Override
            public void showConfigOptions(List<AcpConfigOption> options) {}

            @Override
            public void showCommandDescriptors(
                    List<dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor> commands,
                    boolean nativeCodex) {
                delivered.complete(commands);
            }

            @Override
            public void showSessions(
                    List<AcpSessionSummary> sessions, String activeSessionId, boolean durableSessionsAvailable) {}

            @Override
            public void clearTranscript() {}

            @Override
            public void showPrompting() {}

            @Override
            public void showPromptComplete(String stopReason) {}

            @Override
            public void showFailure(String localizationKey) {}

            @Override
            public void showSessionFailure(String localizationKey) {}

            @Override
            public void showSettingsSaved() {}

            @Override
            public void appendUser(String text) {}

            @Override
            public void appendAgent(String text) {}

            @Override
            public void appendTool(String toolCallId, String title, String kind, String status) {}

            @Override
            public void updateTool(String toolCallId, String status, String content) {}

            @Override
            public AcpListener.PermissionDecision requestPermission(AcpListener.PermissionRequest request) {
                return AcpListener.PermissionDecision.CANCELLED;
            }
        };
        final CapturingTransport transport = new CapturingTransport();
        try (AcpPluginSettings settings = new AcpPluginSettings(fixture.config, fixture.logger);
                AcpChatController controller = new AcpChatController(
                        fixture.context(), settings, descriptorView, AcpClient::start, Duration.ofSeconds(5));
                AcpClient client = new AcpClient(transport, controller)) {
            set(controller, "client", client);
            set(controller, "session", configuredSession("sess-1"));
            writeAgentMessage(
                    transport,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "method",
                            "session/update",
                            "params",
                            Map.of(
                                    "sessionId",
                                    "sess-1",
                                    "update",
                                    Map.of(
                                            "sessionUpdate",
                                            "available_commands_update",
                                            "availableCommands",
                                            List.of(Map.of(
                                                    "name",
                                                    "review",
                                                    "description",
                                                    "Review staged changes",
                                                    "input",
                                                    Map.of("hint", "<target>")))))));
            assertEquals(
                    List.of(
                            new dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor(
                                    "/once", "Run a one-off instruction without conversation history", "<prompt>"),
                            new dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor(
                                    "/review", "Review staged changes", "<target>")),
                    delivered.get(2, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void userInitialPromptAndReferencesAppearOnlyOnTheFirstTurn() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("initialPrompt", "Prefer concise Cubism edits.");
        final CapturingTransport transport = new CapturingTransport();
        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", client);
            set(controller, "session", configuredSession("sess-1"));

            controller.sendPrompt("rename the object");
            fixture.view.awaitPrompting();

            final Map<String, Object> request = transport.request();
            final Map<String, Object> params = object(request.get("params"));
            final Map<String, Object> prompt = object(list(params.get("prompt")).get(0));
            final String text = (String) prompt.get("text");
            assertTrue(text.startsWith("rename the object"));
            assertTrue(text.contains(AcpChatController.SYSTEM_BOUNDARY));
            assertTrue(text.indexOf("Prefer concise Cubism edits.") > text.indexOf(AcpChatController.SYSTEM_BOUNDARY));
            assertTrue(text.contains("turboism://guides/modeling-reference"));
            assertTrue(text.contains("turboism://guides/plugin-development"));
            assertTrue(text.contains("https://turboism.dev/docs/en/build-a-plugin/overview"));
            assertTrue(text.contains("https://turboism.dev/docs/en/reference/sdk-api"));
            assertTrue(text.contains("turboism-sdk"));
            assertTrue(text.contains("Python plugins"));
            assertTrue(text.contains("https://turboism.dev/plugins/submit"));
            assertFalse(text.contains("Head_XY_Rot"));
            assertFalse(text.contains("local_fold"));
            assertEquals("rename the object", AcpChatController.stripPromptPrefix(text));

            writeAgentMessage(
                    transport,
                    Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", Map.of("stopReason", "max_tokens")));
            fixture.view.awaitTimeline("complete:max_tokens");

            controller.sendPrompt("如何评价");
            final Map<String, Object> followUpRequest = transport.requestAt(1);
            final String followUp = promptText(followUpRequest);
            assertTrue(followUp.contains("Live2D Cubism"));
            assertTrue(followUp.contains("Turboism MCP"));
            assertTrue(followUp.contains("modeling preferences"));
            assertFalse(followUp.contains("Prefer concise Cubism edits."));
            assertFalse(followUp.contains("turboism://guides/modeling-reference"));
            assertFalse(followUp.contains("turboism://guides/plugin-development"));
            assertEquals("如何评价", AcpChatController.stripPromptPrefix(followUp));

            writeAgentMessage(
                    transport,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            followUpRequest.get("id"),
                            "result",
                            Map.of("stopReason", "cancelled")));
            fixture.view.awaitTimeline("complete:cancelled");
            controller.setTargetSdk(AcpTargetSdk.SDK_5_0);
            controller.sendPrompt("Check compatibility");

            final Map<String, Object> sdkUpdate = object(transport.requestAt(2).get("params"));
            final String sdkText =
                    (String) object(list(sdkUpdate.get("prompt")).get(0)).get("text");
            assertTrue(sdkText.contains("Target Cubism SDK constraint (SDK 5.0)"));
            assertFalse(sdkText.contains("turboism://guides/modeling-reference"));
            assertEquals("Check compatibility", AcpChatController.stripPromptPrefix(sdkText));
        }
    }

    @Test
    void targetSdkBidirectionallySyncsWithLiveCubismModelAndUpdatesPrompts() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("settings.properties:targetSdk", "sdk_5_0");
        final var editorVersion = new java.util.concurrent.atomic.AtomicReference<>(
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_2);
        final var activePresent = new java.util.concurrent.atomic.AtomicBoolean(true);
        final var modelAccessAvailable = new java.util.concurrent.atomic.AtomicBoolean(true);
        final var rejectWrite = new java.util.concurrent.atomic.AtomicBoolean(false);
        final var supportedVersionReads = new java.util.concurrent.atomic.AtomicInteger();
        final var scheduledTasks = new java.util.concurrent.atomic.AtomicInteger();
        final var supported = List.of(
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_3_3,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_2,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_0,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.LATEST_NO_SDK);
        final dev.turboism.sdk.cubism.model.CubismModel fakeModel =
                (dev.turboism.sdk.cubism.model.CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.model.CubismModel.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModel.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "targetVersion" -> Optional.ofNullable(editorVersion.get());
                            case "supportedTargetVersions" -> {
                                supportedVersionReads.incrementAndGet();
                                yield supported;
                            }
                            case "setTargetVersion" -> {
                                if (rejectWrite.get()) {
                                    throw new IllegalArgumentException("unsupported in test");
                                }
                                editorVersion.set((dev.turboism.sdk.cubism.model.ModelTargetVersion) args[0]);
                                yield null;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
        fixture.modelAccess = new dev.turboism.sdk.cubism.model.CubismModelAccess() {
            @Override
            public boolean isAvailable() {
                return modelAccessAvailable.get();
            }

            @Override
            public dev.turboism.sdk.cubism.model.CubismModel active() {
                if (!activePresent.get()) throw new IllegalStateException("no Cubism model is active");
                return fakeModel;
            }
        };
        fixture.taskScheduler = (dev.turboism.sdk.task.PluginTaskScheduler) java.lang.reflect.Proxy.newProxyInstance(
                dev.turboism.sdk.task.PluginTaskScheduler.class.getClassLoader(),
                new Class<?>[] {dev.turboism.sdk.task.PluginTaskScheduler.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "scheduleWithFixedDelay" -> {
                        scheduledTasks.incrementAndGet();
                        throw new AssertionError("target SDK sync must not schedule periodic tasks");
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final CapturingTransport transport = new CapturingTransport();
        final AcpChatController closedController;
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            closedController = controller;
            set(controller, "client", source);
            set(controller, "session", configuredSession("sess-sdk"));

            controller.syncTargetSdkFromEditor();
            flushUi();

            assertEquals(0, scheduledTasks.get());
            assertEquals(1, supportedVersionReads.get());
            assertEquals(AcpTargetSdk.SDK_4_2, controller.targetSdk());
            assertEquals(AcpTargetSdk.SDK_4_2, fixture.view.lastTargetSdk.get());
            assertEquals(
                    List.of(
                            AcpTargetSdk.LATEST_NO_SDK,
                            AcpTargetSdk.SDK_5_0,
                            AcpTargetSdk.SDK_4_2,
                            AcpTargetSdk.SDK_3_3),
                    fixture.view.lastTargetSdkChoices.get());
            assertEquals(
                    dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_2,
                    editorVersion.get(),
                    "initial sync must adopt the open Editor model instead of overwriting it");

            controller.setTargetSdk(AcpTargetSdk.SDK_5_0);
            flushUi();
            assertEquals(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_0, editorVersion.get());
            assertEquals(AcpTargetSdk.SDK_5_0, fixture.view.lastTargetSdk.get());
            assertEquals(1, supportedVersionReads.get(), "supportedTargetVersions must stay cached across writes");

            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.LATEST_NO_SDK);
            controller.sendPrompt("Inspect art paths");
            final Map<String, Object> promptReq = transport.requestAt(0);
            flushUi();
            assertTrue(promptText(promptReq).contains("Target Cubism SDK constraint (Latest (No SDK))"));
            assertEquals(AcpTargetSdk.LATEST_NO_SDK, controller.targetSdk());
            assertEquals(AcpTargetSdk.LATEST_NO_SDK, fixture.view.lastTargetSdk.get());
            assertEquals(1, supportedVersionReads.get(), "prompt refresh must reuse cached supportedTargetVersions");

            rejectWrite.set(true);
            controller.setTargetSdk(AcpTargetSdk.SDK_3_3);
            flushUi();
            assertEquals(
                    AcpTargetSdk.LATEST_NO_SDK,
                    fixture.view.lastTargetSdk.get(),
                    "rejected Editor write must revert the ACP UI back to the real Editor SDK");
            assertEquals(1, supportedVersionReads.get());

            activePresent.set(false);
            controller.syncTargetSdkFromEditor();
            flushUi();
            assertEquals(List.of(AcpTargetSdk.values()), fixture.view.lastTargetSdkChoices.get());

            activePresent.set(true);
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_3_3);
            controller.syncTargetSdkFromEditor();
            flushUi();
            assertEquals(AcpTargetSdk.SDK_3_3, controller.targetSdk());
            assertEquals(AcpTargetSdk.SDK_3_3, fixture.view.lastTargetSdk.get());
            assertEquals(1, supportedVersionReads.get(), "supportedTargetVersions must stay cached while available");

            modelAccessAvailable.set(false);
            controller.syncTargetSdkFromEditor();
            flushUi();
            assertEquals(List.of(AcpTargetSdk.values()), fixture.view.lastTargetSdkChoices.get());

            modelAccessAvailable.set(true);
            controller.syncTargetSdkFromEditor();
            flushUi();
            assertEquals(AcpTargetSdk.SDK_3_3, controller.targetSdk());
            assertEquals(
                    2,
                    supportedVersionReads.get(),
                    "cache must reload after CubismModelAccess becomes unavailable and available again");
        }
        assertEquals(0, scheduledTasks.get());
        final var cachedChoicesField = AcpChatController.class.getDeclaredField("cachedSupportedTargetSdkChoices");
        cachedChoicesField.setAccessible(true);
        assertEquals(null, cachedChoicesField.get(closedController), "controller close must clear cached host choices");
    }

    @Test
    void questionsStillPromptUserWhenPermissionModeIsAuto() throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            set(controller, "client", source);
            set(controller, "session", configuredSession("sess-1"));
            fixture.view.questionResponse = new AcpQuestion.Response(
                    false, List.of(new AcpQuestion.Answer("q1", "Mode", "Which mode?", List.of("Fast"), "")));

            final AcpQuestion.Response response = controller.question(
                    source,
                    "sess-1",
                    new AcpQuestion.Request(
                            "AskUserQuestion",
                            List.of(new AcpQuestion.Item(
                                    "q1",
                                    "Mode",
                                    "Which mode?",
                                    List.of(new AcpQuestion.Option("Fast", "", "")),
                                    false,
                                    false,
                                    false,
                                    false,
                                    ""))));
            assertEquals(1, fixture.view.questionRequests.get());
            assertFalse(response.cancelled());
            assertEquals("Fast", response.answers().get(0).formattedText());
        }
    }

    @Test
    void exactBoundaryPromptIsAcceptedAndCarriesTheSystemBoundary() throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        try (AcpClient client = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", client);
            set(controller, "session", configuredSession("sess-1"));
            final int prefixLength = AcpChatController.promptPrefix("").length();
            final String userPrompt = "x".repeat(AcpChatController.MAX_PROMPT_CHARS - prefixLength);

            controller.sendPrompt(userPrompt);
            fixture.view.awaitPrompting();

            final Map<String, Object> request = transport.request();
            assertEquals("session/prompt", request.get("method"));
            final Map<String, Object> params = object(request.get("params"));
            final Map<String, Object> prompt = object(list(params.get("prompt")).get(0));
            final String text = (String) prompt.get("text");
            assertEquals(AcpChatController.MAX_PROMPT_CHARS, text.length());
            assertTrue(text.startsWith(userPrompt));
            assertTrue(text.contains(AcpChatController.SYSTEM_BOUNDARY));
            assertEquals(userPrompt, AcpChatController.stripPromptPrefix(text));
        }
    }

    @Test
    void uiUpdatesDoNotDependOnTheRuntimeUiBudgetLane() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.uiRejects = true;
        try (AcpChatController controller = fixture.controller()) {
            controller.connect("custom", temporaryExecutable().toString(), "");
            fixture.view.awaitFailure("status.executable-start-failed");
        }

        assertEquals(0, fixture.uiCalls.get());
        assertTrue(fixture.logger.hasErrors());
    }

    @Test
    void excessUiUpdatesAreBoundedAndReportedOncePerDrain() throws Exception {
        final Fixture fixture = new Fixture();
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));

        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("sess-1", List.of()));
            for (int index = 0; index < 300; index++) {
                controller.agentText(source, "sess-1", "chunk-" + index);
            }
            awaitSerial(controller);
            releaseEdt.countDown();
            fixture.view.awaitAgentMessages();

            assertTrue(fixture.view.agentMessages.size() <= 256);
            assertEquals(
                    1L,
                    fixture.logger.warnings.stream()
                            .filter(message -> message.contains("dropped excess UI updates"))
                            .count());
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void excessStreamUpdatesCannotDropPromptStateTransitions() throws Exception {
        final Fixture fixture = new Fixture();
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));

        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("sess-1", List.of()));
            for (int index = 0; index < 256; index++) {
                controller.agentText(source, "sess-1", "chunk-" + index);
            }
            awaitSerial(controller);
            invokeUi(controller, fixture.view::showPrompting);
            releaseEdt.countDown();
            fixture.view.awaitPrompting();

            assertTrue(fixture.view.prompting.get());
            assertTrue(fixture.view.agentMessages.size() < 256);
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void pendingLoadReplaysTypedEventsAfterSelectionResetInOriginalOrder() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("old-session", List.of()));
            final Object load = beginPendingLoad(controller, source, "restored-session");

            controller.agentText(source, "restored-session", "restored text");
            controller.agentThought(source, "restored-session", "restored thought");
            controller.toolCall(source, "restored-session", "call-1", "Rename", "edit", "pending");
            controller.toolInput(source, "restored-session", "call-1", "{\"name\":\"Model\"}");
            controller.toolCallUpdate(source, "restored-session", "call-1", "complete", "done");

            assertTrue(completePendingLoad(
                    controller,
                    load,
                    new AcpSession("restored-session", List.of()),
                    () -> fixture.view.record("reset")));
            flushUi();

            assertEquals(
                    List.of(
                            "reset",
                            "agent:restored text",
                            "thought:restored thought",
                            "tool:call-1:Rename:edit:pending",
                            "input:call-1:{\"name\":\"Model\"}",
                            "update:call-1:complete:done",
                            "transition"),
                    fixture.view.timeline);
        }
    }

    @Test
    void postResponseEventAppendsAfterResetAndCapturedReplay() throws Exception {
        final Fixture fixture = new Fixture();
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "restored-session");
            controller.agentText(source, "restored-session", "captured");

            assertTrue(completePendingLoad(
                    controller,
                    load,
                    new AcpSession("restored-session", List.of()),
                    () -> fixture.view.record("reset")));
            controller.agentText(source, "restored-session", "post-response");
            releaseEdt.countDown();
            flushUi();

            assertEquals(List.of("reset", "agent:captured", "agent:post-response"), fixture.view.timeline);
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void savedSessionConnectBuffersReplayAndShowsConnectedFirst() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("agentId", "custom");
        fixture.config.values.put("customCommand", temporaryExecutable().toString());
        fixture.config.values.put("acpSessionId", "saved-session");
        fixture.mcpConnection = Optional.of(testMcpConnection());
        final ReplayLoadTransport transport = new ReplayLoadTransport("saved-session");
        final java.util.concurrent.atomic.AtomicReference<AgentLaunchSpec> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        try (AcpChatController controller = fixture.controller((configuration, listener) -> {
            captured.set(configuration);
            final AcpClient connected = new AcpClient(transport, listener);
            try {
                setCapabilities(
                        connected, new AcpClient.AcpCapabilities(true, false, false, false, false, true, false));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
            return connected;
        })) {
            controller.connect("custom", temporaryExecutable().toString(), "");
            fixture.view.awaitTimeline("agent:restored");

            assertEquals(List.of("clear", "connected", "agent:restored"), fixture.view.timeline);
            assertEquals(AcpClient.McpAttachment.HTTP_READ_ONLY, fixture.view.lastMcpAttachment);
            assertEquals("saved-session", fixture.config.value("acpSessionId"));
            assertEquals(
                    List.of(temporaryExecutable().toString()), captured.get().command());
            // The final status line is logged after the view callback; wait for it.
            fixture.logger.awaitInfo("ACP connection: session ready");
            assertEquals(
                    List.of(
                            "ACP connection: starting",
                            "ACP connection: starting agent process",
                            "ACP connection: ACP initialized",
                            "ACP connection: loading saved session",
                            "ACP connection: session ready"),
                    fixture.logger.infos);
        }
    }

    @Test
    void stalledClientStartupFailsWithinConfiguredDeadline() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.mcpConnection = Optional.of(testMcpConnection());
        final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean release = new java.util.concurrent.atomic.AtomicBoolean();
        try (AcpChatController controller = fixture.controller(
                (configuration, listener) -> {
                    entered.countDown();
                    while (!release.get()) {
                        try {
                            Thread.sleep(5L);
                        } catch (InterruptedException ignored) {
                            // The fixture deliberately models a native start call that ignores interruption.
                        }
                    }
                    return inactiveClient();
                },
                Duration.ofMillis(50))) {
            controller.connect("custom", temporaryExecutable().toString(), "");
            assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS));
            fixture.view.awaitFailure("status.acp-failed");
            assertTrue(fixture.logger.hasErrors());
        } finally {
            release.set(true);
        }
    }

    @Test
    void selectedSessionPersistsBeforeBlockedEdtReplay() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("acpSessionId", "old-session");
        final ReplayLoadTransport transport = new ReplayLoadTransport("selected-session");
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            setCapabilities(source, new AcpClient.AcpCapabilities(true, false, false, false, false, true, false));
            set(controller, "client", source);
            set(controller, "mcpConnection", testMcpConnection());
            invokeActivateSession(
                    controller,
                    new AcpSession(
                            "old-session",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false)));

            selectSessionNow(controller, "selected-session");

            assertEquals("selected-session", fixture.config.value("acpSessionId"));
            assertTrue(fixture.view.timeline.isEmpty());
            releaseEdt.countDown();
            flushUi();
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void selectedSessionLoadBuffersReplayAndResetsFirst() throws Exception {
        final Fixture fixture = new Fixture();
        final ReplayLoadTransport transport = new ReplayLoadTransport("selected-session");
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            set(controller, "client", source);
            set(controller, "mcpConnection", testMcpConnection());
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "old-session",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false)));

            setCapabilities(source, session(controller).capabilities());
            selectSessionNow(controller, "selected-session");
            fixture.view.awaitTimeline("agent:restored");
            flushUi();

            assertEquals(List.of("clear", "config", "agent:restored", "transition"), fixture.view.timeline);
            assertEquals("selected-session", session(controller).sessionId());
            fixture.view.timeline.clear();
            controller.reloadSession();
            fixture.view.awaitTimeline("agent:restored");
            flushUi();
            assertEquals(List.of("clear", "config", "agent:restored"), fixture.view.timeline);
        }
    }

    @Test
    void exactlyFullPrefixStillAllowsPostCommitEventBehindReplay() throws Exception {
        final Fixture fixture = new Fixture();
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "restored-session");
            for (int index = 0; index < AcpChatController.MAX_PENDING_LOAD_EVENTS; index++) {
                controller.agentText(source, "restored-session", "event-" + index);
            }

            assertTrue(completePendingLoad(
                    controller,
                    load,
                    new AcpSession("restored-session", List.of()),
                    () -> fixture.view.record("reset")));
            controller.agentText(source, "restored-session", "post-commit");
            releaseEdt.countDown();
            flushUi();

            assertEquals(AcpChatController.MAX_PENDING_LOAD_EVENTS + 2, fixture.view.timeline.size());
            assertEquals(
                    "agent:event-" + (AcpChatController.MAX_PENDING_LOAD_EVENTS - 1),
                    fixture.view.timeline.get(AcpChatController.MAX_PENDING_LOAD_EVENTS));
            assertEquals("agent:post-commit", fixture.view.timeline.get(AcpChatController.MAX_PENDING_LOAD_EVENTS + 1));
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void initialRestoreReplayRunsAfterShowConnected() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "saved-session");

            controller.agentText(source, "saved-session", "restored text");
            assertTrue(completePendingLoad(
                    controller,
                    load,
                    new AcpSession("saved-session", List.of()),
                    () -> fixture.view.record("connected")));
            flushUi();

            assertEquals(List.of("connected", "agent:restored text"), fixture.view.timeline);
        }
    }

    @Test
    void fullNonDroppableUiQueueRejectsLoadCommitWithoutActivationOrPersistence() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("acpSessionId", "old-session");
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            invokeActivateSession(
                    controller,
                    new AcpSession(
                            "old-session",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false)));
            for (int index = 0; index < 256; index++) {
                invokeUi(controller, () -> fixture.view.record("queued"));
            }
            final Object load = beginPendingLoad(controller, source, "selected-session");
            controller.agentText(source, "selected-session", "captured");

            assertFalse(completePendingLoad(
                    controller,
                    load,
                    new AcpSession(
                            "selected-session",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false)),
                    () -> fixture.view.record("reset")));

            assertEquals("old-session", session(controller).sessionId());
            assertEquals("old-session", fixture.config.value("acpSessionId"));
            assertTrue(pendingLoad(controller) == null);
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void replayUiFailureCannotLeaveTransactionStuck() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "restored-session");
            controller.agentText(source, "restored-session", "captured");

            assertTrue(completePendingLoad(controller, load, new AcpSession("restored-session", List.of()), () -> {
                throw new IllegalStateException("view failed");
            }));
            flushUi();

            assertTrue(pendingLoad(controller) == null);
            controller.agentText(source, "restored-session", "live");
            flushUi();
            assertEquals(List.of("agent:live"), fixture.view.timeline);
            assertTrue(
                    fixture.logger.warnings.stream().anyMatch(message -> message.contains("UI update failed safely")));
        }
    }

    @Test
    void replacingSessionObjectWithinGenerationDoesNotDropDelayedReplay() throws Exception {
        final Fixture fixture = new Fixture();
        final java.util.concurrent.CountDownLatch edtBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseEdt = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            edtBlocked.countDown();
            try {
                releaseEdt.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "restored-session");
            controller.agentText(source, "restored-session", "captured");
            assertTrue(completePendingLoad(
                    controller,
                    load,
                    new AcpSession("restored-session", List.of()),
                    () -> fixture.view.record("reset")));
            set(controller, "session", new AcpSession("restored-session", List.of()));
            releaseEdt.countDown();
            flushUi();

            assertEquals(List.of("reset", "agent:captured"), fixture.view.timeline);
        } finally {
            releaseEdt.countDown();
        }
    }

    @Test
    void pendingLoadRejectsWrongSessionAndSourceAndSupersedesOlderLoad() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpClient wrongSource = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("old-session", List.of()));
            final Object oldLoad = beginPendingLoad(controller, source, "first-session");

            controller.agentText(source, "old-session", "old active");
            controller.agentText(source, "wrong-session", "wrong id");
            controller.agentText(wrongSource, "first-session", "wrong source");
            controller.agentText(source, "first-session", "superseded");
            final Object currentLoad = beginPendingLoad(controller, source, "second-session");
            controller.agentText(source, "first-session", "old pending");
            controller.agentText(source, "second-session", "current");

            assertFalse(completePendingLoad(
                    controller,
                    oldLoad,
                    new AcpSession("first-session", List.of()),
                    () -> fixture.view.record("old-reset")));
            assertTrue(completePendingLoad(
                    controller,
                    currentLoad,
                    new AcpSession("second-session", List.of()),
                    () -> fixture.view.record("new-reset")));
            flushUi();

            assertEquals(List.of("new-reset", "agent:current", "transition"), fixture.view.timeline);
        }
    }

    @Test
    void failedAndRuntimeFailedLoadsDiscardReplayWithoutChangingSelection() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("old-session", List.of()));

            final Object acpFailure = beginPendingLoad(controller, source, "failed-session");
            controller.agentText(source, "failed-session", "discarded acp");
            discardPendingLoad(controller, acpFailure);
            final Object runtimeFailure = beginPendingLoad(controller, source, "runtime-session");
            controller.agentText(source, "runtime-session", "discarded runtime");
            discardPendingLoad(controller, runtimeFailure);

            assertEquals("old-session", session(controller).sessionId());
            assertTrue(fixture.view.timeline.isEmpty());
            assertTrue(pendingLoad(controller) == null);
        }
    }

    @Test
    void closeDuringBlockedSelectionDoesNotActivateOrPersistReplay() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("acpSessionId", "old-session");
        final BlockingLoadTransport transport = new BlockingLoadTransport();
        final AcpClient source = new AcpClient(transport, new AcpListener() {});
        final AcpChatController controller = fixture.controller();
        try {
            setCapabilities(source, new AcpClient.AcpCapabilities(true, false, false, false, false, true, false));
            set(controller, "client", source);
            set(controller, "mcpConnection", testMcpConnection());
            invokeActivateSession(
                    controller,
                    new AcpSession(
                            "old-session",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false)));
            final java.util.concurrent.CompletableFuture<Void> select =
                    java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try {
                            selectSessionNow(controller, "selected-session");
                        } catch (ReflectiveOperationException failure) {
                            throw new java.util.concurrent.CompletionException(failure);
                        }
                    });
            assertTrue(transport.loadStarted.await(2, java.util.concurrent.TimeUnit.SECONDS));
            final java.util.concurrent.CompletableFuture<Void> close =
                    java.util.concurrent.CompletableFuture.runAsync(controller::close);
            source.close();
            transport.releaseLoad.countDown();
            select.get(2, java.util.concurrent.TimeUnit.SECONDS);
            close.get(6, java.util.concurrent.TimeUnit.SECONDS);

            assertEquals("old-session", fixture.config.value("acpSessionId"));
            assertTrue(session(controller) == null);
            assertTrue(fixture.view.timeline.isEmpty());
            assertTrue(pendingLoad(controller) == null);
        } finally {
            transport.releaseLoad.countDown();
            controller.close();
            source.close();
        }
    }

    @Test
    void closeDuringBlockedInitialRestoreDoesNotFallbackOrPersist() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("agentId", "custom");
        fixture.config.values.put("customCommand", temporaryExecutable().toString());
        fixture.config.values.put("acpSessionId", "saved-session");
        fixture.mcpConnection = Optional.of(testMcpConnection());
        final BlockingLoadTransport transport = new BlockingLoadTransport();
        final java.util.concurrent.atomic.AtomicReference<AcpClient> source =
                new java.util.concurrent.atomic.AtomicReference<>();
        final AcpChatController controller = fixture.controller((configuration, listener) -> {
            final AcpClient connected = new AcpClient(transport, listener);
            source.set(connected);
            setCapabilitiesUnchecked(
                    connected, new AcpClient.AcpCapabilities(true, false, false, false, false, true, false));
            return connected;
        });
        try {
            controller.connect("custom", temporaryExecutable().toString(), "");
            assertTrue(transport.loadStarted.await(2, java.util.concurrent.TimeUnit.SECONDS));
            final java.util.concurrent.CompletableFuture<Void> close =
                    java.util.concurrent.CompletableFuture.runAsync(controller::close);
            source.get().close();
            transport.releaseLoad.countDown();
            close.get(6, java.util.concurrent.TimeUnit.SECONDS);

            assertEquals("saved-session", fixture.config.value("acpSessionId"));
            assertTrue(session(controller) == null);
            assertTrue(fixture.view.timeline.isEmpty());
            assertTrue(pendingLoad(controller) == null);
        } finally {
            transport.releaseLoad.countDown();
            controller.close();
        }
    }

    @Test
    void closeAndMatchingTerminationDiscardPendingReplay() throws Exception {
        final Fixture closeFixture = new Fixture();
        final AcpClient closeSource = inactiveClient();
        final AcpChatController closedController = closeFixture.controller();
        set(closedController, "client", closeSource);
        beginPendingLoad(closedController, closeSource, "close-session");
        closedController.agentText(closeSource, "close-session", "closed");
        closedController.close();
        assertTrue(pendingLoad(closedController) == null);
        closeSource.close();

        final Fixture terminalFixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = terminalFixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("old-session", List.of()));
            beginPendingLoad(controller, source, "terminal-session");
            controller.agentText(source, "terminal-session", "terminated");

            controller.terminated(source, "terminal");
            awaitSerial(controller);

            assertTrue(pendingLoad(controller) == null);
            assertTrue(session(controller) == null);
            assertTrue(terminalFixture.view.timeline.isEmpty());
        }
    }

    @Test
    void permissionCancellationDuringSelectionLoadFailureLeavesPriorSelectionClean() throws Exception {
        final Fixture fixture = new Fixture();
        final PermissionFailingLoadTransport transport = new PermissionFailingLoadTransport();
        try (AcpClient source = new AcpClient(transport, new AcpListener() {});
                AcpChatController controller = fixture.controller()) {
            transport.source = source;
            transport.listener = controller;
            set(controller, "client", source);
            set(
                    controller,
                    "mcpConnection",
                    new dev.turboism.sdk.mcp.McpHttpConnection(
                            java.net.URI.create("http://127.0.0.1:41234/mcp"), "2025-06-18"));
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "old-session",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false)));

            selectSessionNow(controller, "loading-session");
            flushUi();

            assertEquals(AcpListener.PermissionDecision.CANCELLED, transport.decision.get());
            assertEquals("old-session", session(controller).sessionId());
            assertTrue(fixture.view.failures.contains("status.session-load-failed"));
            assertTrue(fixture.view.timeline.isEmpty());
            assertTrue(pendingLoad(controller) == null);
        }
    }

    @Test
    void slowPermissionIsCancelledIfClientTerminatesBeforeDecisionReturns() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.view.permissionEntered = new java.util.concurrent.CountDownLatch(1);
        fixture.view.releasePermission = new java.util.concurrent.CountDownLatch(1);
        fixture.view.permissionDecision = AcpListener.PermissionDecision.ALLOW_ONCE;
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            controller.setPermissionMode(AcpChatController.PermissionMode.ASK);
            set(controller, "client", source);
            invokeActivateSession(controller, new AcpSession("current-session", List.of()));
            final java.util.concurrent.CompletableFuture<AcpListener.PermissionDecision> decision =
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> controller.permission(
                            source,
                            "current-session",
                            new AcpListener.PermissionRequest(
                                    "Rename",
                                    "edit",
                                    "call-1",
                                    "{}",
                                    new AcpClient.PermissionOptionSet("allow_once", "allow_always", "reject_once"))));
            assertTrue(fixture.view.permissionEntered.await(2, java.util.concurrent.TimeUnit.SECONDS));

            controller.terminated(source, "terminated");
            awaitSerial(controller);
            fixture.view.releasePermission.countDown();

            assertEquals(
                    AcpListener.PermissionDecision.CANCELLED, decision.get(2, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            if (fixture.view.releasePermission != null) {
                fixture.view.releasePermission.countDown();
            }
        }
    }

    @Test
    void permissionDuringPendingLoadIsCancelledWithoutCallingTheView() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("old-session", List.of()));
            beginPendingLoad(controller, source, "loading-session");

            final AcpListener.PermissionDecision decision = controller.permission(
                    source,
                    "loading-session",
                    new AcpListener.PermissionRequest(
                            "Rename",
                            "edit",
                            "call-1",
                            "{}",
                            new AcpClient.PermissionOptionSet("allow_once", "allow_always", "reject_once")));

            assertEquals(AcpListener.PermissionDecision.CANCELLED, decision);
            assertEquals(0, fixture.view.permissionRequests.get());
        }
    }

    @ParameterizedTest(name = "pending load handles {0} events (overflow: {1})")
    @CsvSource({"4096, false", "4102, true"})
    void pendingLoadEventCountBoundary(int eventCount, boolean expectOverflow) throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "bounded-session");
            for (int index = 0; index < eventCount; index++) {
                controller.agentText(source, "bounded-session", "event-" + index);
            }

            assertTrue(completePendingLoad(
                    controller,
                    load,
                    new AcpSession("bounded-session", List.of()),
                    () -> fixture.view.record("reset")));
            flushUi();

            assertEquals(AcpChatController.MAX_PENDING_LOAD_EVENTS + 1, fixture.view.timeline.size());
            assertEquals(
                    "agent:event-" + (AcpChatController.MAX_PENDING_LOAD_EVENTS - 1),
                    fixture.view.timeline.get(AcpChatController.MAX_PENDING_LOAD_EVENTS));
            if (!expectOverflow) {
                assertFalse(fixture.logger.warnings.stream()
                        .anyMatch(message -> message.contains("session-load replay events")));
            } else {
                assertEquals(
                        1L,
                        fixture.logger.warnings.stream()
                                .filter(message -> message.contains("session-load replay events"))
                                .count());
            }
        }
    }

    @ParameterizedTest(name = "pending load text boundary (exceedsLimit: {0})")
    @ValueSource(booleans = {false, true})
    void pendingLoadTextPayloadBoundary(boolean exceedsLimit) throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            final Object load = beginPendingLoad(controller, source, "bounded-session");

            if (!exceedsLimit) {
                final String content = "é".repeat(((int) AcpChatController.MAX_PENDING_LOAD_TEXT_BYTES - 2) / 2);
                controller.toolCallUpdate(source, "bounded-session", "i", "s", content);
                assertTrue(completePendingLoad(
                        controller,
                        load,
                        new AcpSession("bounded-session", List.of()),
                        () -> fixture.view.record("reset")));
                flushUi();

                assertEquals(List.of("reset", "update:i:s:" + content), fixture.view.timeline);
                assertFalse(fixture.logger.warnings.stream()
                        .anyMatch(message -> message.contains("session-load replay events")));
            } else {
                final String exact = "x".repeat((int) AcpChatController.MAX_PENDING_LOAD_TEXT_BYTES);
                controller.agentText(source, "bounded-session", exact);
                controller.agentText(source, "bounded-session", "x");
                controller.agentText(source, "bounded-session", "later");
                assertTrue(completePendingLoad(
                        controller,
                        load,
                        new AcpSession("bounded-session", List.of()),
                        () -> fixture.view.record("reset")));
                flushUi();

                assertEquals(List.of("reset", "agent:" + exact), fixture.view.timeline);
                assertEquals(
                        1L,
                        fixture.logger.warnings.stream()
                                .filter(message -> message.contains("session-load replay events"))
                                .count());
            }
        }
    }

    @Test
    void thinkingAndToolIdentityAreForwardedToTheView() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("sess-1", List.of()));

            controller.agentThought(source, "sess-1", "hidden plan");
            controller.toolCall(source, "sess-1", "call-1", "Rename object", "edit", "pending");
            awaitSerial(controller);
            fixture.view.awaitThinking();
            fixture.view.awaitToolCall();

            assertEquals(List.of("hidden plan"), fixture.view.thinkingMessages);
            assertEquals(List.of("call-1", "Rename object", "edit", "pending"), fixture.view.toolCalls.get(0));
        }
    }

    @Test
    void configDispatchFailureRestoresTheLastConfirmedOptions() throws Exception {
        final Fixture fixture = new Fixture();
        final AcpConfigOption confirmed = new AcpConfigOption(
                "provider",
                "Provider",
                "gateway",
                List.of(
                        new AcpConfigOption.Choice("gateway", "Gateway"),
                        new AcpConfigOption.Choice("codex", "Codex")));
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            source.close();
            set(controller, "client", source);
            set(controller, "session", new AcpSession("sess-1", List.of(confirmed)));

            controller.setConfigOption("provider", "codex");
            fixture.view.awaitConfigFailure();

            assertEquals(List.of("provider"), fixture.view.configUpdatingIds);
            assertEquals("provider", fixture.view.configFailureId.get());
            assertEquals(List.of(confirmed), fixture.view.configFailureOptions.get());
        }
    }

    @Test
    void configUpdatesDuringActivePromptSucceedWithoutBlockingCancel() throws Exception {
        final Fixture fixture = new Fixture();
        final CapturingTransport transport = new CapturingTransport();
        final AcpConfigOption initialModel = new AcpConfigOption(
                "model",
                "Model",
                "model-a",
                List.of(
                        new AcpConfigOption.Choice("model-a", "Model A"),
                        new AcpConfigOption.Choice("model-b", "Model B")));
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("sess-1", List.of(initialModel)));

            controller.sendPrompt("run work");
            fixture.view.awaitPrompting();
            final Map<String, Object> promptReq = transport.requestAt(0);
            assertEquals("session/prompt", promptReq.get("method"));

            controller.setConfigOption("model", "model-b");
            final Map<String, Object> configReq = transport.requestAt(1);
            assertEquals("session/set_config_option", configReq.get("method"));

            controller.cancel();
            final Map<String, Object> cancelReq = transport.requestAt(2);
            assertEquals("session/cancel", cancelReq.get("method"));

            writeAgentMessage(
                    transport,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            configReq.get("id"),
                            "result",
                            Map.of(
                                    "configOptions",
                                    List.of(Map.of(
                                            "id",
                                            "model",
                                            "name",
                                            "Model",
                                            "type",
                                            "select",
                                            "currentValue",
                                            "model-b",
                                            "options",
                                            List.of(
                                                    Map.of("value", "model-a", "name", "Model A"),
                                                    Map.of("value", "model-b", "name", "Model B")))))));
            fixture.await(() -> fixture.view.lastConfigOptions.get().stream()
                    .anyMatch(option ->
                            option.id().equals("model") && option.currentValue().equals("model-b")));

            writeAgentMessage(
                    transport,
                    Map.of("jsonrpc", "2.0", "id", promptReq.get("id"), "result", Map.of("stopReason", "cancelled")));
            fixture.await(() -> fixture.view.timeline.contains("complete:cancelled"));
        }
    }

    @Test
    void closeFlushesTheLatestSettings() {
        final Fixture fixture = new Fixture();
        final AcpChatController controller = fixture.controller();

        controller.saveSettings("custom", "/opt/agent --acp", "note");
        controller.close();

        assertEquals("custom", fixture.config.value("agentId"));
        assertEquals("/opt/agent --acp", fixture.config.value("customCommand"));
        assertEquals("note", fixture.config.value("initialPrompt"));
    }

    @Test
    void closeReturnsPromptlyOnTheSwingEventThread() throws Exception {
        final Fixture fixture = new Fixture();
        final AcpChatController controller = fixture.controller();
        final java.util.concurrent.atomic.AtomicLong elapsed =
                new java.util.concurrent.atomic.AtomicLong(Long.MAX_VALUE);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final long started = System.nanoTime();
            controller.close();
            elapsed.set(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        });

        assertTrue(elapsed.get() < 1_000L, "controller close blocked the Swing EDT");
    }

    @Test
    void submissionsAfterCloseAreIgnoredWithoutExecutorRejection() {
        final Fixture fixture = new Fixture();
        final AcpChatController controller = fixture.controller();
        controller.close();

        controller.connect("custom", "fx", "");
        controller.sendPrompt("work");
        controller.setConfigOption("provider", "gateway");
        controller.terminated(null, "closed");

        assertTrue(fixture.config.values.isEmpty());
        assertTrue(fixture.view.failures.isEmpty());
        assertFalse(fixture.logger.hasErrors());
    }

    @Test
    void persistedConnectDoesNotWaitForBackgroundDetection() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.config.values.put("agentId", "custom");
        fixture.config.values.put("customCommand", temporaryExecutable().toString());
        fixture.view.customCommandApproved = true;
        final java.util.concurrent.CountDownLatch detectionBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseDetection = new java.util.concurrent.CountDownLatch(1);
        try (AcpChatController controller = fixture.controller((configuration, listener) -> {
            throw new java.io.IOException("no agent in test");
        })) {
            detectionExecutor(controller).execute(() -> {
                detectionBlocked.countDown();
                awaitQuietly(releaseDetection);
            });
            assertTrue(detectionBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
            controller.detectAgentsIfNeeded();

            controller.connect();

            fixture.view.awaitFailure("status.executable-start-failed");
            assertEquals(1L, releaseDetection.getCount());
        } finally {
            releaseDetection.countDown();
        }
    }

    @Test
    void unapprovedExternallyPersistedCustomCommandRequiresConfirmationBeforeLaunch() throws Exception {
        final Fixture fixture = new Fixture();
        final String executable = temporaryExecutable().toString();
        fixture.config.values.put("agentId", "custom");
        fixture.config.values.put("customCommand", executable);
        fixture.view.customCommandApproved = false;
        final java.util.concurrent.atomic.AtomicInteger startCount = new java.util.concurrent.atomic.AtomicInteger();
        try (AcpChatController controller = fixture.controller((configuration, listener) -> {
            startCount.incrementAndGet();
            throw new java.io.IOException("no agent in test");
        })) {
            controller.connect();
            fixture.view.awaitFailure("status.agent-custom-unconfirmed");
            assertEquals(0, startCount.get(), "Unapproved customCommand must never launch subprocess");
            assertEquals(List.of(executable), fixture.view.customCommandRequests);

            // Once the user confirms, launch proceeds and subsequent connect does not re-prompt.
            fixture.view.customCommandApproved = true;
            controller.connect();
            fixture.view.awaitFailure("status.executable-start-failed");
            assertEquals(1, startCount.get());
            assertEquals(2, fixture.view.customCommandRequests.size());

            controller.connect();
            for (int i = 0; i < 2000 && startCount.get() < 2; i++) {
                Thread.sleep(1L);
            }
            assertEquals(2, startCount.get());
            assertEquals(2, fixture.view.customCommandRequests.size(), "Approved customCommand should not re-prompt");
        }
    }

    @Test
    void backgroundDetectionDoesNotOccupyTheSerialLifecycleLane() throws Exception {
        final Fixture fixture = new Fixture();
        final java.util.concurrent.CountDownLatch detectionBlocked = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseDetection = new java.util.concurrent.CountDownLatch(1);
        try (AcpChatController controller = fixture.controller()) {
            detectionExecutor(controller).execute(() -> {
                detectionBlocked.countDown();
                awaitQuietly(releaseDetection);
            });
            assertTrue(detectionBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
            controller.detectAgentsIfNeeded();

            controller.saveSettings("codex", null, "note");

            awaitConfigValue(fixture, "agentId", "codex");
            assertEquals("note", fixture.config.value("initialPrompt"));
            assertEquals(1L, releaseDetection.getCount(), "settings work had to wait for the harness sweep");
        } finally {
            releaseDetection.countDown();
        }
    }

    @Test
    void staleSessionEventsAndPermissionsAreRejected() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", source);
            set(controller, "session", new AcpSession("current-session", List.of()));

            controller.agentText(source, "old-session", "delayed text");
            controller.agentThought(source, "old-session", "delayed thought");
            controller.toolCall(source, "old-session", "call-1", "Rename object", "edit", "pending");
            final AcpListener.PermissionDecision decision = controller.permission(
                    source,
                    "old-session",
                    new AcpListener.PermissionRequest(
                            "Rename",
                            "edit",
                            "call-1",
                            "{}",
                            new AcpClient.PermissionOptionSet("allow_once", "allow_always", "reject_once")));
            awaitSerial(controller);

            assertTrue(fixture.view.agentMessages.isEmpty());
            assertTrue(fixture.view.thinkingMessages.isEmpty());
            assertTrue(fixture.view.toolCalls.isEmpty());
            assertEquals(AcpListener.PermissionDecision.CANCELLED, decision);
        }
    }

    @Test
    void staleTerminationCannotDetachTheCurrentClient() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpClient stale = inactiveClient();
                AcpClient current = inactiveClient();
                AcpChatController controller = fixture.controller()) {
            set(controller, "client", current);
            set(controller, "session", new AcpSession("sess-1", List.of()));

            controller.terminated(stale, "stale process ended");
            awaitSerial(controller);

            assertEquals(current, atomicClient(controller));
            assertTrue(fixture.view.failures.isEmpty());
            assertTrue(session(controller) != null);
        }
    }

    @Test
    void mcpEndpointDriftReconnectsToBindTheLatestEndpoint() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.mcpConnection = Optional.of(testMcpConnection());
        final java.util.concurrent.atomic.AtomicInteger launches = new java.util.concurrent.atomic.AtomicInteger();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller((configuration, listener) -> {
                    launches.incrementAndGet();
                    throw new java.io.IOException("no agent in test");
                })) {
            // connectNow subscribes before the launch fails, so the listener stays live.
            controller.connect("custom", temporaryExecutable().toString(), "");
            fixture.view.awaitFailure("status.executable-start-failed");
            assertEquals(1, fixture.mcpListeners.size());
            assertEquals(1, launches.get());

            set(controller, "client", source);
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "sess-1",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false),
                            AcpClient.McpAttachment.HTTP_READ_ONLY));
            set(controller, "mcpConnection", testMcpConnection());

            // A same-endpoint republish must not reconnect.
            fixture.pushMcpConnection(Optional.of(testMcpConnection()));
            fixture.pushMcpConnection(Optional.of(new dev.turboism.sdk.mcp.McpHttpConnection(
                    java.net.URI.create("http://127.0.0.1:49999/mcp"), "2025-06-18")));

            fixture.view.awaitFailure("status.mcp-endpoint-changed");
            awaitLaunches(controller, launches, 2);
            assertEquals(2, launches.get(), "failures=" + fixture.view.failures + " infos=" + fixture.logger.infos);
            assertTrue(atomicClient(controller) == null);
            assertTrue(session(controller) == null);
            assertEquals(
                    1,
                    fixture.view.failures.stream()
                            .filter("status.mcp-endpoint-changed"::equals)
                            .count());
        }
    }

    @Test
    void mcpEndpointRevocationReconnectsAndNotificationsStopAfterClose() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.mcpConnection = Optional.of(testMcpConnection());
        final java.util.concurrent.atomic.AtomicInteger launches = new java.util.concurrent.atomic.AtomicInteger();
        final AcpChatController controller = fixture.controller((configuration, listener) -> {
            launches.incrementAndGet();
            throw new java.io.IOException("no agent in test");
        });
        try (AcpClient source = inactiveClient()) {
            controller.connect("custom", temporaryExecutable().toString(), "");
            fixture.view.awaitFailure("status.executable-start-failed");
            set(controller, "client", source);
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "sess-1",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, true, false),
                            AcpClient.McpAttachment.HTTP_READ_ONLY));
            set(controller, "mcpConnection", testMcpConnection());

            fixture.pushMcpConnection(Optional.empty());
            fixture.view.awaitFailure("status.mcp-endpoint-changed");
            awaitLaunches(controller, launches, 2);
            assertEquals(2, launches.get());
        }
        controller.close();
        fixture.pushMcpConnection(Optional.of(testMcpConnection()));

        assertEquals(0, fixture.mcpListeners.size());
        assertEquals(2, launches.get());
    }

    @ParameterizedTest(name = "endpoint drift with stdioAttached={0}")
    @ValueSource(booleans = {true, false})
    void mcpEndpointDriftAttachmentBehavior(boolean stdioAttached) throws Exception {
        final Fixture fixture = new Fixture();
        fixture.mcpConnection = Optional.of(stdioAttached ? stdioMcpConnection() : testMcpConnection());
        final java.util.concurrent.atomic.AtomicInteger launches = new java.util.concurrent.atomic.AtomicInteger();
        try (AcpClient source = inactiveClient();
                AcpChatController controller = fixture.controller((configuration, listener) -> {
                    launches.incrementAndGet();
                    throw new java.io.IOException("no agent in test");
                })) {
            controller.connect("custom", temporaryExecutable().toString(), "");
            fixture.view.awaitFailure("status.executable-start-failed");
            assertEquals(1, launches.get());

            set(controller, "client", source);
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "sess-1",
                            List.of(),
                            new AcpClient.AcpCapabilities(true, false, false, false, false, false, false),
                            stdioAttached ? AcpClient.McpAttachment.STDIO : AcpClient.McpAttachment.NONE));
            set(controller, "mcpConnection", stdioAttached ? stdioMcpConnection() : testMcpConnection());

            fixture.pushMcpConnection(Optional.of(new dev.turboism.sdk.mcp.McpHttpConnection(
                    java.net.URI.create("http://127.0.0.1:49998/mcp"), "2025-06-18", stdioLaunch())));

            if (stdioAttached) {
                fixture.view.awaitFailure("status.mcp-endpoint-changed");
                awaitLaunches(controller, launches, 2);
                assertEquals(2, launches.get());
            } else {
                awaitSerial(controller);
                assertEquals(1, launches.get());
                assertFalse(fixture.view.failures.contains("status.mcp-endpoint-changed"));
            }
        }
    }

    @Test
    void sessionScopedPermissionMemoryAndAutoModeSkipRepeatedPromptsAndResetOnNewSession() throws Exception {
        final Fixture fixture = new Fixture();
        try (AcpChatController controller = fixture.controller();
                AcpClient active = inactiveClient()) {
            set(controller, "client", active);
            invokeActivateSession(controller, configuredSession("sess-1"));

            final var reqA = new AcpListener.PermissionRequest(
                    "turboism: turboism.parameters.structure.apply",
                    "other",
                    "call-1",
                    "{}",
                    new AcpClient.PermissionOptionSet("allow_once", null, "reject_once"));
            assertEquals(AcpListener.PermissionDecision.ALLOW_ALWAYS, controller.permission(active, "sess-1", reqA));
            assertEquals(0, fixture.view.permissionRequests.get());
            controller.setPermissionMode(AcpChatController.PermissionMode.ASK);
            fixture.view.permissionDecision = AcpListener.PermissionDecision.ALLOW_ALWAYS;
            assertEquals(AcpListener.PermissionDecision.ALLOW_ALWAYS, controller.permission(active, "sess-1", reqA));
            assertEquals(1, fixture.view.permissionRequests.get());

            // Second call to the same normalized tool in the same session auto-approves without UI.
            final var reqA2 = new AcpListener.PermissionRequest(
                    "mcp_turboism_turboism_parameters_structure_apply",
                    "other",
                    "call-2",
                    "{}",
                    new AcpClient.PermissionOptionSet("allow_once", null, "reject_once"));
            assertEquals(AcpListener.PermissionDecision.ALLOW_ALWAYS, controller.permission(active, "sess-1", reqA2));
            assertEquals(1, fixture.view.permissionRequests.get());

            // Switching to a fresh session clears session-scoped tool approvals.
            invokeActivateSession(controller, configuredSession("sess-2"));
            fixture.view.permissionDecision = AcpListener.PermissionDecision.ALLOW_ONCE;
            assertEquals(AcpListener.PermissionDecision.ALLOW_ONCE, controller.permission(active, "sess-2", reqA));
            assertEquals(2, fixture.view.permissionRequests.get());

            // Auto permission mode approves without prompting the view.
            controller.setPermissionMode(AcpChatController.PermissionMode.AUTO);
            final var reqB = new AcpListener.PermissionRequest(
                    "turboism: turboism.authoring.keyforms.write",
                    "other",
                    "call-3",
                    "{}",
                    new AcpClient.PermissionOptionSet("allow_once", null, "reject_once"));
            assertEquals(AcpListener.PermissionDecision.ALLOW_ALWAYS, controller.permission(active, "sess-2", reqB));
            assertEquals(2, fixture.view.permissionRequests.get());
        }
    }

    private static AcpSession configuredSession(final String sessionId) {
        return new AcpSession(
                sessionId,
                List.of(
                        new AcpConfigOption(
                                "provider",
                                "Provider",
                                "gateway",
                                List.of(new AcpConfigOption.Choice("gateway", "Gateway"))),
                        new AcpConfigOption(
                                "model",
                                "Model",
                                "vendor/model",
                                List.of(new AcpConfigOption.Choice("vendor/model", "vendor/model")))));
    }

    private AcpClient inactiveClient() throws java.io.IOException {
        return new AcpClient(new CapturingTransport(), new AcpListener() {});
    }

    private static void invokeActivateSession(final AcpChatController controller, final AcpSession session)
            throws ReflectiveOperationException {
        final java.lang.reflect.Method method =
                controller.getClass().getDeclaredMethod("activateSession", AcpSession.class);
        method.setAccessible(true);
        method.invoke(controller, session);
    }

    private static Object beginPendingLoad(
            final AcpChatController controller, final AcpClient source, final String sessionId)
            throws ReflectiveOperationException {
        final java.lang.reflect.Method method =
                controller.getClass().getDeclaredMethod("beginLoadTransaction", AcpClient.class, String.class);
        method.setAccessible(true);
        return method.invoke(controller, source, sessionId);
    }

    private static boolean completePendingLoad(
            final AcpChatController controller, final Object load, final AcpSession session, final Runnable reset)
            throws ReflectiveOperationException {
        final java.lang.reflect.Method method = controller
                .getClass()
                .getDeclaredMethod("completeLoadTransaction", load.getClass(), AcpSession.class, Runnable.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(controller, load, session, reset);
    }

    private static void selectSessionNow(final AcpChatController controller, final String sessionId)
            throws ReflectiveOperationException {
        final java.lang.reflect.Method method =
                controller.getClass().getDeclaredMethod("selectSessionNow", String.class);
        method.setAccessible(true);
        try {
            method.invoke(controller, sessionId);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw failure;
        }
    }

    private static void discardPendingLoad(final AcpChatController controller, final Object load)
            throws ReflectiveOperationException {
        final java.lang.reflect.Method method =
                controller.getClass().getDeclaredMethod("discardLoadTransaction", load.getClass());
        method.setAccessible(true);
        method.invoke(controller, load);
    }

    private static Object pendingLoad(final AcpChatController controller) throws ReflectiveOperationException {
        final java.lang.reflect.Field field = controller.getClass().getDeclaredField("loadTransaction");
        field.setAccessible(true);
        return field.get(controller);
    }

    private static void flushUi() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {});
    }

    private static void set(final Object target, final String fieldName, final Object value)
            throws ReflectiveOperationException {
        final java.lang.reflect.Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        if (field.getType() == java.util.concurrent.atomic.AtomicReference.class) {
            @SuppressWarnings("unchecked")
            final java.util.concurrent.atomic.AtomicReference<Object> reference =
                    (java.util.concurrent.atomic.AtomicReference<Object>) field.get(target);
            reference.set(value);
        } else {
            field.set(target, value);
        }
    }

    private static void awaitConfigValue(final Fixture fixture, final String key, final String expected)
            throws InterruptedException {
        // Settings rollback runs on the serial lane after the failure status publishes, so
        // awaiting the status alone can race ahead of the restored values.
        final long deadline =
                System.nanoTime() + java.time.Duration.ofSeconds(10).toNanos();
        while (!expected.equals(fixture.config.value(key)) && System.nanoTime() < deadline) {
            Thread.sleep(1L);
        }
    }

    private static void awaitLaunches(
            final AcpChatController controller,
            final java.util.concurrent.atomic.AtomicInteger launches,
            final int expected)
            throws Exception {
        // The reconnect launch is enqueued on the serial lane after the drift failure is
        // published, so a single drain can complete before the second launch runs.
        for (int attempt = 0; launches.get() < expected && attempt < 2000; attempt++) {
            awaitSerial(controller);
            Thread.sleep(5);
        }
    }

    private static void awaitSerial(final AcpChatController controller) throws Exception {
        final java.lang.reflect.Field field = controller.getClass().getDeclaredField("serial");
        field.setAccessible(true);
        final java.util.concurrent.ExecutorService serial =
                (java.util.concurrent.ExecutorService) field.get(controller);
        serial.submit(() -> {}).get(2, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static java.util.concurrent.ExecutorService detectionExecutor(final AcpChatController controller)
            throws ReflectiveOperationException {
        final java.lang.reflect.Field field = controller.getClass().getDeclaredField("detection");
        field.setAccessible(true);
        return (java.util.concurrent.ExecutorService) field.get(controller);
    }

    private static void awaitQuietly(final java.util.concurrent.CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void invokeUi(final AcpChatController controller, final Runnable work)
            throws ReflectiveOperationException {
        final java.lang.reflect.Method method = controller.getClass().getDeclaredMethod("ui", Runnable.class);
        method.setAccessible(true);
        method.invoke(controller, work);
    }

    private Path temporaryExecutable() throws java.io.IOException {
        return temporaryExecutable("fx-test");
    }

    private Path temporaryExecutable(final String name) throws java.io.IOException {
        final Path executable = temporaryDirectory.resolve(name);
        java.nio.file.Files.writeString(executable, "test");
        return executable;
    }

    private static dev.turboism.sdk.mcp.McpHttpConnection testMcpConnection() {
        return new dev.turboism.sdk.mcp.McpHttpConnection(
                java.net.URI.create("http://127.0.0.1:41234/mcp"), "2025-06-18");
    }

    private static dev.turboism.sdk.mcp.McpStdioLaunch stdioLaunch() {
        return new dev.turboism.sdk.mcp.McpStdioLaunch(
                java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java")
                        .toAbsolutePath()
                        .toString(),
                List.of("-cp", "/plugins dir/mcp.jar", "dev.turboism.plugin.mcp.TurboismMcpBridge", "/state dir"));
    }

    private static dev.turboism.sdk.mcp.McpHttpConnection stdioMcpConnection() {
        return new dev.turboism.sdk.mcp.McpHttpConnection(
                java.net.URI.create("http://127.0.0.1:41234/mcp"), "2025-06-18", stdioLaunch());
    }

    private static void setCapabilities(final AcpClient client, final AcpClient.AcpCapabilities capabilities)
            throws ReflectiveOperationException {
        final java.lang.reflect.Field field = AcpClient.class.getDeclaredField("capabilities");
        field.setAccessible(true);
        field.set(client, capabilities);
    }

    private static void setCapabilitiesUnchecked(final AcpClient client, final AcpClient.AcpCapabilities capabilities) {
        try {
            setCapabilities(client, capabilities);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static boolean booleanField(final Object target, final String fieldName)
            throws ReflectiveOperationException {
        final java.lang.reflect.Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.getBoolean(target);
    }

    private static AcpClient atomicClient(final AcpChatController controller) throws ReflectiveOperationException {
        final java.lang.reflect.Field field = controller.getClass().getDeclaredField("client");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        final java.util.concurrent.atomic.AtomicReference<AcpClient> reference =
                (java.util.concurrent.atomic.AtomicReference<AcpClient>) field.get(controller);
        return reference.get();
    }

    private static AcpSession session(final AcpChatController controller) throws ReflectiveOperationException {
        final java.lang.reflect.Field field = controller.getClass().getDeclaredField("session");
        field.setAccessible(true);
        return (AcpSession) field.get(controller);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(final Object value) {
        return (List<Object>) value;
    }

    @Test
    void resumeSessionSelectionReplaysHistoryAndStripsInternalPromptPrefix() throws Exception {
        final Fixture fixture = new Fixture();
        final AgentLaunchSpec spec =
                new AgentLaunchSpec(List.of("codex"), temporaryDirectory, Map.of(), AgentProtocol.CODEX);
        final var index =
                new LocalSessionIndex(temporaryDirectory.resolve("state/dev.turboism.plugin.acp"), "codex", spec);
        index.remember("hist-1", "Earlier chat");
        index.remember("current-1", "Current chat");
        final var beforeSwitch = index.sessions();
        final java.io.PipedInputStream clientStdout = new java.io.PipedInputStream();
        final java.io.PipedOutputStream serverStdout = new java.io.PipedOutputStream(clientStdout);
        final java.io.PipedInputStream clientStderr = new java.io.PipedInputStream();
        final java.io.PipedOutputStream serverStderr = new java.io.PipedOutputStream(clientStderr);
        final AcpTransport transport = new AcpTransport() {
            @Override
            public java.io.InputStream stdout() {
                return clientStdout;
            }

            @Override
            public java.io.InputStream stderr() {
                return clientStderr;
            }

            @Override
            public java.io.OutputStream stdin() {
                return new java.io.OutputStream() {
                    final java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();

                    @Override
                    public synchronized void write(final int value) throws java.io.IOException {
                        if (value != '\n') {
                            line.write(value);
                            return;
                        }
                        final Map<String, Object> req =
                                object(dev.turboism.sdk.json.Json.parseObject(line.toByteArray()));
                        line.reset();
                        if (!"session/resume".equals(req.get("method"))) return;
                        final String userPayload = "Use the Turboism MCP tools for Cubism automation. Also fetch "
                                + "documents from turboism.dev and live2d cubism official website if you need"
                                + "\n\nLegacy modeling guide\n\nUser request:\nCheck the model";
                        for (String part : List.of(userPayload.substring(0, 20), userPayload.substring(20))) {
                            serverStdout.write((dev.turboism.sdk.json.Json.stringify(Map.of(
                                                    "jsonrpc",
                                                    "2.0",
                                                    "method",
                                                    "session/update",
                                                    "params",
                                                    Map.of(
                                                            "sessionId",
                                                            "hist-1",
                                                            "update",
                                                            Map.of(
                                                                    "sessionUpdate",
                                                                    "user_message_chunk",
                                                                    "content",
                                                                    Map.of("type", "text", "text", part)))))
                                            + "\n")
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        serverStdout.write((dev.turboism.sdk.json.Json.stringify(Map.of(
                                                "jsonrpc",
                                                "2.0",
                                                "method",
                                                "session/update",
                                                "params",
                                                Map.of(
                                                        "sessionId",
                                                        "hist-1",
                                                        "update",
                                                        Map.of(
                                                                "sessionUpdate",
                                                                "agent_message_chunk",
                                                                "content",
                                                                Map.of("type", "text", "text", "Checked model")))))
                                        + "\n")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        serverStdout.write((dev.turboism.sdk.json.Json.stringify(Map.of(
                                                "jsonrpc",
                                                "2.0",
                                                "id",
                                                req.get("id"),
                                                "result",
                                                Map.of("configOptions", List.of())))
                                        + "\n")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        serverStdout.flush();
                    }
                };
            }

            @Override
            public boolean isAlive() {
                return true;
            }

            @Override
            public void terminate(final Duration grace) {
                close();
            }

            @Override
            public void close() {
                try {
                    serverStdout.close();
                } catch (java.io.IOException ignored) {
                }
                try {
                    serverStderr.close();
                } catch (java.io.IOException ignored) {
                }
            }
        };
        try (AcpChatController controller = fixture.controller();
                AcpClient source = new AcpClient(transport, controller)) {
            setCapabilities(source, new AcpClient.AcpCapabilities(false, false, false, true, false, true, false));
            set(controller, "client", source);
            set(controller, "launchSpec", spec);
            set(controller, "activeHarnessId", "codex");
            set(controller, "mcpConnection", testMcpConnection());
            set(
                    controller,
                    "session",
                    new AcpSession(
                            "current-1",
                            List.of(),
                            new AcpClient.AcpCapabilities(false, false, false, true, false, true, false)));

            selectSessionNow(controller, "hist-1");
            fixture.view.awaitTimeline("agent:Checked model");
            flushUi();

            assertEquals(List.of("Check the model"), fixture.view.userMessages);
            assertEquals(List.of("clear", "config", "agent:Checked model", "transition"), fixture.view.timeline);
            assertEquals(beforeSwitch, index.sessions());
            assertEquals("hist-1", session(controller).sessionId());
        }
    }

    private final class Fixture {
        private final MemoryConfig config = new MemoryConfig();
        private final CapturingLogger logger = new CapturingLogger();
        private final RecordingView view = new RecordingView();
        private final java.util.concurrent.atomic.AtomicInteger uiCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        private boolean uiRejects;
        private dev.turboism.sdk.cubism.model.CubismModelAccess modelAccess =
                dev.turboism.sdk.cubism.model.CubismModelAccess.unavailable();
        private dev.turboism.sdk.task.PluginTaskScheduler taskScheduler =
                dev.turboism.sdk.task.PluginTaskScheduler.unavailable();
        private Optional<dev.turboism.sdk.mcp.McpHttpConnection> mcpConnection = Optional.empty();
        private final java.util.List<java.util.function.Consumer<Optional<dev.turboism.sdk.mcp.McpHttpConnection>>>
                mcpListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

        private void pushMcpConnection(final Optional<dev.turboism.sdk.mcp.McpHttpConnection> connection) {
            mcpConnection = connection;
            mcpListeners.forEach(listener -> listener.accept(connection));
        }

        private AcpChatController controller() {
            return controller(AcpClient::start);
        }

        private AcpChatController controller(final AcpChatController.ClientStarter clientStarter) {
            return controller(clientStarter, Duration.ofSeconds(25));
        }

        private AcpChatController controller(
                final AcpChatController.ClientStarter clientStarter, final Duration startTimeout) {
            return new AcpChatController(
                    context(), new AcpPluginSettings(config, logger), view, clientStarter, startTimeout);
        }

        private PluginContext context() {
            final PluginPaths paths = FakePluginPaths.of(
                    temporaryDirectory.resolve("data/dev.turboism.plugin.acp"),
                    temporaryDirectory.resolve("state/dev.turboism.plugin.acp"),
                    temporaryDirectory.resolve("cache/dev.turboism.plugin.acp"));
            final UiScheduler ui = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    uiCalls.incrementAndGet();
                    if (uiRejects) throw new IllegalStateException("test UI budget rejection");
                    work.run();
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    uiCalls.incrementAndGet();
                    if (uiRejects) throw new IllegalStateException("test UI budget rejection");
                    work.run();
                    return () -> {};
                }
            };
            return (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, arguments) -> switch (method.getName()) {
                        case "logger" -> logger;
                        case "paths" -> paths;
                        case "services" ->
                            dev.turboism.sdk.plugin.PluginServices.builder()
                                    .install(
                                            dev.turboism.sdk.mcp.McpConnectionService.class,
                                            new McpConnectionService() {
                                                @Override
                                                public Optional<dev.turboism.sdk.mcp.McpHttpConnection> current() {
                                                    return mcpConnection;
                                                }

                                                @Override
                                                public Registration publish(
                                                        final dev.turboism.sdk.mcp.McpHttpConnection connection) {
                                                    throw new UnsupportedOperationException("not used");
                                                }

                                                @Override
                                                public Registration subscribe(
                                                        final java.util.function.Consumer<
                                                                        Optional<
                                                                                dev.turboism.sdk.mcp.McpHttpConnection>>
                                                                listener) {
                                                    mcpListeners.add(listener);
                                                    listener.accept(mcpConnection);
                                                    return () -> mcpListeners.remove(listener);
                                                }
                                            })
                                    .fallback(dev.turboism.sdk.plugin.PluginServices.of((PluginContext) proxy))
                                    .build();
                        case "uiScheduler" -> ui;
                        case "cubism" ->
                            (dev.turboism.sdk.cubism.CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                                    dev.turboism.sdk.cubism.CubismFacade.class.getClassLoader(),
                                    new Class<?>[] {dev.turboism.sdk.cubism.CubismFacade.class},
                                    (facadeProxy, facadeMethod, facadeArgs) ->
                                            "model".equals(facadeMethod.getName()) ? modelAccess : null);
                        case "tasks" -> taskScheduler;
                        case "toString" -> "AcpChatControllerTestContext";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == (arguments == null ? null : arguments[0]);
                        default ->
                            throw new UnsupportedOperationException("unused PluginContext method: " + method.getName());
                    });
        }

        private void await(final CheckedCondition condition) throws Exception {
            for (int attempt = 0; attempt < 2000; attempt++) {
                if (condition.test()) return;
                Thread.sleep(1L);
            }
            assertTrue(condition.test(), "controller did not reach the expected state");
        }
    }
}
