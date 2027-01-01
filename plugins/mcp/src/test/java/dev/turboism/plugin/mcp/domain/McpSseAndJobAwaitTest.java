package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.session.McpDiagnosticsDomain;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.transport.McpAccessToken;
import dev.turboism.plugin.mcp.transport.McpEventBroker;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.mcp.transport.McpSessionRegistry;
import dev.turboism.plugin.mcp.transport.McpStdioBridge;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpSseAndJobAwaitTest {

    @TempDir
    Path stateDir;

    private String bearer() throws IOException {
        return Files.readString(stateDir.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                .strip();
    }

    private McpServerLauncher.Dependencies dependencies(final EventBus eventBus, final boolean requireAuthForRead) {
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
                        requireAuthForRead)
                .withEventBus(eventBus);
    }

    private HttpResponse<String> post(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String sessionId,
            final String protocolVersion,
            final Map<String, Object> body)
            throws Exception {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream");
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (sessionId != null) builder.header("MCP-Session-Id", sessionId);
        if (protocolVersion != null) builder.header("MCP-Protocol-Version", protocolVersion);
        return client.send(
                builder.POST(HttpRequest.BodyPublishers.ofString(Json.stringify(body), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String openInitializedSession(final HttpClient client, final URI endpoint, final String token)
            throws Exception {
        final HttpResponse<String> init = post(
                client,
                endpoint,
                token,
                null,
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
                                "protocolVersion", McpProtocol.VERSION,
                                "capabilities", Map.of(),
                                "clientInfo", Map.of("name", "sse-test", "version", "1"))));
        assertEquals(200, init.statusCode());
        final Map<String, ?> parsed = Json.parseObject(init.body());
        @SuppressWarnings("unchecked")
        final Map<String, Object> result = (Map<String, Object>) parsed.get("result");
        @SuppressWarnings("unchecked")
        final Map<String, Object> capabilities = (Map<String, Object>) result.get("capabilities");
        @SuppressWarnings("unchecked")
        final Map<String, Object> resources = (Map<String, Object>) capabilities.get("resources");
        assertEquals(Boolean.TRUE, resources.get("subscribe"));
        assertEquals(Boolean.TRUE, resources.get("listChanged"));

        final String sessionId = init.headers().firstValue("MCP-Session-Id").orElseThrow();
        final HttpResponse<String> initialized = post(
                client,
                endpoint,
                token,
                sessionId,
                McpProtocol.VERSION,
                Map.of("jsonrpc", "2.0", "method", "notifications/initialized", "params", Map.of()));
        assertEquals(202, initialized.statusCode());
        return sessionId;
    }

    private record SseFrame(String id, String event, String data) {}

    private static SseFrame readNextSseFrame(final BufferedReader reader) throws IOException {
        String id = null;
        String event = null;
        final StringBuilder data = new StringBuilder();
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            if (line.isEmpty()) {
                if (data.length() > 0) {
                    return new SseFrame(id, event, data.toString());
                }
                id = null;
                event = null;
                continue;
            }
            if (line.startsWith(":")) continue;
            if (line.startsWith("id:")) {
                id = line.substring(3).strip();
            } else if (line.startsWith("event:")) {
                event = line.substring(6).strip();
            } else if (line.startsWith("data:")) {
                final String value = line.length() > 5 && line.charAt(5) == ' ' ? line.substring(6) : line.substring(5);
                if (data.length() > 0) data.append('\n');
                data.append(value);
            }
        }
        return null;
    }

    @Test
    void validatesSseGetHeadersAuthAndDoesNotStarvePostPool() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final HttpClient client = HttpClient.newHttpClient();
        try (final McpHttpServer server = McpServerLauncher.start(dependencies(eventBus, true))) {
            final String token = bearer();
            final String sessionId = openInitializedSession(client, server.endpoint(), token);

            // Missing Accept: text/event-stream -> 406
            final HttpResponse<String> missingAccept = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Authorization", "Bearer " + token)
                            .header("MCP-Session-Id", sessionId)
                            .header("MCP-Protocol-Version", McpProtocol.VERSION)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(406, missingAccept.statusCode());

            // Missing Authorization when requireAuthForRead=true -> 401
            final HttpResponse<String> unauthorized = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Accept", "text/event-stream")
                            .header("MCP-Session-Id", sessionId)
                            .header("MCP-Protocol-Version", McpProtocol.VERSION)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(401, unauthorized.statusCode());

            // Unknown session -> 404
            final HttpResponse<String> unknownSession = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Accept", "text/event-stream")
                            .header("Authorization", "Bearer " + token)
                            .header("MCP-Session-Id", "missing-session")
                            .header("MCP-Protocol-Version", McpProtocol.VERSION)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(404, unknownSession.statusCode());

            // Mismatched protocol version -> 400
            final HttpResponse<String> wrongProtocol = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Accept", "text/event-stream")
                            .header("Authorization", "Bearer " + token)
                            .header("MCP-Session-Id", sessionId)
                            .header("MCP-Protocol-Version", "1999-01-01")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(400, wrongProtocol.statusCode());

            // Open 4 concurrent SSE streams (equal to HTTP_THREADS=4) and verify POST ping still responds
            final List<InputStream> streams = new ArrayList<>();
            try {
                for (int i = 0; i < 4; i++) {
                    final HttpResponse<InputStream> sse = client.send(
                            HttpRequest.newBuilder(server.endpoint())
                                    .header("Accept", "text/event-stream")
                                    .header("Authorization", "Bearer " + token)
                                    .header("MCP-Session-Id", sessionId)
                                    .header("MCP-Protocol-Version", McpProtocol.VERSION)
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofInputStream());
                    assertEquals(200, sse.statusCode());
                    assertTrue(
                            sse.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
                    streams.add(sse.body());
                }

                final HttpResponse<String> ping = post(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        McpProtocol.VERSION,
                        Map.of("jsonrpc", "2.0", "id", 99, "method", "ping", "params", Map.of()));
                assertEquals(200, ping.statusCode());
                assertTrue(ping.body().contains("\"id\":99"));
            } finally {
                for (InputStream stream : streams) {
                    stream.close();
                }
            }
        }
    }

    @Test
    void subscribesAndPushesSdkEventBusNotificationsOverSseWithoutPolling() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final HttpClient client = HttpClient.newHttpClient();
        try (final McpHttpServer server = McpServerLauncher.start(dependencies(eventBus, false))) {
            final String token = bearer();
            final String sessionId = openInitializedSession(client, server.endpoint(), token);

            // Unknown URI returns -32002
            final HttpResponse<String> badSub = post(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    McpProtocol.VERSION,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            2,
                            "method",
                            "resources/subscribe",
                            "params",
                            Map.of("uri", "turboism://does/not/exist")));
            assertEquals(200, badSub.statusCode());
            assertTrue(badSub.body().contains("-32002"));

            // Subscribe to active document, history, and textures
            for (final String uri : List.of(
                    McpProductionDomainCatalog.ACTIVE_DOCUMENT,
                    McpHistoryCommandDomain.HISTORY_RESOURCE,
                    McpDiagnosticsDomain.MODEL_TEXTURES)) {
                final HttpResponse<String> sub = post(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        McpProtocol.VERSION,
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "id",
                                3,
                                "method",
                                "resources/subscribe",
                                "params",
                                Map.of("uri", uri)));
                assertEquals(200, sub.statusCode());
                assertTrue(sub.body().contains("\"result\":{}"));
            }

            final HttpResponse<InputStream> sse = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Accept", "text/event-stream")
                            .header("MCP-Session-Id", sessionId)
                            .header("MCP-Protocol-Version", McpProtocol.VERSION)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, sse.statusCode());

            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(sse.body(), StandardCharsets.UTF_8))) {
                // Consume initial comment line (: connected)
                final String comment = reader.readLine();
                assertNotNull(comment);
                assertTrue(comment.startsWith(":"));

                // 1. SelectionChangedEvent -> active_document
                eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
                final SseFrame selectionFrame = readNextSseFrame(reader);
                assertNotNull(selectionFrame);
                assertTrue(selectionFrame.data().contains("notifications/resources/updated"));
                assertTrue(selectionFrame.data().contains(McpProductionDomainCatalog.ACTIVE_DOCUMENT));

                // 2. TextureAtlasLifecycleEvent.After -> model_textures + active_document
                eventBus.publish(new TextureAtlasLifecycleEvent.After(
                        TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, true, Optional.empty()));
                final List<String> atlasPayloads = List.of(
                        readNextSseFrame(reader).data(),
                        readNextSseFrame(reader).data());
                assertTrue(atlasPayloads.stream().anyMatch(p -> p.contains(McpDiagnosticsDomain.MODEL_TEXTURES)));

                // 3. HistoryLifecycleEvent.After -> history + active_document
                eventBus.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 2, 1));
                final List<String> historyPayloads = List.of(
                        readNextSseFrame(reader).data(),
                        readNextSseFrame(reader).data());
                assertTrue(
                        historyPayloads.stream().anyMatch(p -> p.contains(McpHistoryCommandDomain.HISTORY_RESOURCE)));

                // 4. ModelUpdateEvent.After -> active_document
                eventBus.publish(new ModelUpdateEvent.After(new CubismOperationEvent(
                        1L,
                        CubismOperation.UPDATE_MODEL,
                        CubismOperationOrigin.HOST_UI,
                        Optional.empty(),
                        Optional.empty())));
                final SseFrame modelFrame = readNextSseFrame(reader);
                assertNotNull(modelFrame);
                assertTrue(modelFrame.data().contains(McpProductionDomainCatalog.ACTIVE_DOCUMENT));

                // 5. ProjectDocumentLifecycleEvent.After (OPEN) -> active_document, history, textures + list_changed
                eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                        ProjectDocumentLifecycleEvent.Operation.OPEN,
                        true,
                        Optional.of("doc-1"),
                        Optional.of(DocumentKind.MODEL)));
                final List<String> docPayloads = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    docPayloads.add(readNextSseFrame(reader).data());
                }
                assertTrue(docPayloads.stream().anyMatch(p -> p.contains("notifications/resources/list_changed")));

                // Unsubscribe from history and verify DELETE /mcp closes the SSE stream cleanly
                final HttpResponse<String> unsub = post(
                        client,
                        server.endpoint(),
                        token,
                        sessionId,
                        McpProtocol.VERSION,
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "id",
                                4,
                                "method",
                                "resources/unsubscribe",
                                "params",
                                Map.of("uri", McpHistoryCommandDomain.HISTORY_RESOURCE)));
                assertEquals(200, unsub.statusCode());

                final HttpResponse<String> delete = client.send(
                        HttpRequest.newBuilder(server.endpoint())
                                .header("Authorization", "Bearer " + token)
                                .header("MCP-Session-Id", sessionId)
                                .header("MCP-Protocol-Version", McpProtocol.VERSION)
                                .DELETE()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                assertEquals(200, delete.statusCode());
                assertEquals(null, readNextSseFrame(reader));
            }
        }
    }

    @Test
    void replaysMissedEventsWithLastEventIdAndReturnsEventGapWhenEvicted() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final HttpClient client = HttpClient.newHttpClient();
        try (final McpHttpServer server = McpServerLauncher.start(dependencies(eventBus, false))) {
            final String token = bearer();
            final String sessionId = openInitializedSession(client, server.endpoint(), token);

            final HttpResponse<String> sub = post(
                    client,
                    server.endpoint(),
                    token,
                    sessionId,
                    McpProtocol.VERSION,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            10,
                            "method",
                            "resources/subscribe",
                            "params",
                            Map.of("uri", McpProductionDomainCatalog.ACTIVE_DOCUMENT)));
            assertEquals(200, sub.statusCode());

            // Publish 3 events while no SSE stream is open
            for (int i = 0; i < 3; i++) {
                eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
            }

            // Reconnect with Last-Event-ID: 1 -> should replay events 2 and 3 in order
            final HttpResponse<InputStream> replay = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Accept", "text/event-stream")
                            .header("MCP-Session-Id", sessionId)
                            .header("MCP-Protocol-Version", McpProtocol.VERSION)
                            .header("Last-Event-ID", "1")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, replay.statusCode());
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(replay.body(), StandardCharsets.UTF_8))) {
                reader.readLine(); // : connected
                final SseFrame second = readNextSseFrame(reader);
                final SseFrame third = readNextSseFrame(reader);
                assertNotNull(second);
                assertNotNull(third);
                assertEquals("2", second.id());
                assertEquals("3", third.id());
            }

            // Overflow the 128-entry ring buffer so cursor 1 falls behind floor
            for (int i = 0; i < McpEventBroker.DEFAULT_MAX_BUFFERED_EVENTS + 10; i++) {
                eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
            }

            final HttpResponse<String> gap = client.send(
                    HttpRequest.newBuilder(server.endpoint())
                            .header("Accept", "text/event-stream")
                            .header("MCP-Session-Id", sessionId)
                            .header("MCP-Protocol-Version", McpProtocol.VERSION)
                            .header("Last-Event-ID", "1")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(409, gap.statusCode());
            assertTrue(gap.body().contains("EVENT_GAP"));
        }
    }

    @Test
    void idleSessionExpirationCleansUpBrokerSubscriptionsAndClosesStreams() throws Exception {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        final Clock clock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(final java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        try (final McpEventBroker broker = new McpEventBroker()) {
            final McpSessionRegistry registry =
                    new McpSessionRegistry(Duration.ofMinutes(5), clock, broker::dropSession);
            final String sessionId = registry.create(McpProtocol.VERSION).id();
            broker.subscribe(sessionId, McpProductionDomainCatalog.ACTIVE_DOCUMENT);
            final McpEventBroker.OpenResult opened = broker.openStream(sessionId, OptionalLong.empty());
            final McpEventBroker.StreamHandle handle = ((McpEventBroker.OpenResult.Opened) opened).handle();
            assertEquals(1, broker.activeStreamCount());
            assertEquals(1, broker.subscriptions(sessionId).size());

            // Advance clock beyond TTL and trigger expiration sweep
            now.set(now.get().plus(Duration.ofMinutes(6)));
            registry.find(sessionId);

            assertEquals(0, broker.activeStreamCount());
            assertEquals(0, broker.subscriptions(sessionId).size());
            assertEquals(McpEventBroker.FrameKind.CLOSE, handle.take().kind());
        }
    }

    @Test
    void jobAwaitWakesImmediatelyOnCompletionAndCancellationAndEmitsJobCompletedNotification() throws Exception {
        // 1. Direct CompletableFuture wakeup without waiting for full timeout
        final CompletableFuture<Void> completion = new CompletableFuture<>();
        final McpRequestRegistry registry = new McpRequestRegistry();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final long startNanos = System.nanoTime();
            worker.execute(() -> completion.complete(null));
            assertTrue(McpJobAwait.await(completion, 10_000));
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            assertTrue(elapsedMs < 2_000L, "Expected immediate wakeup, took " + elapsedMs + "ms");

            // 2. Request cancellation wakes await immediately with CancellationException
            final CompletableFuture<Void> neverDone = new CompletableFuture<>();
            final CountDownLatch registered = new CountDownLatch(1);
            final Future<Boolean> cancelledAwait = worker.submit(() -> {
                try (McpRequestRegistry.Scope ignored = registry.enter("session-a", "req-cancel")) {
                    registered.countDown();
                    return McpJobAwait.await(neverDone, 10_000);
                }
            });
            assertTrue(registered.await(5, TimeUnit.SECONDS));
            registry.cancel("session-a", "req-cancel");
            final ExecutionException thrown =
                    assertThrows(ExecutionException.class, () -> cancelledAwait.get(2, TimeUnit.SECONDS));
            assertTrue(thrown.getCause() instanceof CancellationException);
        } finally {
            worker.shutdownNow();
        }

        // 3. Broker emits notifications/turboism/job_completed to the owning session only
        try (final McpEventBroker broker = new McpEventBroker()) {
            final McpEventBroker.StreamHandle ownerStream = ((McpEventBroker.OpenResult.Opened)
                            broker.openStream("session-owner", OptionalLong.empty()))
                    .handle();
            final McpEventBroker.StreamHandle otherStream = ((McpEventBroker.OpenResult.Opened)
                            broker.openStream("session-other", OptionalLong.empty()))
                    .handle();

            broker.publishJobCompleted(
                    new McpJobEvent("session-owner", "export.moc", "op-42", "COMPLETED", "OK", true));

            final McpEventBroker.StreamFrame ownerFrame = ownerStream.take();
            assertEquals(McpEventBroker.FrameKind.EVENT, ownerFrame.kind());
            assertTrue(ownerFrame.data().contains("notifications/turboism/job_completed"));
            assertTrue(ownerFrame.data().contains("\"domain\":\"export.moc\""));
            assertTrue(ownerFrame.data().contains("\"operationId\":\"op-42\""));

            otherStream.close();
            ownerStream.close();
        }
    }

    @Test
    void stdioBridgeForwardsServerPushedSseNotificationsToStdout() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        try (final McpHttpServer server = McpServerLauncher.start(dependencies(eventBus, false))) {
            final dev.turboism.sdk.mcp.McpStdioLaunch launch =
                    McpStdioBridge.launch(stateDir, new CapturingLogger()).orElseThrow();
            final List<String> command = new ArrayList<>();
            command.add(launch.command());
            command.addAll(launch.args());
            final Process process =
                    new ProcessBuilder(command).redirectErrorStream(false).start();
            try (PrintWriter stdin = new PrintWriter(
                            new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8), true);
                    BufferedReader stdout = new BufferedReader(
                            new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                stdin.println(Json.stringify(Map.of(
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
                                "clientInfo", Map.of("name", "bridge-sse-test", "version", "1")))));
                final String initReply = stdout.readLine();
                assertNotNull(initReply);
                assertTrue(initReply.contains("\"subscribe\":true"));

                stdin.println(Json.stringify(
                        Map.of("jsonrpc", "2.0", "method", "notifications/initialized", "params", Map.of())));

                stdin.println(Json.stringify(Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        2,
                        "method",
                        "resources/subscribe",
                        "params",
                        Map.of("uri", McpProductionDomainCatalog.ACTIVE_DOCUMENT))));
                final String subReply = stdout.readLine();
                assertNotNull(subReply);
                assertTrue(subReply.contains("\"id\":2"));

                // Publish EventBus updates until the bridge's companion SSE stream delivers one to stdout
                final CompletableFuture<String> notification = CompletableFuture.supplyAsync(() -> {
                    try {
                        for (String line = stdout.readLine(); line != null; line = stdout.readLine()) {
                            if (line.contains("notifications/resources/updated")) {
                                return line;
                            }
                        }
                        return null;
                    } catch (IOException e) {
                        return null;
                    }
                });

                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!notification.isDone() && System.nanoTime() < deadline) {
                    eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
                    try {
                        notification.get(100, TimeUnit.MILLISECONDS);
                    } catch (java.util.concurrent.TimeoutException ignored) {
                        // Companion SSE stream may still be completing its initial HTTP handshake.
                    }
                }
                final String pushed = notification.get(5, TimeUnit.SECONDS);
                assertNotNull(pushed);
                assertTrue(pushed.contains("notifications/resources/updated"));
                assertTrue(pushed.contains(McpProductionDomainCatalog.ACTIVE_DOCUMENT));
            } finally {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void modelUpdateAfterBridgeIgnoresUnconfirmedAndPublishesConfirmed() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        try (final McpEventBroker broker = new McpEventBroker();
                final McpEventBusBridge ignored = McpEventBusBridge.attach(eventBus, broker)) {
            broker.subscribe("session-1", McpProductionDomainCatalog.ACTIVE_DOCUMENT);
            final McpEventBroker.StreamHandle stream =
                    ((McpEventBroker.OpenResult.Opened) broker.openStream("session-1", OptionalLong.empty())).handle();
            final CubismOperationEvent updateOp = new CubismOperationEvent(
                    1L,
                    CubismOperation.UPDATE_MODEL,
                    CubismOperationOrigin.HOST_UI,
                    Optional.empty(),
                    Optional.empty());

            // Unconfirmed ModelUpdateEvent.After must be ignored; sentinel job event arrives first.
            eventBus.publish(new ModelUpdateEvent.After(updateOp, false));
            broker.publishJobCompleted(new McpJobEvent("session-1", "sentinel", "op-1", "COMPLETED", "OK", true));
            final McpEventBroker.StreamFrame first = stream.take();
            assertEquals(McpEventBroker.FrameKind.EVENT, first.kind());
            assertTrue(first.data().contains("notifications/turboism/job_completed"));

            // Confirmed ModelUpdateEvent.After must still publish resource update notifications.
            eventBus.publish(new ModelUpdateEvent.After(updateOp, true));
            final McpEventBroker.StreamFrame second = stream.take();
            assertEquals(McpEventBroker.FrameKind.EVENT, second.kind());
            assertTrue(second.data().contains("notifications/resources/updated"));
            assertTrue(second.data().contains(McpProductionDomainCatalog.ACTIVE_DOCUMENT));

            stream.close();
        }
    }
}
