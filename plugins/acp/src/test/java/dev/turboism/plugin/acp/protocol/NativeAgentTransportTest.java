package dev.turboism.plugin.acp.protocol;

import static dev.turboism.plugin.acp.protocol.NativeAgentTransport.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentProtocol;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.mcp.McpHttpConnection;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

final class NativeAgentTransportTest {
    @TempDir
    Path directory;

    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void acceptanceDoesNotCompletePromptAndStreamingIsNotDuplicated(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            var response = fixture.client.prompt(fixture.session.sessionId(), "hello");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            assertFalse(response.isDone(), "Native command ACK must not complete a conversation turn");
            fixture.raw.delta("answer");
            fixture.raw.full("answer");
            fixture.raw.finish(false);
            assertEquals("end_turn", response.get(2, TimeUnit.SECONDS));
            assertEquals("answer", fixture.text.toString());
            assertTrue(fixture.session.durableSessionsAvailable());
            assertFalse(fixture.session.capabilities().listSessions());
            if (protocol == AgentProtocol.PI) {
                assertEquals(List.of("/review"), fixture.client.commands(fixture.session.sessionId()));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void runtimeErrorsReachPromptCaller(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            var response = fixture.client.prompt(fixture.session.sessionId(), "hello");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.raw.finish(true);
            var error = assertThrows(ExecutionException.class, () -> response.get(2, TimeUnit.SECONDS));
            assertTrue(AcpClient.failureDetails(error).contains("provider failed"));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void cancellationWaitsForAuthoritativeEnd(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            var response = fixture.client.prompt(fixture.session.sessionId(), "hello");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.client.cancel(fixture.session.sessionId());
            assertTrue(fixture.raw.aborted.await(2, TimeUnit.SECONDS));
            assertFalse(response.isDone());
            fixture.raw.finish(false);
            assertEquals("cancelled", response.get(2, TimeUnit.SECONDS));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void permissionsUseExistingDecisionDialogAndRejectByDefault(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            fixture.client.prompt(fixture.session.sessionId(), "request permission");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.raw.askPermission();
            var decision = fixture.raw.permission.get(2, TimeUnit.SECONDS);
            var summary = fixture.permissionRequest.get(2, TimeUnit.SECONDS).details();
            assertFalse(summary.contains("<unavailable>"));
            if (protocol == AgentProtocol.PI) assertEquals("{\"message\":\"Run tool?\"}", summary);
            switch (protocol) {
                case CODEX ->
                    assertEquals("decline", object(decision.get("result")).get("decision"));
                case CLAUDE ->
                    assertEquals(
                            "deny",
                            object(object(decision.get("response")).get("response"))
                                    .get("behavior"));
                case PI -> assertEquals(false, decision.get("confirmed"));
                default -> fail();
            }
        }
    }

    @Test
    void persistentModeOverridesOnlyTheSelectedCodexEffort() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            final String id = fixture.session.sessionId();
            for (String state : List.of("on", "off")) {
                fixture.client
                        .setConfigOption(id, "codex_persistent", state)
                        .result()
                        .get(2, TimeUnit.SECONDS);
                final var turn = fixture.client.prompt(id, "work");
                assertEquals(
                        "on".equals(state) ? "persistent" : "high",
                        object(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS).get("params"))
                                .get("effort"));
                fixture.raw.finish(false);
                assertEquals("end_turn", turn.get(2, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void automaticApprovalRoutesCodexRequestsToAcpWithoutChangingManualPolicy() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            final String id = fixture.session.sessionId();
            fixture.client.setConfigOption(id, "permissions", "never").result().get(2, TimeUnit.SECONDS);
            var automatic = fixture.client.prompt(id, "automatic", List.of(), true);
            assertEquals(
                    "on-request",
                    object(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS).get("params"))
                            .get("approvalPolicy"));
            fixture.raw.finish(false);
            assertEquals("end_turn", automatic.get(2, TimeUnit.SECONDS));
            var manual = fixture.client.prompt(id, "manual");
            assertEquals(
                    "never",
                    object(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS).get("params"))
                            .get("approvalPolicy"));
            fixture.raw.finish(false);
            assertEquals("end_turn", manual.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void codexLateCompletionAndOutputCannotEndOrPolluteNextTurn() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            var first = fixture.client.prompt(fixture.session.sessionId(), "first");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.finish(false);
            assertEquals("end_turn", first.get(2, TimeUnit.SECONDS));
            var second = fixture.client.prompt(fixture.session.sessionId(), "second");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.codexEvent("turn/started", "thread-1", "turn-1", Map.of());
            fixture.raw.codexEvent(
                    "item/agentMessage/delta", "thread-1", "turn-1", Map.of("itemId", "old", "delta", "old"));
            fixture.raw.codexEvent("turn/completed", "thread-1", "turn-1", Map.of("status", "completed"));
            fixture.raw.delta("current");
            assertEquals("current", fixture.chunks.poll(2, TimeUnit.SECONDS));
            assertFalse(second.isDone(), "A late completion must not terminate another turn");
            fixture.client.cancel(fixture.session.sessionId());
            assertEquals(
                    "turn-2", fixture.raw.interrupts.poll(2, TimeUnit.SECONDS).get("turnId"));
            fixture.raw.finish(false);
            assertEquals("cancelled", second.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void codexCancellationBeforeStartAckWaitsForItsAuthoritativeTurnId() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            fixture.raw.deferCodexStart = true;
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "start slowly");
            var request = fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS);
            assertNotNull(request);
            fixture.client.cancel(fixture.session.sessionId());
            fixture.raw.codexEvent("turn/started", "thread-1", "stale-turn", Map.of());
            fixture.raw.emit(Map.of(
                    "id",
                    "stale-approval",
                    "method",
                    "item/commandExecution/requestApproval",
                    "params",
                    Map.of("threadId", "thread-1", "turnId", "stale-turn", "itemId", "old", "command", "old")));
            fixture.raw.emit(Map.of("id", request.get("id"), "result", Map.of("turn", Map.of("id", "turn-1"))));
            assertEquals(
                    "turn-1", fixture.raw.interrupts.poll(2, TimeUnit.SECONDS).get("turnId"));
            assertFalse(prompt.isDone(), "Interrupt ACK is not a terminal turn event");
            assertEquals(
                    "decline",
                    object(fixture.raw.permission.get(2, TimeUnit.SECONDS).get("result"))
                            .get("decision"));
            assertFalse(fixture.permissionRequest.isDone(), "Old approvals must not reach the permission UI");
            fixture.raw.finish(false);
            assertEquals("cancelled", prompt.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void codexRejectsForeignThreadApprovalWithoutDisplayingIt() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "active");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "id",
                    "foreign",
                    "method",
                    "item/commandExecution/requestApproval",
                    "params",
                    Map.of(
                            "threadId",
                            "foreign-thread",
                            "turnId",
                            "turn-1",
                            "itemId",
                            "foreign",
                            "command",
                            "foreign")));
            assertEquals(
                    "decline",
                    object(fixture.raw.permission.get(2, TimeUnit.SECONDS).get("result"))
                            .get("decision"));
            assertFalse(fixture.permissionRequest.isDone());
            fixture.raw.finish(false);
            assertEquals("end_turn", prompt.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void codexReplaysEventsBeforeStartAckInOrderWithoutDuplicateText() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            fixture.raw.deferCodexStart = true;
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "slow ack");
            var request = fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS);
            assertNotNull(request);
            fixture.raw.delta("buffered");
            fixture.raw.full("buffered");
            fixture.raw.finish(false);
            fixture.raw.emit(Map.of("id", request.get("id"), "result", Map.of("turn", Map.of("id", "turn-1"))));
            assertEquals("end_turn", prompt.get(2, TimeUnit.SECONDS));
            assertEquals("buffered", fixture.text.toString());
        }
    }

    @Test
    void codexLateAllowAfterTurnCompletionOrCancellationIsDenied() throws Exception {
        for (boolean cancel : List.of(false, true)) {
            try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
                fixture.connect();
                fixture.permissionAnswer = new CompletableFuture<>();
                var first = fixture.client.prompt(fixture.session.sessionId(), "permission");
                assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
                fixture.raw.askPermission();
                fixture.permissionRequest.get(2, TimeUnit.SECONDS);
                if (cancel) {
                    fixture.client.cancel(fixture.session.sessionId());
                    assertNotNull(fixture.raw.interrupts.poll(2, TimeUnit.SECONDS));
                } else {
                    fixture.raw.finish(false);
                    assertEquals("end_turn", first.get(2, TimeUnit.SECONDS));
                    fixture.client.prompt(fixture.session.sessionId(), "next turn");
                    assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
                }
                fixture.permissionAnswer.complete(AcpListener.PermissionDecision.ALLOW_ONCE);
                assertEquals(
                        "decline",
                        object(fixture.raw.permission.get(2, TimeUnit.SECONDS).get("result"))
                                .get("decision"));
                fixture.raw.finish(false);
                if (cancel) assertEquals("cancelled", first.get(2, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void codexMissingStartIdentityRequiresReconnect() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            fixture.raw.deferCodexStart = true;
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "unknown identity");
            var request = fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS);
            assertNotNull(request);
            fixture.raw.emit(Map.of("id", request.get("id"), "result", Map.of("turn", Map.of())));
            var error = assertThrows(ExecutionException.class, () -> prompt.get(2, TimeUnit.SECONDS));
            assertTrue(AcpClient.failureDetails(error).contains("reconnect"));
            var next = fixture.client.prompt(fixture.session.sessionId(), "do not replay");
            assertThrows(ExecutionException.class, () -> next.get(2, TimeUnit.SECONDS));
            assertTrue(fixture.raw.turnStarts.isEmpty());
        }
    }

    @Test
    void codexPendingIdentityBudgetsFailClosed() throws Exception {
        for (boolean bytes : List.of(false, true)) {
            try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
                fixture.connect();
                fixture.raw.deferCodexStart = true;
                var prompt = fixture.client.prompt(fixture.session.sessionId(), "bounded start");
                assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
                if (bytes) fixture.raw.delta("x".repeat(NativeCodexProvider.MAX_PENDING_START_BYTES));
                else for (int i = 0; i <= NativeCodexProvider.MAX_PENDING_START_EVENTS; i++) fixture.raw.delta("x");
                var error = assertThrows(ExecutionException.class, () -> prompt.get(2, TimeUnit.SECONDS));
                assertTrue(AcpClient.failureDetails(error).contains("budget"));
                assertTrue(fixture.text.isEmpty());
            }
        }
    }

    @Test
    void codexLateInterruptFailureCannotFailNextTurnAndCancelIsSentOnce() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            fixture.raw.deferCodexInterrupt = true;
            var first = fixture.client.prompt(fixture.session.sessionId(), "first");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.client.cancel(fixture.session.sessionId());
            var interrupt = fixture.raw.interruptRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(interrupt);
            fixture.client.cancel(fixture.session.sessionId());
            fixture.raw.finish(false);
            assertEquals("cancelled", first.get(2, TimeUnit.SECONDS));
            var second = fixture.client.prompt(fixture.session.sessionId(), "next");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "id", interrupt.get("id"), "error", Map.of("code", -32000, "message", "old interrupt failed")));
            fixture.raw.delta("still active");
            assertEquals("still active", fixture.chunks.poll(2, TimeUnit.SECONDS));
            assertFalse(second.isDone());
            assertTrue(fixture.raw.interruptRequests.isEmpty(), "Repeated cancel must not send another interrupt");
            fixture.raw.finish(false);
            assertEquals("end_turn", second.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void codexUnownedErrorsAndItemsCannotPolluteActiveTurn() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "current");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.codexEvent(
                    "error", "thread-1", "old", Map.of("willRetry", false, "error", Map.of("message", "old failure")));
            fixture.raw.codexEvent(
                    "item/completed",
                    "thread-1",
                    "old",
                    Map.of("item", Map.of("id", "stale", "type", "mcpToolCall", "result", "old tool result")));
            fixture.raw.emit(Map.of(
                    "method", "item/agentMessage/delta", "params", Map.of("threadId", "thread-1", "delta", "unowned")));
            fixture.raw.codexEvent(
                    "error", "thread-1", "turn-1", Map.of("willRetry", true, "error", Map.of("message", "retrying")));
            fixture.raw.delta("current");
            assertEquals("current", fixture.chunks.poll(2, TimeUnit.SECONDS));
            assertFalse(prompt.isDone());
            assertTrue(fixture.toolOutput.isEmpty());
            fixture.raw.finish(false);
            assertEquals("end_turn", prompt.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void codexFailedStartOrInterruptRequiresReconciliationWithoutReplay() throws Exception {
        for (boolean interrupt : List.of(false, true)) {
            try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
                fixture.connect();
                fixture.raw.deferCodexStart = !interrupt;
                fixture.raw.deferCodexInterrupt = interrupt;
                var prompt = fixture.client.prompt(fixture.session.sessionId(), "uncertain request");
                var start = fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS);
                assertNotNull(start);
                Map<String, Object> request = start;
                if (interrupt) {
                    fixture.client.cancel(fixture.session.sessionId());
                    request = fixture.raw.interruptRequests.poll(2, TimeUnit.SECONDS);
                    assertNotNull(request);
                }
                fixture.raw.emit(
                        Map.of("id", request.get("id"), "error", Map.of("code", -32000, "message", "request failed")));
                var error = assertThrows(ExecutionException.class, () -> prompt.get(2, TimeUnit.SECONDS));
                assertTrue(AcpClient.failureDetails(error).contains("reconcile host operations"));
                var next = fixture.client.prompt(fixture.session.sessionId(), "do not replay");
                assertThrows(ExecutionException.class, () -> next.get(2, TimeUnit.SECONDS));
                assertTrue(fixture.raw.turnStarts.isEmpty());
            }
        }
    }

    @Test
    void codexUnknownTerminalStatusDoesNotClaimSuccess() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "current");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.codexEvent("turn/completed", "thread-1", "turn-1", Map.of("status", "future-status"));
            var error = assertThrows(ExecutionException.class, () -> prompt.get(2, TimeUnit.SECONDS));
            assertTrue(AcpClient.failureDetails(error).contains("unknown terminal status"));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void nativeLaunchAndMcpAreBundledAndTemporaryFilesAreRemoved(AgentProtocol protocol) throws Exception {
        Fixture fixture = new Fixture(protocol);
        fixture.connect();
        var command = fixture.spec.get().command();
        assertFalse(command.stream().anyMatch(arg -> arg.endsWith("-acp")));
        if (protocol == AgentProtocol.CODEX) {
            assertEquals(List.of("original", "app-server"), command);
            assertTrue(fixture.raw.threadParams.containsKey("config"));
            assertFalse(fixture.raw.threadParams.containsKey("ephemeral"));
        } else {
            int config = command.indexOf("--mcp-config");
            Path configFile = protocol == AgentProtocol.PI
                    ? Path.of(fixture.spec.get().environment().get("TURBOISM_PI_MCP_CONFIG"))
                    : Path.of(command.get(config + 1));
            assertTrue(Files.readString(configFile).contains("127.0.0.1:43123"));
            if (protocol == AgentProtocol.PI)
                assertTrue(Files.exists(Path.of(command.get(command.indexOf("--extension") + 1))));
        }
        fixture.close();
        assertFalse(fixture.raw.isAlive());
        try (var files = Files.list(directory)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().startsWith("native-agent-")));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void resumeUsesTheSameNativeContextAndReplacesPreviousProcess(AgentProtocol protocol) throws Exception {
        final var processes = new java.util.concurrent.CopyOnWriteArrayList<FakeCli>();
        final var specs = new java.util.concurrent.CopyOnWriteArrayList<AgentLaunchSpec>();
        final var transport = new NativeAgentTransport(
                new AgentLaunchSpec(List.of("original"), directory, Map.of(), protocol), launch -> {
                    final var process = new FakeCli(protocol);
                    processes.add(process);
                    specs.add(launch);
                    return process;
                });
        try (AcpClient client = new AcpClient(transport, new AcpListener() {})) {
            client.initialize(TIMEOUT);
            final var mcp = new McpHttpConnection(URI.create("http://127.0.0.1:43123/mcp"), "2025-11-25");
            final var first = client.newSession(directory, mcp, TIMEOUT);
            final var restored = client.resumeSession(first.sessionId(), directory, mcp, TIMEOUT);
            assertEquals(first.sessionId(), restored.sessionId());
            assertEquals(2, processes.size());
            assertFalse(processes.get(0).isAlive());
            switch (protocol) {
                case CODEX ->
                    assertEquals(
                            first.sessionId(), processes.get(1).threadParams.get("threadId"));
                case CLAUDE -> assertTrue(specs.get(1).command().contains("--resume"));
                case PI ->
                    assertEquals(
                            specs.get(0).command().get(specs.get(0).command().indexOf("--session") + 1),
                            specs.get(1).command().get(specs.get(1).command().indexOf("--session") + 1));
                default -> fail();
            }
        }
        assertFalse(processes.get(1).isAlive());
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void toolImagesReachImageListenerWithoutBase64ChatText(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            var response = fixture.client.prompt(fixture.session.sessionId(), "render");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            var pixels = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            pixels.setRGB(0, 0, 0xffff0000);
            var bytes = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(pixels, "png", bytes);
            String encoded = Base64.getEncoder().encodeToString(bytes.toByteArray());
            fixture.raw.toolImage(encoded);
            fixture.raw.finish(false);
            assertEquals("end_turn", response.get(2, TimeUnit.SECONDS));
            var image = fixture.images.get(2, TimeUnit.SECONDS);
            assertEquals(encoded, image.data());
            assertTrue(image.name().contains("capture=native-capture-7"), image.name());
            assertTrue(image.name().contains("doc=native-doc"), image.name());
            assertTrue(image.name().contains("revision=7"), image.name());
            assertNotNull(image.preview(), "The UI must be able to decode the returned pixels");
            assertTrue(fixture.toolOutput.toString().contains("revision"));
            assertFalse(fixture.toolOutput.toString().contains(encoded));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CLAUDE", "PI"})
    void idlessNativeLatePermissionCannotAuthorizeAfterCompletionOrCancel(AgentProtocol protocol) throws Exception {
        for (boolean cancel : List.of(false, true)) {
            try (Fixture fixture = new Fixture(protocol)) {
                fixture.connect();
                fixture.permissionAnswer = new CompletableFuture<>();
                var first = fixture.client.prompt(fixture.session.sessionId(), "permission");
                assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
                fixture.raw.askPermission();
                fixture.permissionRequest.get(2, TimeUnit.SECONDS);
                if (cancel) {
                    fixture.client.cancel(fixture.session.sessionId());
                    assertTrue(fixture.raw.aborted.await(2, TimeUnit.SECONDS));
                } else {
                    fixture.raw.finish(false);
                    assertEquals("end_turn", first.get(2, TimeUnit.SECONDS));
                    fixture.client.prompt(fixture.session.sessionId(), "next");
                    assertNotNull(fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS));
                    assertNotNull(fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS));
                }
                fixture.permissionAnswer.complete(AcpListener.PermissionDecision.ALLOW_ONCE);
                var decision = fixture.raw.permission.get(2, TimeUnit.SECONDS);
                if (protocol == AgentProtocol.PI) assertEquals(false, decision.get("confirmed"));
                else
                    assertEquals(
                            "deny",
                            object(object(decision.get("response")).get("response"))
                                    .get("behavior"));
                fixture.raw.finish(false);
                if (cancel) assertEquals("cancelled", first.get(2, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void piLateHandledAckCannotFinishAnotherPrompt() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.connect();
            fixture.raw.deferPiPrompt = true;
            var first = fixture.client.prompt(fixture.session.sessionId(), "first");
            var request = fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(request);
            fixture.raw.finish(false);
            assertEquals("end_turn", first.get(2, TimeUnit.SECONDS));
            var second = fixture.client.prompt(fixture.session.sessionId(), "second");
            var secondRequest = fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(secondRequest);
            fixture.raw.emit(Map.of(
                    "id",
                    request.get("id"),
                    "type",
                    "response",
                    "success",
                    true,
                    "data",
                    Map.of("disposition", "handled")));
            fixture.raw.delta("active");
            assertEquals("active", fixture.chunks.poll(2, TimeUnit.SECONDS));
            assertFalse(second.isDone());
            fixture.raw.emit(Map.of(
                    "id",
                    secondRequest.get("id"),
                    "type",
                    "response",
                    "success",
                    true,
                    "data",
                    Map.of("disposition", "started")));
            fixture.raw.finish(false);
            assertEquals("end_turn", second.get(2, TimeUnit.SECONDS));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CLAUDE", "PI"})
    void idlessNativeLateCancelFailureCannotAffectNextPrompt(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            fixture.raw.deferNativeCancel = true;
            var first = fixture.client.prompt(fixture.session.sessionId(), "first");
            assertNotNull(fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS));
            fixture.client.cancel(fixture.session.sessionId());
            var cancel = fixture.raw.cancelRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(cancel);
            fixture.client.cancel(fixture.session.sessionId());
            fixture.raw.finish(false);
            assertEquals("cancelled", first.get(2, TimeUnit.SECONDS));
            var second = fixture.client.prompt(fixture.session.sessionId(), "next");
            assertNotNull(fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS));
            fixture.raw.failCancel(cancel);
            fixture.raw.delta("current");
            assertEquals("current", fixture.chunks.poll(2, TimeUnit.SECONDS));
            assertFalse(second.isDone());
            assertTrue(fixture.raw.cancelRequests.isEmpty());
            fixture.raw.finish(false);
            assertEquals("end_turn", second.get(2, TimeUnit.SECONDS));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CLAUDE", "PI"})
    void idlessNativeCancelFailureRequiresReconnectWithoutReplay(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            fixture.raw.deferNativeCancel = true;
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "current");
            assertNotNull(fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS));
            fixture.client.cancel(fixture.session.sessionId());
            var cancel = fixture.raw.cancelRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(cancel);
            fixture.raw.failCancel(cancel);
            var failure = assertThrows(ExecutionException.class, () -> prompt.get(2, TimeUnit.SECONDS));
            assertTrue(AcpClient.failureDetails(failure).contains("reconcile host operations"));
            var next = fixture.client.prompt(fixture.session.sessionId(), "no replay");
            assertThrows(ExecutionException.class, () -> next.get(2, TimeUnit.SECONDS));
            assertTrue(fixture.raw.promptRequests.isEmpty());
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CLAUDE", "PI"})
    void idlessNativeIdleOutputAndPermissionAreNotForwarded(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            fixture.client.cancel(fixture.session.sessionId());
            fixture.raw.delta("idle");
            fixture.raw.full("idle");
            fixture.raw.askPermission();
            var decision = fixture.raw.permission.get(2, TimeUnit.SECONDS);
            if (protocol == AgentProtocol.PI) assertEquals(false, decision.get("confirmed"));
            else
                assertEquals(
                        "deny",
                        object(object(decision.get("response")).get("response")).get("behavior"));
            assertFalse(fixture.permissionRequest.isDone());
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "current");
            assertNotNull(fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS));
            fixture.raw.delta("current");
            assertEquals("current", fixture.chunks.poll(2, TimeUnit.SECONDS));
            assertTrue(fixture.raw.cancelRequests.isEmpty(), "Idle cancel must not target the next prompt");
            fixture.raw.finish(false);
            assertEquals("end_turn", prompt.get(2, TimeUnit.SECONDS));
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = AgentProtocol.class,
            names = {"CODEX", "CLAUDE", "PI"})
    void currentNativePermissionCanStillBeAllowed(AgentProtocol protocol) throws Exception {
        try (Fixture fixture = new Fixture(protocol)) {
            fixture.connect();
            fixture.permissionAnswer = CompletableFuture.completedFuture(AcpListener.PermissionDecision.ALLOW_ONCE);
            var prompt = fixture.client.prompt(fixture.session.sessionId(), "allowed");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.raw.askPermission();
            var decision = fixture.raw.permission.get(2, TimeUnit.SECONDS);
            switch (protocol) {
                case CODEX ->
                    assertEquals("accept", object(decision.get("result")).get("decision"));
                case CLAUDE ->
                    assertEquals(
                            "allow",
                            object(object(decision.get("response")).get("response"))
                                    .get("behavior"));
                case PI -> assertEquals(true, decision.get("confirmed"));
                default -> fail();
            }
            fixture.raw.finish(false);
            assertEquals("end_turn", prompt.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void piCurrentHandledPromptDoesNotWaitForAgentTerminal() throws Exception {
        for (var data : List.of(Map.of("disposition", "handled"), Map.of("agentInvoked", false))) {
            try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
                fixture.connect();
                fixture.raw.deferPiPrompt = true;
                var prompt = fixture.client.prompt(fixture.session.sessionId(), "handled by extension");
                var request = fixture.raw.promptRequests.poll(2, TimeUnit.SECONDS);
                assertNotNull(request);
                fixture.raw.emit(Map.of("id", request.get("id"), "type", "response", "success", true, "data", data));
                assertEquals("end_turn", prompt.get(2, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void piRequiresSettledBoundaryAndRejectsImagesForUnverifiedModel() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.connect();
            var image = AcpAttachment.receivedImage("image/png", "cGl4ZWxz");
            var rejected = fixture.client.prompt(fixture.session.sessionId(), "inspect", List.of(image));
            var failure = assertThrows(ExecutionException.class, () -> rejected.get(2, TimeUnit.SECONDS));
            assertTrue(AcpClient.failureDetails(failure).contains("vision model"));
            assertEquals(1L, fixture.raw.accepted.getCount(), "Rejected image must not be dispatched");
            var response = fixture.client.prompt(fixture.session.sessionId(), "text only");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of("type", "agent_end", "willRetry", false));
            // A subsequent RPC ACK is a deterministic reader barrier, not a turn terminal.
            fixture.client.cancel(fixture.session.sessionId());
            assertTrue(fixture.raw.aborted.await(2, TimeUnit.SECONDS));
            assertFalse(response.isDone());
            fixture.raw.emit(Map.of("type", "agent_settled"));
            assertEquals("cancelled", response.get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void piAdvertisesThinkingLevelsAndAppliesTheSelectedLevel() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.connect();
            final AcpConfigOption thinking = fixture.session.option("thinking");
            assertNotNull(thinking, "A reasoning model must expose its thinking levels");
            assertEquals("Thinking", thinking.name());
            assertEquals("medium", thinking.currentValue());
            assertEquals(
                    List.of("off", "low", "medium", "high"),
                    thinking.choices().stream()
                            .map(AcpConfigOption.Choice::value)
                            .toList());
            assertEquals("High", thinking.choices().get(3).name());

            final List<AcpConfigOption> updated = fixture.client
                    .setConfigOption(fixture.session.sessionId(), "thinking", "high")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            assertEquals("high", fixture.raw.piThinkingLevel);
            assertEquals(
                    "high",
                    updated.stream()
                            .filter(option -> option.id().equals("thinking"))
                            .findFirst()
                            .orElseThrow()
                            .currentValue());

            final CompletableFuture<String> turn = fixture.client.prompt(fixture.session.sessionId(), "work");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            final List<AcpConfigOption> midTurnUpdated = fixture.client
                    .setConfigOption(fixture.session.sessionId(), "thinking", "low")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            assertEquals("low", fixture.raw.piThinkingLevel);
            assertEquals(
                    "low",
                    midTurnUpdated.stream()
                            .filter(option -> option.id().equals("thinking"))
                            .findFirst()
                            .orElseThrow()
                            .currentValue());
            fixture.raw.emit(Map.of("type", "agent_settled"));
            assertEquals("end_turn", turn.get(2, TimeUnit.SECONDS));
        }
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.raw.piThinkingLevels = List.of("off");
            fixture.connect();
            assertNull(fixture.session.option("thinking"), "A model without reasoning support hides the option");
        }
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.raw.failPiThinkingLevelsRpc = true;
            final Map<String, Object> levelMap = new LinkedHashMap<>();
            levelMap.put("off", "none");
            levelMap.put("minimal", null);
            levelMap.put("low", "low");
            levelMap.put("medium", null);
            levelMap.put("high", "high");
            levelMap.put("xhigh", null);
            levelMap.put("max", "max");
            fixture.raw.piModelMetadata = Map.of(
                    "provider", "local",
                    "id", "model-a",
                    "name", "Model A",
                    "reasoning", true,
                    "thinkingLevelMap", levelMap);
            fixture.raw.piThinkingLevel = "medium";
            fixture.connect();
            final AcpConfigOption thinking = fixture.session.option("thinking");
            assertNotNull(thinking, "Model metadata must populate thinking levels when RPC discovery is absent");
            assertEquals(
                    List.of("off", "low", "high", "max"),
                    thinking.choices().stream()
                            .map(AcpConfigOption.Choice::value)
                            .toList());
            assertEquals("high", thinking.currentValue(), "Default clamps upward from medium to high");
        }
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.raw.failPiThinkingLevelsRpc = true;
            fixture.raw.piModelMetadata = Map.of(
                    "provider", "local",
                    "id", "model-a",
                    "name", "Model A",
                    "reasoning", true);
            fixture.raw.piThinkingLevel = "low";
            fixture.connect();
            final AcpConfigOption thinking = fixture.session.option("thinking");
            assertNotNull(thinking, "Reasoning model without thinkingLevelMap exposes standard Pi levels");
            assertEquals(
                    List.of("off", "minimal", "low", "medium", "high"),
                    thinking.choices().stream()
                            .map(AcpConfigOption.Choice::value)
                            .toList());
            assertEquals("low", thinking.currentValue());
        }
    }

    @Test
    void nativePermissionSlotsRetireWithoutAnyClientReply() throws Exception {
        try (var transport = new NativeAgentTransport(
                        new AgentLaunchSpec(List.of("unused"), directory, Map.of(), AgentProtocol.PI));
                var output = new BufferedReader(new InputStreamReader(transport.stdout(), StandardCharsets.UTF_8))) {
            transport.sessionId("local-test-session");
            for (int i = 0; i < 12; i++) {
                var scope = new CompletableFuture<String>();
                var replies = new java.util.concurrent.CopyOnWriteArrayList<Boolean>();
                transport.permission(scope, "tool", "edit", "call-" + i, Map.of(), replies::add);
                assertTrue(replies.isEmpty(), "A retired prompt must not consume one of the eight slots");
                var request = object(Json.parseObject(output.readLine().getBytes(StandardCharsets.UTF_8)));
                assertEquals("session/request_permission", request.get("method"));
                if (i % 2 == 0) transport.cancelPermissions(scope);
                scope.complete("end_turn");
                transport.cancelPermissions(scope);
                assertEquals(List.of(false), replies, "Cancellation/terminal must answer exactly once");
            }
        }
    }

    /**
     * Guards the bulk-write path.
     *
     * <p>A prompt arrives as large caller chunks that split frames at arbitrary offsets. Every
     * complete frame must reach the dispatcher exactly once, and the dispatcher answers each unknown
     * request, so the reply count proves the framing.</p>
     */
    @Test
    void bulkWriteSplitsFramesOnNewlinesAcrossChunkBoundaries() throws Exception {
        try (var transport = new NativeAgentTransport(
                new AgentLaunchSpec(List.of("unused"), directory, Map.of(), AgentProtocol.PI))) {
            final var input = transport.stdin();
            final byte[] first = "{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"method\":\"session/cancel\"}\n"
                    .getBytes(StandardCharsets.UTF_8);
            final byte[] second = "{\"jsonrpc\":\"2.0\",\"id\":\"b\",\"method\":\"session/cancel\"}\n"
                    .getBytes(StandardCharsets.UTF_8);
            // One chunk ends mid-frame, the next chunk closes two frames, and the last chunk is empty.
            final byte[] chunk = new byte[first.length / 2];
            System.arraycopy(first, 0, chunk, 0, chunk.length);
            input.write(chunk, 0, chunk.length);
            final byte[] remainder = new byte[(first.length - chunk.length) + second.length];
            System.arraycopy(first, chunk.length, remainder, 0, first.length - chunk.length);
            System.arraycopy(second, 0, remainder, first.length - chunk.length, second.length);
            input.write(remainder, 0, remainder.length);
            input.write(new byte[0], 0, 0);
            input.flush();

            try (var replies = new java.io.BufferedReader(
                    new java.io.InputStreamReader(transport.stdout(), StandardCharsets.UTF_8))) {
                final var ids = new java.util.ArrayList<Object>();
                for (int index = 0; index < 2; index++) {
                    final String reply = replies.readLine();
                    assertNotNull(reply, "bulk write lost a frame");
                    ids.add(object(Json.parseObject(reply.getBytes(StandardCharsets.UTF_8)))
                            .get("id"));
                }
                assertEquals(List.of("a", "b"), ids, "bulk write must preserve frame order");
            }
        }
    }

    @Test
    void protocolSelectionSupportsWindowsShimsAndAcpFallback() {
        for (String name : List.of("codex", "codex.exe", "codex.cmd", "codex.bat"))
            assertEquals(
                    AgentProtocol.CODEX,
                    AgentProtocol.forExecutable(AgentCatalog.profile("codex").orElseThrow(), Path.of(name)));
        assertEquals(
                AgentProtocol.ACP,
                AgentProtocol.forExecutable(AgentCatalog.profile("codex").orElseThrow(), Path.of("codex-acp.cmd")));
    }

    @Test
    void resumeReplaysPersistedConversationForCodexPiAndClaude() throws Exception {
        // Codex: thread/resume turns
        final var codexUser = new CopyOnWriteArrayList<String>();
        final var codexAgent = new CopyOnWriteArrayList<String>();
        final var codexTools = new CopyOnWriteArrayList<String>();
        final var codexTransport = new NativeAgentTransport(
                new AgentLaunchSpec(List.of("codex"), directory, Map.of(), AgentProtocol.CODEX), launch -> {
                    final var process = new FakeCli(AgentProtocol.CODEX);
                    process.resumedTurns = List.of(Map.of(
                            "id",
                            "turn-1",
                            "items",
                            List.of(
                                    Map.of(
                                            "type",
                                            "userMessage",
                                            "content",
                                            List.of(Map.of("type", "text", "text", "Hello Codex"))),
                                    Map.of(
                                            "type",
                                            "mcpToolCall",
                                            "id",
                                            "call-1",
                                            "tool",
                                            "inspect",
                                            "status",
                                            "completed",
                                            "arguments",
                                            Map.of("id", "m1"),
                                            "result",
                                            "ok"),
                                    Map.of("type", "agentMessage", "text", "Codex reply"))));
                    return process;
                });
        try (AcpClient client = new AcpClient(codexTransport, new AcpListener() {
            @Override
            public void userText(AcpClient source, String sessionId, String text) {
                codexUser.add(text);
            }

            @Override
            public void agentText(AcpClient source, String sessionId, String text) {
                codexAgent.add(text);
            }

            @Override
            public void toolCallUpdate(
                    AcpClient source, String sessionId, String toolCallId, String status, String content) {
                codexTools.add(toolCallId + ":" + status + ":" + content);
            }
        })) {
            client.initialize(TIMEOUT);
            client.resumeSession("thread-1", directory, mcpConnection(), TIMEOUT);
            assertEquals(List.of("Hello Codex"), codexUser);
            assertEquals(List.of("Codex reply"), codexAgent);
            assertEquals(1, codexTools.size());
            assertTrue(codexTools.get(0).endsWith(":completed:ok"));
        }

        // Pi: get_messages RPC replay
        final var piUser = new CopyOnWriteArrayList<String>();
        final var piThought = new CopyOnWriteArrayList<String>();
        final var piAgent = new CopyOnWriteArrayList<String>();
        final var piTools = new CopyOnWriteArrayList<String>();
        final var piTransport = new NativeAgentTransport(
                new AgentLaunchSpec(List.of("pi"), directory, Map.of(), AgentProtocol.PI), launch -> {
                    final var process = new FakeCli(AgentProtocol.PI);
                    process.piMessages = List.of(
                            Map.of("role", "user", "content", "Hello Pi"),
                            Map.of(
                                    "role",
                                    "assistant",
                                    "content",
                                    List.of(
                                            Map.of("type", "thinking", "thinking", "Checking"),
                                            Map.of(
                                                    "type",
                                                    "toolCall",
                                                    "id",
                                                    "pi-call-1",
                                                    "name",
                                                    "read",
                                                    "arguments",
                                                    Map.of("path", "a.txt")))),
                            Map.of(
                                    "role",
                                    "toolResult",
                                    "toolCallId",
                                    "pi-call-1",
                                    "toolName",
                                    "read",
                                    "isError",
                                    false,
                                    "content",
                                    List.of(Map.of("type", "text", "text", "contents"))),
                            Map.of(
                                    "role",
                                    "assistant",
                                    "content",
                                    List.of(Map.of("type", "text", "text", "Pi reply"))));
                    return process;
                });
        try (AcpClient client = new AcpClient(piTransport, new AcpListener() {
            @Override
            public void userText(AcpClient source, String sessionId, String text) {
                piUser.add(text);
            }

            @Override
            public void agentThought(AcpClient source, String sessionId, String text) {
                piThought.add(text);
            }

            @Override
            public void agentText(AcpClient source, String sessionId, String text) {
                piAgent.add(text);
            }

            @Override
            public void toolCallUpdate(
                    AcpClient source, String sessionId, String toolCallId, String status, String content) {
                piTools.add(toolCallId + ":" + status + ":" + content);
            }
        })) {
            client.initialize(TIMEOUT);
            client.resumeSession("pi-sess-1", directory, mcpConnection(), TIMEOUT);
            assertEquals(List.of("Hello Pi"), piUser);
            assertEquals(List.of("Checking"), piThought);
            assertEquals(List.of("Pi reply"), piAgent);
            assertEquals(1, piTools.size());
            assertTrue(piTools.get(0).endsWith(":completed:contents"));
        }

        // Claude: persisted JSONL transcript replay
        final Path claudeConfig = directory.resolve("claude-config");
        final Path projectDir = claudeConfig.resolve("projects").resolve("test-proj");
        Files.createDirectories(projectDir);
        Files.writeString(
                projectDir.resolve("claude-sess-1.jsonl"),
                String.join(
                                "\n",
                                Json.stringify(Map.of(
                                        "type", "user", "message", Map.of("role", "user", "content", "Hello Claude"))),
                                Json.stringify(Map.of(
                                        "type",
                                        "assistant",
                                        "message",
                                        Map.of(
                                                "role",
                                                "assistant",
                                                "content",
                                                List.of(
                                                        Map.of("type", "thinking", "thinking", "Thinking"),
                                                        Map.of("type", "text", "text", "Claude reply"))))))
                        + "\n");
        final var claudeUser = new CopyOnWriteArrayList<String>();
        final var claudeThought = new CopyOnWriteArrayList<String>();
        final var claudeAgent = new CopyOnWriteArrayList<String>();
        final var claudeTransport = new NativeAgentTransport(
                new AgentLaunchSpec(
                        List.of("claude"),
                        directory,
                        Map.of("CLAUDE_CONFIG_DIR", claudeConfig.toString()),
                        AgentProtocol.CLAUDE),
                launch -> new FakeCli(AgentProtocol.CLAUDE));
        try (AcpClient client = new AcpClient(claudeTransport, new AcpListener() {
            @Override
            public void userText(AcpClient source, String sessionId, String text) {
                claudeUser.add(text);
            }

            @Override
            public void agentThought(AcpClient source, String sessionId, String text) {
                claudeThought.add(text);
            }

            @Override
            public void agentText(AcpClient source, String sessionId, String text) {
                claudeAgent.add(text);
            }
        })) {
            client.initialize(TIMEOUT);
            client.resumeSession("claude-sess-1", directory, mcpConnection(), TIMEOUT);
            assertEquals(List.of("Hello Claude"), claudeUser);
            assertEquals(List.of("Thinking"), claudeThought);
            assertEquals(List.of("Claude reply"), claudeAgent);
        }
    }

    @Test
    void questionToolsWorkAcrossClaudeCodexAndPi() throws Exception {
        // Claude: AskUserQuestion routes via question handler and returns answers keyed by question text.
        try (Fixture fixture = new Fixture(AgentProtocol.CLAUDE)) {
            fixture.connect();
            fixture.questionResponder = req -> new AcpQuestion.Response(
                    false,
                    List.of(new AcpQuestion.Answer(
                            req.items().get(0).id(), "Axis", "Which axis?", List.of("AngleX"), "")));
            fixture.client.prompt(fixture.session.sessionId(), "ask");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "type",
                    "control_request",
                    "request_id",
                    "ask-1",
                    "request",
                    Map.of(
                            "subtype",
                            "can_use_tool",
                            "tool_name",
                            "AskUserQuestion",
                            "tool_use_id",
                            "tu-1",
                            "input",
                            Map.of(
                                    "questions",
                                    List.of(Map.of(
                                            "header",
                                            "Axis",
                                            "question",
                                            "Which axis?",
                                            "options",
                                            List.of(
                                                    Map.of("label", "AngleX", "description", "Yaw"),
                                                    Map.of("label", "AngleY", "description", "Pitch"))))))));
            var qReq = fixture.questionRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(qReq);
            assertFalse(fixture.permissionRequest.isDone());
            var reply = fixture.raw.responses.poll(2, TimeUnit.SECONDS);
            assertNotNull(reply);
            var body = object(object(reply.get("response")).get("response"));
            assertEquals("allow", body.get("behavior"));
            assertEquals(
                    "AngleX",
                    object(object(body.get("updatedInput")).get("answers")).get("Which axis?"));
            fixture.raw.finish(false);
        }

        // Codex: item/tool/requestUserInput collects answers keyed by question id.
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            fixture.questionResponder = req -> new AcpQuestion.Response(
                    false,
                    List.of(new AcpQuestion.Answer("q_axis", "Axis", "Which axis?", List.of("AngleX"), "custom")));
            fixture.client.prompt(fixture.session.sessionId(), "ask");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "id",
                    "codex-ask-1",
                    "method",
                    "item/tool/requestUserInput",
                    "params",
                    Map.of(
                            "threadId",
                            "thread-1",
                            "turnId",
                            fixture.raw.codexTurnId,
                            "itemId",
                            "item-ask-1",
                            "questions",
                            List.of(Map.of(
                                    "id",
                                    "q_axis",
                                    "header",
                                    "Axis",
                                    "question",
                                    "Which axis?",
                                    "isOther",
                                    true,
                                    "options",
                                    List.of(Map.of("label", "AngleX", "description", "Yaw")))))));
            assertNotNull(fixture.questionRequests.poll(2, TimeUnit.SECONDS));
            var reply = fixture.raw.responses.poll(2, TimeUnit.SECONDS);
            assertNotNull(reply);
            var answers = object(object(reply.get("result")).get("answers"));
            assertEquals(
                    List.of("AngleX", "custom"),
                    list(object(answers.get("q_axis")).get("answers")));
            fixture.raw.finish(false);
        }

        // Codex: non-blocking requestUserInput holds turn/completed until answered and allows custom text.
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            final var allowAnswer = new java.util.concurrent.CountDownLatch(1);
            fixture.questionResponder = req -> {
                assertTrue(req.items().get(0).allowOther());
                try {
                    assertTrue(allowAnswer.await(2, TimeUnit.SECONDS));
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return new AcpQuestion.Response(
                        false,
                        List.of(new AcpQuestion.Answer("q_style", "Style", "Motion style?", List.of("Natural"), "")));
            };
            final var promptFuture = fixture.client.prompt(fixture.session.sessionId(), "ask-async");
            assertNotNull(fixture.raw.turnStarts.poll(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "id",
                    "codex-ask-async",
                    "method",
                    "item/tool/requestUserInput",
                    "params",
                    Map.of(
                            "threadId",
                            "thread-1",
                            "turnId",
                            fixture.raw.codexTurnId,
                            "itemId",
                            "item-ask-async",
                            "isBlocking",
                            false,
                            "questions",
                            List.of(Map.of(
                                    "id",
                                    "q_style",
                                    "header",
                                    "Style",
                                    "question",
                                    "Motion style?",
                                    "isOther",
                                    false,
                                    "options",
                                    List.of(Map.of("label", "Natural", "description", "Balanced")))))));
            assertNotNull(fixture.questionRequests.poll(2, TimeUnit.SECONDS));
            // Turn completes on the wire before the user responds; dialog must stay alive.
            fixture.raw.finish(false);
            assertFalse(promptFuture.isDone());
            allowAnswer.countDown();
            var reply = fixture.raw.responses.poll(2, TimeUnit.SECONDS);
            assertNotNull(reply);
            var answers = object(object(reply.get("result")).get("answers"));
            assertEquals(List.of("Natural"), list(object(answers.get("q_style")).get("answers")));
            assertEquals("end_turn", promptFuture.get(2, TimeUnit.SECONDS));
        }

        // Pi: ask_user_question intercepts sequential select/input dialogs and supports standalone input.
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.connect();
            fixture.questionResponder = req -> {
                if (req.items().size() == 2) {
                    return new AcpQuestion.Response(
                            false,
                            List.of(
                                    new AcpQuestion.Answer("q1", "Axis", "Which axis?", List.of(), "AngleZ"),
                                    new AcpQuestion.Answer(
                                            "q2", "Parts", "Which parts?", List.of("Eyes", "Hair"), "")));
                }
                return new AcpQuestion.Response(
                        false, List.of(new AcpQuestion.Answer("pi-input", "", "Enter note", List.of(), "hello")));
            };
            fixture.client.prompt(fixture.session.sessionId(), "ask");
            assertTrue(fixture.raw.accepted.await(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "type",
                    "tool_execution_start",
                    "toolCallId",
                    "pi-ask-1",
                    "toolName",
                    "ask_user_question",
                    "args",
                    Map.of(
                            "questions",
                            List.of(
                                    Map.of(
                                            "header",
                                            "Axis",
                                            "question",
                                            "Which axis?",
                                            "options",
                                            List.of(
                                                    Map.of("label", "AngleX", "description", "Yaw"),
                                                    Map.of("label", "AngleY", "description", "Pitch"))),
                                    Map.of(
                                            "header",
                                            "Parts",
                                            "question",
                                            "Which parts?",
                                            "multiSelect",
                                            true,
                                            "options",
                                            List.of(
                                                    Map.of("label", "Eyes", "description", "E"),
                                                    Map.of("label", "Hair", "description", "H")))))));
            assertNotNull(fixture.questionRequests.poll(2, TimeUnit.SECONDS));
            fixture.raw.emit(Map.of(
                    "type",
                    "extension_ui_request",
                    "id",
                    "dlg-1",
                    "method",
                    "select",
                    "title",
                    "Which axis?",
                    "options",
                    List.of("1. AngleX — Yaw", "2. AngleY — Pitch", "3. Type something.")));
            assertEquals(
                    "3. Type something.",
                    fixture.raw.responses.poll(2, TimeUnit.SECONDS).get("value"));
            fixture.raw.emit(Map.of("type", "extension_ui_request", "id", "dlg-2", "method", "input", "title", "Type"));
            assertEquals(
                    "AngleZ", fixture.raw.responses.poll(2, TimeUnit.SECONDS).get("value"));
            fixture.raw.emit(
                    Map.of("type", "extension_ui_request", "id", "dlg-3", "method", "input", "title", "Multi"));
            assertEquals("1,2", fixture.raw.responses.poll(2, TimeUnit.SECONDS).get("value"));
            fixture.raw.emit(
                    Map.of("type", "tool_execution_end", "toolCallId", "pi-ask-1", "toolName", "ask_user_question"));

            // Standalone extension_ui_request input also routes through question UI.
            fixture.raw.emit(
                    Map.of("type", "extension_ui_request", "id", "dlg-4", "method", "input", "title", "Enter note"));
            assertNotNull(fixture.questionRequests.poll(2, TimeUnit.SECONDS));
            assertEquals(
                    "hello", fixture.raw.responses.poll(2, TimeUnit.SECONDS).get("value"));
            fixture.raw.finish(false);
        }
    }

    @Test
    void nativeProvidersMergeLocalCustomModels() throws Exception {
        final Path claudeConfig = directory.resolve("claude-config");
        Files.createDirectories(claudeConfig);
        Files.writeString(
                claudeConfig.resolve("settings.json"),
                Json.stringify(Map.of(
                        "model",
                        "claude-settings-model",
                        "env",
                        Map.of("ANTHROPIC_DEFAULT_OPUS_MODEL", "claude-opus-custom"))));
        try (Fixture fixture = new Fixture(
                AgentProtocol.CLAUDE,
                Map.of(
                        "ANTHROPIC_MODEL", "claude-custom",
                        "ANTHROPIC_DEFAULT_SONNET_MODEL", "claude-sonnet-custom",
                        "CLAUDE_CONFIG_DIR", claudeConfig.toString()))) {
            fixture.connect();
            final AcpConfigOption model = fixture.session.option("model");
            assertNotNull(model);
            assertEquals("claude-custom", model.currentValue());
            final List<String> values =
                    model.choices().stream().map(AcpConfigOption.Choice::value).toList();
            assertTrue(values.contains("claude-custom"));
            assertTrue(values.contains("claude-sonnet-custom"));
            assertTrue(values.contains("claude-opus-custom"));
            assertTrue(values.contains("claude-settings-model"));
        }

        final Path codexConfig = directory.resolve("codex-config");
        Files.createDirectories(codexConfig);
        Files.writeString(codexConfig.resolve("config.toml"), """
                model = "codex-custom"
                model_provider = "third"
                [model_providers.third]
                name = "Third Party"
                [profiles.fast]
                model = "codex-profile-model"
                model_provider = "third"
                """);
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX, Map.of("CODEX_HOME", codexConfig.toString()))) {
            fixture.connect();
            final AcpConfigOption model = fixture.session.option("model");
            assertNotNull(model);
            assertTrue(model.choices().stream()
                    .anyMatch(choice -> choice.value().equals("codex-custom")
                            && choice.description().equals("Third Party/codex-custom")));
            assertTrue(model.choices().stream()
                    .anyMatch(choice -> choice.value().equals("codex-profile-model")
                            && choice.description().equals("Third Party/codex-profile-model")));
        }

        final Path piConfig = directory.resolve("pi-config");
        Files.createDirectories(piConfig);
        Files.writeString(
                piConfig.resolve("models.json"),
                Json.stringify(Map.of(
                        "providers",
                        Map.of("local", Map.of("models", List.of(Map.of("id", "pi-custom", "name", "Pi Custom")))))));
        try (Fixture fixture = new Fixture(AgentProtocol.PI, Map.of("PI_CODING_AGENT_DIR", piConfig.toString()))) {
            fixture.connect();
            final AcpConfigOption model = fixture.session.option("model");
            assertNotNull(model);
            assertTrue(model.choices().stream()
                    .anyMatch(choice -> choice.value().equals("local/pi-custom")
                            && choice.name().equals("Pi Custom")));
        }
    }

    @Test
    void claudeConfigureAcceptsCustomModelAndRollsBackOnRejection() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CLAUDE)) {
            fixture.connect();
            final String sessionId = fixture.session.sessionId();
            final List<AcpConfigOption> updated = fixture.client
                    .setConfigOption(sessionId, "model", "claude-custom")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            final AcpConfigOption model = updated.stream()
                    .filter(option -> option.id().equals("model"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("claude-custom", model.currentValue());
            assertTrue(
                    model.choices().stream().anyMatch(choice -> choice.value().equals("claude-custom")));
            final Map<String, Object> setModel = fixture.raw.modelRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(setModel);
            assertEquals("claude-custom", setModel.get("model"));

            fixture.raw.rejectModelConfigure = true;
            final var rejected = fixture.client
                    .setConfigOption(sessionId, "model", "rejected-claude")
                    .result();
            assertThrows(ExecutionException.class, () -> rejected.get(2, TimeUnit.SECONDS));
            assertNotNull(fixture.raw.modelRequests.poll(2, TimeUnit.SECONDS));
            fixture.raw.rejectModelConfigure = false;
            final var invalid = fixture.client
                    .setConfigOption(sessionId, "model", "invalid model")
                    .result();
            assertThrows(ExecutionException.class, () -> invalid.get(2, TimeUnit.SECONDS));
            assertNull(
                    fixture.raw.modelRequests.poll(200, TimeUnit.MILLISECONDS),
                    "Invalid custom IDs must fail before reaching the CLI");

            final List<AcpConfigOption> restored = fixture.client
                    .setConfigOption(sessionId, "model", "model-a")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            final AcpConfigOption restoredModel = restored.stream()
                    .filter(option -> option.id().equals("model"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("model-a", restoredModel.currentValue());
            assertTrue(restoredModel.choices().stream()
                    .anyMatch(choice -> choice.value().equals("claude-custom")));
            assertTrue(restoredModel.choices().stream()
                    .noneMatch(choice -> choice.value().equals("rejected-claude")));
        }
    }

    @Test
    void piConfigureSplitsCustomProviderModelAndRollsBackOnRejection() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.PI)) {
            fixture.connect();
            final String sessionId = fixture.session.sessionId();
            final List<AcpConfigOption> updated = fixture.client
                    .setConfigOption(sessionId, "model", "custom-provider/custom-model")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            final Map<String, Object> request = fixture.raw.modelRequests.poll(2, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("custom-provider", request.get("provider"));
            assertEquals("custom-model", request.get("modelId"));
            final AcpConfigOption model = updated.stream()
                    .filter(option -> option.id().equals("model"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("custom-provider/custom-model", model.currentValue());
            assertTrue(
                    model.choices().stream().anyMatch(choice -> choice.value().equals("custom-provider/custom-model")));

            fixture.raw.rejectModelConfigure = true;
            final var rejected = fixture.client
                    .setConfigOption(sessionId, "model", "other-provider/rejected")
                    .result();
            assertThrows(ExecutionException.class, () -> rejected.get(2, TimeUnit.SECONDS));
            assertNotNull(fixture.raw.modelRequests.poll(2, TimeUnit.SECONDS));
            fixture.raw.rejectModelConfigure = false;
            final var missingSlash = fixture.client
                    .setConfigOption(sessionId, "model", "no-slash-custom")
                    .result();
            assertThrows(ExecutionException.class, () -> missingSlash.get(2, TimeUnit.SECONDS));
            assertNull(fixture.raw.modelRequests.poll(200, TimeUnit.MILLISECONDS));

            final List<AcpConfigOption> restored = fixture.client
                    .setConfigOption(sessionId, "model", "local/model-a")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            final AcpConfigOption restoredModel = restored.stream()
                    .filter(option -> option.id().equals("model"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("local/model-a", restoredModel.currentValue());
            assertTrue(restoredModel.choices().stream()
                    .anyMatch(choice -> choice.value().equals("custom-provider/custom-model")));
            assertTrue(restoredModel.choices().stream()
                    .noneMatch(choice -> choice.value().equals("other-provider/rejected")));
        }
    }

    @Test
    void codexConfigureAcceptsCustomModelAndRollsBackWhenModelListFails() throws Exception {
        try (Fixture fixture = new Fixture(AgentProtocol.CODEX)) {
            fixture.connect();
            final String sessionId = fixture.session.sessionId();
            final List<AcpConfigOption> updated = fixture.client
                    .setConfigOption(sessionId, "model", "third-party/custom-model")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            final AcpConfigOption model = updated.stream()
                    .filter(option -> option.id().equals("model"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("third-party/custom-model", model.currentValue());
            assertTrue(
                    model.choices().stream().anyMatch(choice -> choice.value().equals("third-party/custom-model")));

            fixture.raw.failCodexModelList = true;
            final var rejected = fixture.client
                    .setConfigOption(sessionId, "model", "rejected/model")
                    .result();
            assertThrows(ExecutionException.class, () -> rejected.get(2, TimeUnit.SECONDS));
            fixture.raw.failCodexModelList = false;
            final List<AcpConfigOption> restored = fixture.client
                    .setConfigOption(sessionId, "model", "model-a")
                    .result()
                    .get(2, TimeUnit.SECONDS);
            final AcpConfigOption restoredModel = restored.stream()
                    .filter(option -> option.id().equals("model"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("model-a", restoredModel.currentValue());
            assertTrue(restoredModel.choices().stream()
                    .noneMatch(choice -> choice.value().equals("rejected/model")));
            assertTrue(restoredModel.choices().stream()
                    .anyMatch(choice -> choice.value().equals("third-party/custom-model")));
        }
    }

    private static McpHttpConnection mcpConnection() {
        return new McpHttpConnection(URI.create("http://127.0.0.1:43123/mcp"), "2025-11-25");
    }

    private final class Fixture implements AutoCloseable {
        final AtomicReference<AgentLaunchSpec> spec = new AtomicReference<>();
        final StringBuffer text = new StringBuffer();
        final BlockingQueue<String> chunks = new LinkedBlockingQueue<>();
        final StringBuffer toolOutput = new StringBuffer();
        final CompletableFuture<AcpAttachment> images = new CompletableFuture<>();
        final CompletableFuture<AcpListener.PermissionRequest> permissionRequest = new CompletableFuture<>();
        final BlockingQueue<AcpQuestion.Request> questionRequests = new LinkedBlockingQueue<>();
        volatile java.util.function.Function<AcpQuestion.Request, AcpQuestion.Response> questionResponder =
                ignored -> AcpQuestion.Response.CANCELLED;
        volatile CompletableFuture<AcpListener.PermissionDecision> permissionAnswer =
                CompletableFuture.completedFuture(AcpListener.PermissionDecision.CANCELLED);
        final FakeCli raw;
        final AcpClient client;
        AcpSession session;

        Fixture(AgentProtocol protocol) throws Exception {
            this(protocol, Map.of());
        }

        Fixture(AgentProtocol protocol, Map<String, String> environment) throws Exception {
            raw = new FakeCli(protocol);
            var transport = new NativeAgentTransport(
                    new AgentLaunchSpec(List.of("original"), directory, environment, protocol), launch -> {
                        spec.set(launch);
                        return raw;
                    });
            client = new AcpClient(transport, new AcpListener() {
                @Override
                public void agentText(AcpClient source, String id, String value) {
                    text.append(value);
                    chunks.add(value);
                }

                @Override
                public void agentImage(AcpClient source, String id, AcpAttachment image) {
                    images.complete(image);
                }

                @Override
                public void toolCallUpdate(AcpClient source, String id, String callId, String status, String content) {
                    toolOutput.append(content);
                }

                @Override
                public PermissionDecision permission(AcpClient source, String id, PermissionRequest request) {
                    permissionRequest.complete(request);
                    try {
                        return permissionAnswer.get(2, TimeUnit.SECONDS);
                    } catch (Exception failure) {
                        return PermissionDecision.CANCELLED;
                    }
                }

                @Override
                public AcpQuestion.Response question(AcpClient source, String id, AcpQuestion.Request request) {
                    questionRequests.add(request);
                    return questionResponder.apply(request);
                }
            });
        }

        void connect() throws Exception {
            client.initialize(TIMEOUT);
            session = client.newSession(
                    directory, new McpHttpConnection(URI.create("http://127.0.0.1:43123/mcp"), "2025-11-25"), TIMEOUT);
        }

        @Override
        public void close() {
            client.close();
            raw.close();
        }
    }

    private static final class FakeCli implements AcpTransport {
        final AgentProtocol protocol;
        final PipedInputStream output = new PipedInputStream(65536);
        final PipedOutputStream events = new PipedOutputStream(output);
        final PipedInputStream commands = new PipedInputStream(65536);
        final PipedOutputStream input = new PipedOutputStream(commands);
        final CountDownLatch accepted = new CountDownLatch(1), aborted = new CountDownLatch(1);
        final CompletableFuture<Map<String, Object>> permission = new CompletableFuture<>();
        final BlockingQueue<Map<String, Object>> responses = new LinkedBlockingQueue<>();
        final BlockingQueue<Map<String, Object>> turnStarts = new LinkedBlockingQueue<>();
        final BlockingQueue<Map<String, Object>> interrupts = new LinkedBlockingQueue<>();
        final BlockingQueue<Map<String, Object>> interruptRequests = new LinkedBlockingQueue<>();
        final BlockingQueue<Map<String, Object>> promptRequests = new LinkedBlockingQueue<>();
        final BlockingQueue<Map<String, Object>> cancelRequests = new LinkedBlockingQueue<>();
        final BlockingQueue<Map<String, Object>> modelRequests = new LinkedBlockingQueue<>();
        volatile boolean deferNativeCancel;
        volatile boolean deferPiPrompt;
        volatile boolean deferCodexInterrupt;
        volatile boolean deferCodexStart;
        volatile String codexTurnId = "turn-0";
        private int codexTurnSequence;
        Map<String, Object> threadParams = Map.of();
        List<Map<String, Object>> resumedTurns = List.of();
        List<Map<String, Object>> piMessages = List.of();
        volatile List<String> piThinkingLevels = List.of("off", "low", "medium", "high");
        volatile String piThinkingLevel = "medium";
        volatile boolean failPiThinkingLevelsRpc;
        volatile boolean rejectModelConfigure;
        volatile boolean failCodexModelList;
        volatile Map<String, Object> piModelMetadata = Map.of("provider", "local", "id", "model-a", "name", "Model A");
        volatile boolean alive = true;

        FakeCli(AgentProtocol protocol) throws IOException {
            this.protocol = protocol;
            Thread worker = new Thread(() -> {
                try (var reader = new BufferedReader(new InputStreamReader(commands, StandardCharsets.UTF_8))) {
                    for (String line; (line = reader.readLine()) != null; )
                        handle(object(Json.parseObject(line.getBytes(StandardCharsets.UTF_8))));
                } catch (Exception error) {
                    if (alive) permission.completeExceptionally(error);
                }
            });
            worker.setDaemon(true);
            worker.start();
        }

        synchronized void emit(Map<String, Object> message) throws IOException {
            events.write((Json.stringify(message) + "\n").getBytes(StandardCharsets.UTF_8));
            events.flush();
        }

        void handle(Map<String, Object> request) throws IOException {
            if (request.containsKey("result")
                    || "control_response".equals(request.get("type"))
                    || "extension_ui_response".equals(request.get("type"))) {
                responses.add(request);
                permission.complete(request);
                return;
            }
            Object id = request.get("id");
            String method = text(request.get("method"));
            if (protocol == AgentProtocol.CODEX) {
                Map<String, Object> result = Map.of();
                switch (method) {
                    case "initialized" -> {
                        return;
                    }
                    case "thread/start", "thread/resume" -> {
                        threadParams = object(request.get("params"));
                        result = Map.of("thread", Map.of("id", "thread-1", "turns", resumedTurns), "model", "model-a");
                    }
                    case "model/list" -> {
                        if (failCodexModelList) {
                            emit(Map.of("id", id, "error", Map.of("code", -32000L, "message", "model list failed")));
                            return;
                        }
                        result = Map.of(
                                "data",
                                List.of(Map.of(
                                        "model",
                                        "model-a",
                                        "displayName",
                                        "Model A",
                                        "supportedReasoningEfforts",
                                        List.of(
                                                Map.of("reasoningEffort", "high"),
                                                Map.of("reasoningEffort", "persistent")))));
                    }
                    case "turn/start" -> {
                        codexTurnId = "turn-" + ++codexTurnSequence;
                        turnStarts.add(request);
                        result = Map.of("turn", Map.of("id", codexTurnId));
                        accepted.countDown();
                        if (deferCodexStart) return;
                    }
                    case "turn/interrupt" -> {
                        interruptRequests.add(request);
                        interrupts.add(object(request.get("params")));
                        aborted.countDown();
                        if (deferCodexInterrupt) return;
                    }
                    default -> {}
                }
                emit(Map.of("id", id, "result", result));
            } else if (protocol == AgentProtocol.CLAUDE) {
                if ("control_request".equals(request.get("type"))) {
                    final Map<String, Object> control = object(request.get("request"));
                    final String subtype = text(control.get("subtype"));
                    if ("interrupt".equals(subtype)) {
                        cancelRequests.add(request);
                        aborted.countDown();
                        if (deferNativeCancel) return;
                    } else if ("set_model".equals(subtype)) {
                        modelRequests.add(control);
                        if (rejectModelConfigure) {
                            emit(Map.of(
                                    "type",
                                    "control_response",
                                    "response",
                                    Map.of(
                                            "subtype",
                                            "error",
                                            "request_id",
                                            request.get("request_id"),
                                            "error",
                                            "model rejected")));
                            return;
                        }
                    }
                    emit(Map.of(
                            "type",
                            "control_response",
                            "response",
                            Map.of(
                                    "subtype",
                                    "success",
                                    "request_id",
                                    request.get("request_id"),
                                    "response",
                                    Map.of("models", List.of(Map.of("value", "model-a", "displayName", "Model A"))))));
                } else if ("user".equals(request.get("type"))) {
                    promptRequests.add(request);
                    accepted.countDown();
                }
            } else {
                String type = text(request.get("type"));
                Map<String, Object> data = Map.of();
                switch (type) {
                    case "get_state" -> {
                        emit(Map.of("type", "turboism_mcp_status", "ok", true));
                        data = Map.of("model", piModelMetadata, "thinkingLevel", piThinkingLevel);
                    }
                    case "get_available_thinking_levels" -> {
                        if (failPiThinkingLevelsRpc) {
                            emit(Map.of(
                                    "id",
                                    id,
                                    "type",
                                    "response",
                                    "command",
                                    type,
                                    "success",
                                    false,
                                    "error",
                                    "Unknown command: get_available_thinking_levels"));
                            return;
                        }
                        data = Map.of("levels", piThinkingLevels);
                    }
                    case "set_thinking_level" -> piThinkingLevel = text(request.get("level"));
                    case "set_model" -> {
                        modelRequests.add(request);
                        if (rejectModelConfigure) {
                            emit(Map.of(
                                    "id",
                                    id,
                                    "type",
                                    "response",
                                    "command",
                                    type,
                                    "success",
                                    false,
                                    "error",
                                    "model rejected"));
                            return;
                        }
                    }
                    case "get_commands" ->
                        data = Map.of(
                                "commands", List.of(Map.of("name", "turboism-mcp-ready"), Map.of("name", "review")));
                    case "get_available_models" -> data = Map.of("models", List.of(piModelMetadata));
                    case "get_messages" -> data = Map.of("messages", piMessages);
                    case "prompt" -> {
                        promptRequests.add(request);
                        data = Map.of("disposition", "started");
                        accepted.countDown();
                        if (deferPiPrompt) return;
                    }
                    case "abort" -> {
                        cancelRequests.add(request);
                        aborted.countDown();
                        if (deferNativeCancel) return;
                    }
                    default -> {}
                }
                emit(Map.of("id", id, "type", "response", "command", type, "success", true, "data", data));
            }
        }

        void failCancel(Map<String, Object> request) throws IOException {
            if (protocol == AgentProtocol.PI)
                emit(Map.of("id", request.get("id"), "type", "response", "success", false, "error", "abort failed"));
            else
                emit(Map.of(
                        "type",
                        "control_response",
                        "response",
                        Map.of(
                                "subtype",
                                "error",
                                "request_id",
                                request.get("request_id"),
                                "error",
                                "interrupt failed")));
        }

        void delta(String value) throws IOException {
            switch (protocol) {
                case CODEX ->
                    codexEvent(
                            "item/agentMessage/delta", "thread-1", codexTurnId, Map.of("itemId", "a1", "delta", value));
                case CLAUDE ->
                    emit(Map.of(
                            "type",
                            "stream_event",
                            "event",
                            Map.of(
                                    "type",
                                    "content_block_delta",
                                    "delta",
                                    Map.of("type", "text_delta", "text", value))));
                case PI ->
                    emit(Map.of(
                            "type",
                            "message_update",
                            "assistantMessageEvent",
                            Map.of("type", "text_delta", "delta", value)));
                default -> {}
            }
        }

        void full(String value) throws IOException {
            switch (protocol) {
                case CODEX ->
                    emit(Map.of(
                            "method",
                            "item/completed",
                            "params",
                            Map.of(
                                    "threadId",
                                    "thread-1",
                                    "turnId",
                                    codexTurnId,
                                    "item",
                                    Map.of("id", "a1", "type", "agentMessage", "text", value))));
                case CLAUDE ->
                    emit(Map.of(
                            "type",
                            "assistant",
                            "message",
                            Map.of("content", List.of(Map.of("type", "text", "text", value)))));
                case PI ->
                    emit(Map.of(
                            "type",
                            "message_end",
                            "message",
                            Map.of(
                                    "role",
                                    "assistant",
                                    "content",
                                    List.of(Map.of("type", "text", "text", value)),
                                    "stopReason",
                                    "stop")));
                default -> {}
            }
        }

        void finish(boolean error) throws IOException {
            switch (protocol) {
                case CODEX ->
                    emit(Map.of(
                            "method",
                            "turn/completed",
                            "params",
                            Map.of(
                                    "threadId",
                                    "thread-1",
                                    "turn",
                                    error
                                            ? Map.of(
                                                    "id",
                                                    codexTurnId,
                                                    "status",
                                                    "failed",
                                                    "error",
                                                    Map.of("message", "provider failed"))
                                            : Map.of("id", codexTurnId, "status", "completed"))));
                case CLAUDE ->
                    emit(Map.of("type", "result", "is_error", error, "result", error ? "provider failed" : "answer"));
                case PI -> {
                    if (error)
                        emit(Map.of(
                                "type",
                                "message_end",
                                "message",
                                Map.of("role", "assistant", "stopReason", "error", "errorMessage", "provider failed")));
                    emit(Map.of("type", "agent_end", "willRetry", false));
                    emit(Map.of("type", "agent_settled"));
                }
                default -> {}
            }
        }

        void codexEvent(String method, String thread, String turn, Map<String, Object> fields) throws IOException {
            var params = new LinkedHashMap<String, Object>(fields);
            params.put("threadId", thread);
            if (method.startsWith("turn/")) {
                var value = new LinkedHashMap<String, Object>(fields);
                value.put("id", turn);
                params.put("turn", value);
            } else params.put("turnId", turn);
            emit(Map.of("method", method, "params", params));
        }

        void toolImage(String encoded) throws IOException {
            var blocks = List.of(
                    Map.of(
                            "type",
                            "text",
                            "text",
                            Json.stringify(Map.of(
                                    "ok",
                                    true,
                                    "revision",
                                    7,
                                    "captureId",
                                    "native-capture-7",
                                    "width",
                                    2,
                                    "height",
                                    2,
                                    "state",
                                    Map.of(
                                            "documentId",
                                            "native-doc",
                                            "modelId",
                                            "native-model",
                                            "historyRevision",
                                            7)))),
                    protocol == AgentProtocol.CLAUDE
                            ? Map.of(
                                    "type",
                                    "image",
                                    "source",
                                    Map.of("type", "base64", "media_type", "image/png", "data", encoded))
                            : Map.of("type", "image", "mimeType", "image/png", "data", encoded));
            switch (protocol) {
                case CODEX ->
                    emit(Map.of(
                            "method",
                            "item/completed",
                            "params",
                            Map.of(
                                    "threadId",
                                    "thread-1",
                                    "turnId",
                                    codexTurnId,
                                    "item",
                                    Map.of(
                                            "id",
                                            "render-1",
                                            "type",
                                            "mcpToolCall",
                                            "tool",
                                            "render.capture",
                                            "status",
                                            "completed",
                                            "result",
                                            Map.of("content", blocks)))));
                case CLAUDE ->
                    emit(Map.of(
                            "type",
                            "user",
                            "message",
                            Map.of(
                                    "content",
                                    List.of(Map.of(
                                            "type", "tool_result", "tool_use_id", "render-1", "content", blocks)))));
                case PI ->
                    emit(Map.of(
                            "type",
                            "tool_execution_end",
                            "toolCallId",
                            "render-1",
                            "toolName",
                            "render.capture",
                            "result",
                            Map.of("content", blocks, "details", Map.of("revision", 7))));
                default -> fail();
            }
        }

        void askPermission() throws IOException {
            switch (protocol) {
                case CODEX ->
                    emit(Map.of(
                            "id",
                            "approval-1",
                            "method",
                            "item/commandExecution/requestApproval",
                            "params",
                            Map.of(
                                    "threadId",
                                    "thread-1",
                                    "turnId",
                                    codexTurnId,
                                    "itemId",
                                    "tool-1",
                                    "command",
                                    "echo hi")));
                case CLAUDE ->
                    emit(Map.of(
                            "type",
                            "control_request",
                            "request_id",
                            "approval-1",
                            "request",
                            Map.of(
                                    "subtype",
                                    "can_use_tool",
                                    "tool_name",
                                    "Bash",
                                    "tool_use_id",
                                    "tool-1",
                                    "input",
                                    Map.of("command", "echo hi"))));
                case PI ->
                    emit(Map.of(
                            "type",
                            "extension_ui_request",
                            "id",
                            "approval-1",
                            "method",
                            "confirm",
                            "title",
                            "Tool",
                            "message",
                            "Run tool?"));
                default -> {}
            }
        }

        @Override
        public InputStream stdout() {
            return output;
        }

        @Override
        public InputStream stderr() {
            return InputStream.nullInputStream();
        }

        @Override
        public OutputStream stdin() {
            return input;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public void terminate(Duration grace) {
            close();
        }

        @Override
        public void close() {
            alive = false;
            try {
                input.close();
                events.close();
                output.close();
                commands.close();
            } catch (IOException ignored) {
            }
        }
    }
}
