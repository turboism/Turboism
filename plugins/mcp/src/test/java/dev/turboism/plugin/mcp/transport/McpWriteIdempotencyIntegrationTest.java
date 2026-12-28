package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end HTTP and stdio-bridge tests for protocol-level write idempotency and replay. */
final class McpWriteIdempotencyIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @TempDir
    Path stateDir;

    @Test
    void recoversCommittedWriteReceiptOverHttpAndClearsCacheOnSessionDelete() throws Exception {
        final AtomicInteger renameCount = new AtomicInteger();
        final MutableObjects objects = new MutableObjects() {
            @Override
            public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
                renameCount.incrementAndGet();
                return super.rename(target, name);
            }
        };
        objects.put(new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, "PartHead"), "Head", Optional.empty()));
        final FakeReadServices read = readsWithActiveModel();
        try (McpHttpServer server = McpServerLauncher.start(dependencies(objects, read))) {
            final String token = bearer();
            final String sessionId = initializeSession(server.endpoint(), token);

            final String writeBody = Json.stringify(Map.of(
                    "jsonrpc",
                    "2.0",
                    "id",
                    42,
                    "method",
                    "tools/call",
                    "params",
                    Map.of(
                            "name",
                            McpProductionDomainCatalog.WRITE,
                            "arguments",
                            Map.of(
                                    "operation", "rename",
                                    "expectedState", expectedState(),
                                    "kind", "part",
                                    "id", "PartHead",
                                    "name", "RecoveredHead"))));

            final HttpResponse<byte[]> first = post(server.endpoint(), token, sessionId, writeBody);
            assertEquals(200, first.statusCode());
            assertEquals(1, renameCount.get());
            assertEquals(1, server.requestRegistry().completedCount(sessionId));

            // Resending the exact same id + arguments replays the cached write receipt without a second host write.
            final HttpResponse<byte[]> replay = post(server.endpoint(), token, sessionId, writeBody);
            assertEquals(200, replay.statusCode());
            assertEquals(1, renameCount.get());
            final Map<?, ?> firstParsed = Json.parseObject(first.body());
            final Map<?, ?> replayParsed = Json.parseObject(replay.body());
            assertEquals(firstParsed, replayParsed, "Replayed response must match original write receipt");
            final Map<?, ?> replayResult = assertInstanceOf(Map.class, replayParsed.get("result"));
            final Map<?, ?> replayStructured = assertInstanceOf(Map.class, replayResult.get("structuredContent"));
            assertEquals(Boolean.TRUE, replayStructured.get("ok"));
            assertEquals("APPLIED", replayStructured.get("outcome"));

            // Reusing the same id with different arguments returns IDEMPOTENCY_CONFLICT without mutating the host.
            final String conflictBody = Json.stringify(Map.of(
                    "jsonrpc",
                    "2.0",
                    "id",
                    42,
                    "method",
                    "tools/call",
                    "params",
                    Map.of(
                            "name",
                            McpProductionDomainCatalog.WRITE,
                            "arguments",
                            Map.of(
                                    "operation", "rename",
                                    "expectedState", expectedState(),
                                    "kind", "part",
                                    "id", "PartHead",
                                    "name", "DifferentHead"))));
            final HttpResponse<byte[]> conflict = post(server.endpoint(), token, sessionId, conflictBody);
            assertEquals(200, conflict.statusCode());
            assertEquals(1, renameCount.get());
            final Map<?, ?> conflictError = assertInstanceOf(
                    Map.class, Json.parseObject(conflict.body()).get("error"));
            assertEquals(-32602, ((Number) conflictError.get("code")).intValue());
            final Map<?, ?> conflictData = assertInstanceOf(Map.class, conflictError.get("data"));
            assertEquals("IDEMPOTENCY_CONFLICT", conflictData.get("code"));

            // DELETE /mcp releases the session's idempotency cache immediately.
            final HttpResponse<byte[]> deleted = delete(server.endpoint(), token, sessionId);
            assertEquals(200, deleted.statusCode());
            assertEquals(0, server.requestRegistry().completedCount(sessionId));
        }
    }

    @Test
    void offloadsDuplicateInFlightHttpRetriesWithoutPinningHostWorkLane() throws Exception {
        final AtomicInteger renameCount = new AtomicInteger();
        final CountDownLatch writeEntered = new CountDownLatch(1);
        final CountDownLatch releaseWrite = new CountDownLatch(1);
        final MutableObjects objects = new MutableObjects() {
            @Override
            public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
                renameCount.incrementAndGet();
                writeEntered.countDown();
                try {
                    assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
                return super.rename(target, name);
            }
        };
        objects.put(new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, "PartHead"), "Head", Optional.empty()));
        final FakeReadServices read = readsWithActiveModel();
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        try (McpHttpServer server = McpServerLauncher.start(dependencies(objects, read))) {
            final String token = bearer();
            final String sessionId = initializeSession(server.endpoint(), token);

            final String writeBody = Json.stringify(Map.of(
                    "jsonrpc",
                    "2.0",
                    "id",
                    88,
                    "method",
                    "tools/call",
                    "params",
                    Map.of(
                            "name",
                            McpProductionDomainCatalog.WRITE,
                            "arguments",
                            Map.of(
                                    "operation", "rename",
                                    "expectedState", expectedState(),
                                    "kind", "part",
                                    "id", "PartHead",
                                    "name", "OffloadedHead"))));

            final Future<HttpResponse<byte[]>> primary =
                    pool.submit(() -> post(server.endpoint(), token, sessionId, writeBody));
            assertTrue(writeEntered.await(5, TimeUnit.SECONDS));

            // Launch 3 duplicate retries concurrently; if they consumed HOST_WORK_SLOTS (bound=3),
            // they would saturate the host-work lane and block further requests.
            final Future<HttpResponse<byte[]>> dup1 =
                    pool.submit(() -> post(server.endpoint(), token, sessionId, writeBody));
            final Future<HttpResponse<byte[]>> dup2 =
                    pool.submit(() -> post(server.endpoint(), token, sessionId, writeBody));
            final Future<HttpResponse<byte[]>> dup3 =
                    pool.submit(() -> post(server.endpoint(), token, sessionId, writeBody));

            // Wait briefly for duplicates to enter the offloaded await lane, then verify ping still succeeds
            // and hostWorkInFlight stays at 1 (only the primary write).
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (server.awaitRequestsInFlight() < 3 && System.nanoTime() < deadline) {
                Thread.sleep(20L);
            }
            assertEquals(1, server.hostWorkInFlight(), "Duplicate retries must not consume HOST_WORK_SLOTS");
            final HttpResponse<byte[]> ping = post(
                    server.endpoint(),
                    token,
                    sessionId,
                    Json.stringify(Map.of("jsonrpc", "2.0", "id", "ping-live", "method", "ping")));
            assertEquals(200, ping.statusCode());

            releaseWrite.countDown();
            final Map<?, ?> primaryBody =
                    Json.parseObject(primary.get(5, TimeUnit.SECONDS).body());
            for (Future<HttpResponse<byte[]>> dup : List.of(dup1, dup2, dup3)) {
                final HttpResponse<byte[]> response = dup.get(5, TimeUnit.SECONDS);
                assertEquals(200, response.statusCode());
                assertEquals(primaryBody, Json.parseObject(response.body()));
            }
            assertEquals(1, renameCount.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void bridgeReportsOutcomeUnknownOnDroppedResponseAndRecoversSameIdWithoutSecondWrite() throws Exception {
        final AtomicInteger renameCount = new AtomicInteger();
        final CountDownLatch writeCommitted = new CountDownLatch(1);
        final MutableObjects objects = new MutableObjects() {
            @Override
            public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
                renameCount.incrementAndGet();
                final ModelObjectDescriptor renamed = super.rename(target, name);
                writeCommitted.countDown();
                return renamed;
            }
        };
        objects.put(new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, "PartHead"), "Head", Optional.empty()));
        final FakeReadServices read = readsWithActiveModel();
        try (McpHttpServer server = McpServerLauncher.start(dependencies(objects, read));
                DroppingHttpProxy proxy =
                        new DroppingHttpProxy(server.endpoint().getPort(), writeCommitted)) {
            final Path bridgeStateDir = Files.createTempDirectory(stateDir, "bridge-state-");
            Files.writeString(bridgeStateDir.resolve(McpAccessToken.FILE_NAME), bearer(), StandardCharsets.UTF_8);
            Files.writeString(
                    bridgeStateDir.resolve("mcp-connection.json"),
                    Json.stringify(Map.of("endpoint", "http://127.0.0.1:" + proxy.port() + "/mcp")),
                    StandardCharsets.UTF_8);

            final Process process = new ProcessBuilder(
                            Path.of(System.getProperty("java.home"), "bin", javaExecutable())
                                    .toString(),
                            "-Dturboism.mcp.bridge.sse=false",
                            "-cp",
                            System.getProperty("java.class.path"),
                            McpStdioBridge.MAIN_CLASS,
                            bridgeStateDir.toString())
                    .start();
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
                                "clientInfo", Map.of("name", "bridge-test", "version", "1")))));
                final String initLine = stdout.readLine();
                assertNotNull(initLine);
                assertTrue(Json.parseObject(initLine.getBytes(StandardCharsets.UTF_8))
                        .containsKey("result"));

                stdin.println(Json.stringify(Map.of("jsonrpc", "2.0", "method", "notifications/initialized")));

                // Synchronize with a ping so notifications/initialized finishes through the proxy first.
                stdin.println(Json.stringify(Map.of("jsonrpc", "2.0", "id", 2, "method", "ping")));
                final String pingLine = stdout.readLine();
                assertNotNull(pingLine);
                assertTrue(Json.parseObject(pingLine.getBytes(StandardCharsets.UTF_8))
                        .containsKey("result"));

                // Arm the proxy to drop the response right after the server commits the write.
                proxy.dropNextResponse();
                final String writeFrame = Json.stringify(Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        "write-recover-1",
                        "method",
                        "tools/call",
                        "params",
                        Map.of(
                                "name",
                                McpProductionDomainCatalog.WRITE,
                                "arguments",
                                Map.of(
                                        "operation", "rename",
                                        "expectedState", expectedState(),
                                        "kind", "part",
                                        "id", "PartHead",
                                        "name", "BridgeRecoveredHead"))));
                stdin.println(writeFrame);

                final String droppedLine = stdout.readLine();
                assertNotNull(droppedLine);
                assertEquals(1, renameCount.get(), "Server committed the write before response disconnect");
                final Map<?, ?> droppedEnvelope = Json.parseObject(droppedLine.getBytes(StandardCharsets.UTF_8));
                assertEquals("write-recover-1", droppedEnvelope.get("id"));
                final Map<?, ?> bridgeError = assertInstanceOf(Map.class, droppedEnvelope.get("error"));
                assertEquals(-32000, ((Number) bridgeError.get("code")).intValue());
                final Map<?, ?> bridgeData = assertInstanceOf(Map.class, bridgeError.get("data"));
                assertEquals("OUTCOME_UNKNOWN", bridgeData.get("code"));
                assertEquals(Boolean.TRUE, bridgeData.get("retryWithSameId"));
                assertTrue(bridgeData.get("sessionId") instanceof String sid && !sid.isBlank());
                assertTrue(bridgeData.get("recovery") instanceof String hint && hint.contains("same id"));

                // Resend the exact same JSON-RPC frame with the same id to recover the committed receipt.
                stdin.println(writeFrame);
                final String recoveredLine = stdout.readLine();
                assertNotNull(recoveredLine);
                assertEquals(1, renameCount.get(), "Recovery must replay cached receipt without re-executing write");
                final Map<?, ?> recoveredEnvelope = Json.parseObject(recoveredLine.getBytes(StandardCharsets.UTF_8));
                assertEquals("write-recover-1", recoveredEnvelope.get("id"));
                final Map<?, ?> recoveredResult = assertInstanceOf(Map.class, recoveredEnvelope.get("result"));
                assertFalse(Boolean.TRUE.equals(recoveredResult.get("isError")));
                final Map<?, ?> recoveredStructured =
                        assertInstanceOf(Map.class, recoveredResult.get("structuredContent"));
                assertEquals(Boolean.TRUE, recoveredStructured.get("ok"));
                assertEquals("APPLIED", recoveredStructured.get("outcome"));
            } finally {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private McpServerLauncher.Dependencies dependencies(final MutableObjects objects, final FakeReadServices read) {
        return new McpServerLauncher.Dependencies(
                new CapturingLogger(),
                objects,
                read.hierarchy,
                read.selection,
                read.read,
                read.clipMasks,
                read.cubism,
                read.cubism.history(),
                WorkspaceService.unavailable(),
                WorkspaceLayoutService.unavailable(),
                McpServerLauncher.Dependencies.emptyDiagnostics(),
                EditorCommandService.unavailable(),
                FakeDirectUiScheduler.direct(),
                stateDir,
                0,
                120,
                false);
    }

    private static FakeReadServices readsWithActiveModel() {
        final FakeReadServices reads = new FakeReadServices();
        final ModelSnapshot model = new ModelSnapshot("model-1", "Model 1", List.of(), List.of(), List.of(), List.of());
        final DocumentSnapshot document = new DocumentSnapshot(
                "doc-1",
                "Doc 1",
                "model.cmo3",
                Optional.empty(),
                Optional.of(model),
                DocumentKind.MODEL,
                Optional.empty(),
                Optional.empty());
        reads.cubism.document(document);
        reads.cubism.model(model);
        final HistorySnapshot snapshot =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1L, 0L, 0, List.of(), false, false);
        reads.cubism.history((CubismHistory) java.lang.reflect.Proxy.newProxyInstance(
                CubismHistory.class.getClassLoader(),
                new Class<?>[] {CubismHistory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "snapshot" -> snapshot;
                    case "toString" -> "ActiveFakeHistory";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                }));
        return reads;
    }

    private static Map<String, Object> expectedState() {
        return Map.of("documentId", "doc-1", "modelId", "model-1", "historyGeneration", 1, "historyRevision", 0);
    }

    private String bearer() throws IOException {
        return Files.readString(stateDir.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                .strip();
    }

    private static String initializeSession(final URI endpoint, final String token) throws Exception {
        final String initBody = Json.stringify(Map.of(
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
                        "clientInfo", Map.of("name", "idempotency-test", "version", "1"))));
        final HttpClient client =
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        final HttpResponse<byte[]> init = client.send(
                HttpRequest.newBuilder(endpoint)
                        .timeout(TIMEOUT)
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .header("Authorization", "Bearer " + token)
                        .POST(HttpRequest.BodyPublishers.ofString(initBody, StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, init.statusCode());
        final String sessionId = init.headers().firstValue("MCP-Session-Id").orElseThrow();
        final HttpResponse<byte[]> initialized = post(
                endpoint,
                token,
                sessionId,
                Json.stringify(Map.of("jsonrpc", "2.0", "method", "notifications/initialized")));
        assertEquals(202, initialized.statusCode());
        return sessionId;
    }

    private static HttpResponse<byte[]> post(
            final URI endpoint, final String token, final String sessionId, final String json) throws Exception {
        final HttpClient client =
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        return client.send(
                HttpRequest.newBuilder(endpoint)
                        .timeout(TIMEOUT)
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .header("Authorization", "Bearer " + token)
                        .header("MCP-Session-Id", sessionId)
                        .header("MCP-Protocol-Version", McpProtocol.VERSION)
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static HttpResponse<byte[]> delete(final URI endpoint, final String token, final String sessionId)
            throws Exception {
        final HttpClient client =
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        return client.send(
                HttpRequest.newBuilder(endpoint)
                        .timeout(TIMEOUT)
                        .header("Authorization", "Bearer " + token)
                        .header("MCP-Session-Id", sessionId)
                        .header("MCP-Protocol-Version", McpProtocol.VERSION)
                        .DELETE()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String javaExecutable() {
        return System.getProperty("os.name", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("win")
                ? "java.exe"
                : "java";
    }

    /**
     * Minimal loopback TCP proxy that relays HTTP/1.1 traffic to {@link McpHttpServer} and can
     * abruptly sever the client socket after the server commits a write, simulating a lost response.
     */
    private static final class DroppingHttpProxy implements AutoCloseable {
        private final ServerSocket listener;
        private final int targetPort;
        private final CountDownLatch writeCommitted;
        private final AtomicBoolean dropNext = new AtomicBoolean();
        private final AtomicBoolean closed = new AtomicBoolean();
        private final Thread acceptThread;

        private DroppingHttpProxy(final int targetPort, final CountDownLatch writeCommitted) throws IOException {
            this.targetPort = targetPort;
            this.writeCommitted = writeCommitted;
            this.listener = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            this.acceptThread = new Thread(this::acceptLoop, "dropping-http-proxy");
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        }

        private int port() {
            return listener.getLocalPort();
        }

        private void dropNextResponse() {
            dropNext.set(true);
        }

        private void acceptLoop() {
            while (!closed.get()) {
                try {
                    final Socket client = listener.accept();
                    final Thread handler = new Thread(() -> relayConnection(client), "dropping-http-proxy-conn");
                    handler.setDaemon(true);
                    handler.start();
                } catch (IOException ignored) {
                    if (closed.get()) break;
                }
            }
        }

        private void relayConnection(final Socket client) {
            try (client;
                    Socket upstream = new Socket("127.0.0.1", targetPort)) {
                final Thread clientToUpstream = new Thread(() -> pipe(client, upstream, false), "proxy-c2u");
                clientToUpstream.setDaemon(true);
                clientToUpstream.start();
                pipe(upstream, client, true);
                clientToUpstream.join(1_000L);
            } catch (IOException | InterruptedException ignored) {
                // Connection closed or intentionally severed.
            }
        }

        private void pipe(final Socket source, final Socket sink, final boolean serverToClient) {
            try {
                final InputStream in = source.getInputStream();
                final OutputStream out = sink.getOutputStream();
                final byte[] buffer = new byte[4096];
                for (int read; (read = in.read(buffer)) >= 0; ) {
                    if (serverToClient && dropNext.compareAndSet(true, false)) {
                        // Wait until the write has committed and the server has produced its response,
                        // then drop the socket without delivering the HTTP response to the bridge.
                        writeCommitted.await(5, TimeUnit.SECONDS);
                        sink.close();
                        return;
                    }
                    out.write(buffer, 0, read);
                    out.flush();
                }
            } catch (IOException | InterruptedException ignored) {
                // Socket closed.
            }
        }

        @Override
        public void close() throws IOException {
            closed.set(true);
            listener.close();
        }
    }
}
