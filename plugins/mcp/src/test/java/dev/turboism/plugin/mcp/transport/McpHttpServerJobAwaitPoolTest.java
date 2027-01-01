package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.CapturingLogger;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.FakeReadServices;
import static dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures.MutableObjects;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageRegistrationDomain;
import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageRegistrationSchemas;
import dev.turboism.plugin.mcp.domain.session.document.McpDocumentLifecycleDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpPsdRoundTripDomain;
import dev.turboism.plugin.mcp.domain.session.export.McpMocExportDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileError;
import dev.turboism.sdk.ui.UserFileErrorCode;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.UserFileWriteResult;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that long-polling {@code DIRECT} + {@code READ} job-status queries with
 * {@code awaitTimeoutMs > 0} are handed off to the bounded {@code awaitExecutor} pool without
 * starving {@code HTTP_THREADS} or {@code HOST_WORK_SLOTS}.
 */
final class McpHttpServerJobAwaitPoolTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final long WAIT_CONDITION_TIMEOUT_MS = 10_000L;

    @TempDir
    Path stateDir;

    @Test
    void registeredToolsCacheSupportsJobAwaitAndTimeoutHelperValidatesBounds() throws Exception {
        assertFalse(McpJobAwait.hasPositiveTimeout(null));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of()));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, 0)));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, -1)));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS + 1)));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, 1.5)));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, "1000")));
        assertFalse(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, Double.NaN)));
        assertTrue(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, 1)));
        assertTrue(McpJobAwait.hasPositiveTimeout(Map.of(McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS)));

        final PendingUserFiles files = new PendingUserFiles();
        try (McpHttpServer server = start(FakeDirectUiScheduler.direct(), files)) {
            final HttpClient client = newClient();
            // Trigger warmup completion via initialize
            initializeSession(client, server.endpoint());
            final McpToolDispatcher catalog = server.toolCatalog();
            assertNotNull(catalog);

            final List<String> expectedAwaitTools = List.of(
                    McpAtlasDomain.RESULT,
                    McpMocExportDomain.RESULT,
                    McpAnimationExportDomain.RESULT,
                    McpAnimationExportDomain.MEDIA_RESULT,
                    McpAnimationExportDomain.COLLECTED_RESULT,
                    McpFileGrantDomain.STATUS,
                    McpPsdRoundTripDomain.STATUS);
            for (String toolName : expectedAwaitTools) {
                final McpRegisteredTool tool = catalog.registration(toolName);
                assertTrue(tool.supportsJobAwait(), toolName + " must cache supportsJobAwait=true");
                assertEquals(McpExecutionAffinity.DIRECT, tool.affinity(), toolName);
                assertEquals(McpOperationEffect.READ, tool.effect(), toolName);
            }

            final McpRegisteredTool imageResultTool = McpRegisteredTool.typed(
                    McpImageRegistrationSchemas.definition(McpImageRegistrationDomain.RESULT),
                    McpOperationEffect.READ,
                    McpExecutionAffinity.DIRECT,
                    false,
                    McpVersionSupport.unscoped(),
                    new McpExecutionBridge(FakeDirectUiScheduler.direct()),
                    args -> Map.of());
            assertTrue(imageResultTool.supportsJobAwait(), McpImageRegistrationDomain.RESULT + " must support await");

            assertFalse(catalog.registration(McpFileGrantDomain.REQUEST).supportsJobAwait());
            assertFalse(catalog.registration(McpFileGrantDomain.REVOKE).supportsJobAwait());
            assertFalse(catalog.registration(McpDocumentLifecycleDomain.READ).supportsJobAwait());
        }
    }

    @Test
    void concurrentLongPollsDoNotBlockPingInstantStatusCancelOrSessionDelete() throws Exception {
        final PendingUserFiles files = new PendingUserFiles();
        try (McpHttpServer server = start(FakeDirectUiScheduler.direct(), files)) {
            final HttpClient client = newClient();
            final String token = bearer();
            final String session = initializeSession(client, server.endpoint());
            startPendingGrant(client, server.endpoint(), token, session, 10, "grant-op-1");

            final int concurrentAwaits = 5; // > HTTP_THREADS (4)
            final ExecutorService callers = Executors.newFixedThreadPool(concurrentAwaits, daemonFactory("await-c-"));
            try {
                final List<Future<HttpResponse<byte[]>>> pendingAwaits = new ArrayList<>();
                for (int i = 0; i < concurrentAwaits; i++) {
                    final int reqId = 100 + i;
                    pendingAwaits.add(callers.submit(() -> toolCall(
                            client,
                            server.endpoint(),
                            token,
                            session,
                            reqId,
                            McpFileGrantDomain.STATUS,
                            Map.of("operationId", "grant-op-1", McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS),
                            Duration.ofSeconds(15))));
                }
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == concurrentAwaits,
                        "expected " + concurrentAwaits + " in-flight await requests, saw "
                                + server.awaitRequestsInFlight());

                // 1. ping responds promptly on HTTP_THREADS
                final HttpResponse<byte[]> ping = post(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        Map.of("jsonrpc", "2.0", "id", 200, "method", "ping", "params", Map.of()),
                        Duration.ofSeconds(2));
                assertEquals(200, ping.statusCode());

                // 2. instant status query (awaitTimeoutMs = 0) responds promptly on HTTP_THREADS
                final HttpResponse<byte[]> instant = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        201,
                        McpFileGrantDomain.STATUS,
                        Map.of("operationId", "grant-op-1", McpJobAwait.PARAM, 0),
                        Duration.ofSeconds(2));
                assertEquals(200, instant.statusCode());
                assertEquals("PENDING", structured(instant).get("state"));

                // 3. *.cancel tool responds promptly on HTTP_THREADS
                final HttpResponse<byte[]> cancelTool = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        202,
                        McpAtlasDomain.CANCEL,
                        Map.of("operationId", "missing-atlas-op"),
                        Duration.ofSeconds(2));
                assertEquals(200, cancelTool.statusCode());

                // 4. DELETE /mcp responds promptly on HTTP_THREADS and releases session state
                final HttpResponse<byte[]> deleted = delete(client, server.endpoint(), token, session);
                assertEquals(200, deleted.statusCode());

                // Session deletion retires the pending grant, waking all 5 long-polls cleanly.
                for (Future<HttpResponse<byte[]>> pending : pendingAwaits) {
                    final HttpResponse<byte[]> response = pending.get(5, TimeUnit.SECONDS);
                    assertEquals(200, response.statusCode());
                }
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == 0,
                        "await slots must be released after completion, saw " + server.awaitRequestsInFlight());
            } finally {
                files.completeCanceled();
                callers.shutdownNow();
            }
        }
    }

    @Test
    void saturatedHostWorkAndConcurrentLongPollsStillAllowCancellationAndReleaseSlot() throws Exception {
        final StalledUi host = new StalledUi();
        final PendingUserFiles files = new PendingUserFiles();
        try (McpHttpServer server = start(host, files)) {
            final HttpClient client = newClient();
            final String token = bearer();
            final String session = initializeSession(client, server.endpoint());
            startPendingGrant(client, server.endpoint(), token, session, 11, "grant-op-host");

            final ExecutorService hostCallers =
                    Executors.newFixedThreadPool(server.hostWorkBound(), daemonFactory("host-c-"));
            final ExecutorService awaitCallers = Executors.newFixedThreadPool(4, daemonFactory("await-h-"));
            try {
                // Saturate all 3 HOST_WORK_SLOTS
                for (int i = 0; i < server.hostWorkBound(); i++) {
                    final int reqId = 300 + i;
                    hostCallers.submit(() -> toolCall(
                            client,
                            server.endpoint(),
                            token,
                            session,
                            reqId,
                            McpDocumentLifecycleDomain.READ,
                            Map.of(),
                            Duration.ofSeconds(30)));
                }
                awaitCondition(
                        () -> host.submitted() >= server.hostWorkBound(),
                        "expected host work slots to saturate, submitted=" + host.submitted());

                // Start 4 concurrent long-polls while all HOST_WORK_SLOTS are occupied
                final List<Future<HttpResponse<byte[]>>> pendingAwaits = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    final int reqId = 400 + i;
                    pendingAwaits.add(awaitCallers.submit(() -> toolCall(
                            client,
                            server.endpoint(),
                            token,
                            session,
                            reqId,
                            McpFileGrantDomain.STATUS,
                            Map.of("operationId", "grant-op-host", McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS),
                            Duration.ofSeconds(30))));
                }
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == 4,
                        "expected 4 in-flight await requests, saw " + server.awaitRequestsInFlight());

                // ping and instant status still answer without deadlock
                final HttpResponse<byte[]> ping = post(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        Map.of("jsonrpc", "2.0", "id", 450, "method", "ping", "params", Map.of()),
                        Duration.ofSeconds(2));
                assertEquals(200, ping.statusCode());

                final HttpResponse<byte[]> instant = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        451,
                        McpFileGrantDomain.STATUS,
                        Map.of("operationId", "grant-op-host", McpJobAwait.PARAM, 0),
                        Duration.ofSeconds(2));
                assertEquals(200, instant.statusCode());
                assertEquals("PENDING", structured(instant).get("state"));

                // Send notifications/cancelled for request 400 -> must wake immediately and release its slot
                final long cancelStartNanos = System.nanoTime();
                final HttpResponse<byte[]> cancelNotification = post(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "method",
                                "notifications/cancelled",
                                "params",
                                Map.of("requestId", 400, "reason", "user cancelled")),
                        Duration.ofSeconds(2));
                assertEquals(202, cancelNotification.statusCode());

                final HttpResponse<byte[]> cancelledReply = pendingAwaits.get(0).get(2, TimeUnit.SECONDS);
                final long cancelElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cancelStartNanos);
                assertEquals(200, cancelledReply.statusCode());
                assertTrue(
                        cancelElapsedMs < 1_000L,
                        "notifications/cancelled must wake await promptly, took " + cancelElapsedMs + "ms");
                final Map<String, Object> result =
                        object(object(Json.parseObject(cancelledReply.body())).get("result"));
                assertEquals(Boolean.TRUE, result.get("isError"));

                awaitCondition(
                        () -> server.awaitRequestsInFlight() == 3,
                        "cancelling request 400 must release its await slot, saw " + server.awaitRequestsInFlight());

                // Complete the underlying job and verify remaining 3 long-polls finish cleanly
                files.completeCanceled();
                for (int i = 1; i < pendingAwaits.size(); i++) {
                    final HttpResponse<byte[]> reply = pendingAwaits.get(i).get(5, TimeUnit.SECONDS);
                    assertEquals(200, reply.statusCode());
                    assertEquals("CANCELED", structured(reply).get("state"));
                }
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == 0,
                        "all await slots must be released after job completion, saw " + server.awaitRequestsInFlight());
            } finally {
                files.completeCanceled();
                hostCallers.shutdownNow();
                awaitCallers.shutdownNow();
            }
        }
    }

    @Test
    void rejectsOverflowWith503RetryAfterAndReusesReleasedSlots() throws Exception {
        final PendingUserFiles files = new PendingUserFiles();
        try (McpHttpServer server = start(FakeDirectUiScheduler.direct(), files)) {
            final HttpClient client = newClient();
            final String token = bearer();
            final String session = initializeSession(client, server.endpoint());
            startPendingGrant(client, server.endpoint(), token, session, 12, "grant-op-bound");

            final int bound = server.awaitRequestBound();
            assertEquals(McpHttpServer.MAX_AWAIT_REQUESTS, bound);
            final ExecutorService callers = Executors.newFixedThreadPool(bound, daemonFactory("await-cap-"));
            try {
                final List<Future<HttpResponse<byte[]>>> pendingAwaits = new ArrayList<>();
                for (int i = 0; i < bound; i++) {
                    final int reqId = 600 + i;
                    pendingAwaits.add(callers.submit(() -> toolCall(
                            client,
                            server.endpoint(),
                            token,
                            session,
                            reqId,
                            McpFileGrantDomain.STATUS,
                            Map.of("operationId", "grant-op-bound", McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS),
                            Duration.ofSeconds(30))));
                }
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == bound,
                        "expected all " + bound + " await slots occupied, saw " + server.awaitRequestsInFlight());

                // 17th long-poll immediately receives HTTP 503 with Retry-After: 1
                final HttpResponse<byte[]> overflow = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        700,
                        McpFileGrantDomain.STATUS,
                        Map.of("operationId", "grant-op-bound", McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS),
                        Duration.ofSeconds(2));
                assertEquals(503, overflow.statusCode());
                assertEquals("1", overflow.headers().firstValue("Retry-After").orElse(""));

                // Instant status query (awaitTimeoutMs = 0) and invalid awaitTimeoutMs stay on fast path
                final HttpResponse<byte[]> instant = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        701,
                        McpFileGrantDomain.STATUS,
                        Map.of("operationId", "grant-op-bound", McpJobAwait.PARAM, 0),
                        Duration.ofSeconds(2));
                assertEquals(200, instant.statusCode());
                assertEquals("PENDING", structured(instant).get("state"));

                final HttpResponse<byte[]> invalidTimeout = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        702,
                        McpFileGrantDomain.STATUS,
                        Map.of("operationId", "grant-op-bound", McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS + 1),
                        Duration.ofSeconds(2));
                assertEquals(200, invalidTimeout.statusCode());

                // Cancel one in-flight request to free a slot
                assertEquals(
                        202,
                        post(
                                        client,
                                        server.endpoint(),
                                        token,
                                        session,
                                        Map.of(
                                                "jsonrpc",
                                                "2.0",
                                                "method",
                                                "notifications/cancelled",
                                                "params",
                                                Map.of("requestId", 600)),
                                        Duration.ofSeconds(2))
                                .statusCode());
                assertEquals(200, pendingAwaits.get(0).get(2, TimeUnit.SECONDS).statusCode());
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == bound - 1,
                        "slot must be freed after cancellation, saw " + server.awaitRequestsInFlight());

                // Reuse the freed slot with a short timeout (50ms) and verify it times out and releases again
                final HttpResponse<byte[]> timedOut = toolCall(
                        client,
                        server.endpoint(),
                        token,
                        session,
                        703,
                        McpFileGrantDomain.STATUS,
                        Map.of("operationId", "grant-op-bound", McpJobAwait.PARAM, 50),
                        Duration.ofSeconds(2));
                assertEquals(200, timedOut.statusCode());
                assertEquals("PENDING", structured(timedOut).get("state"));
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == bound - 1,
                        "slot must be released after timeout, saw " + server.awaitRequestsInFlight());

                // Complete the grant and verify all remaining slots drain cleanly
                files.completeCanceled();
                for (int i = 1; i < pendingAwaits.size(); i++) {
                    assertEquals(
                            200, pendingAwaits.get(i).get(5, TimeUnit.SECONDS).statusCode());
                }
                awaitCondition(
                        () -> server.awaitRequestsInFlight() == 0,
                        "all await slots must drain after completion, saw " + server.awaitRequestsInFlight());
            } finally {
                files.completeCanceled();
                callers.shutdownNow();
            }
        }
    }

    @Test
    void closeInterruptsActiveLongPollsCleanlyWithoutHangingOrLeakingNonDaemonThreads() throws Exception {
        final PendingUserFiles files = new PendingUserFiles();
        final McpHttpServer server = start(FakeDirectUiScheduler.direct(), files);
        final HttpClient client = newClient();
        final ExecutorService callers = Executors.newFixedThreadPool(4, daemonFactory("await-close-"));
        try {
            final String token = bearer();
            final String session = initializeSession(client, server.endpoint());
            startPendingGrant(client, server.endpoint(), token, session, 13, "grant-op-close");

            final List<Future<?>> pendingAwaits = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                final int reqId = 800 + i;
                pendingAwaits.add(callers.submit(() -> {
                    try {
                        return toolCall(
                                client,
                                server.endpoint(),
                                token,
                                session,
                                reqId,
                                McpFileGrantDomain.STATUS,
                                Map.of("operationId", "grant-op-close", McpJobAwait.PARAM, McpJobAwait.MAX_TIMEOUT_MS),
                                Duration.ofSeconds(30));
                    } catch (Exception expectedOnShutdown) {
                        return null;
                    }
                }));
            }
            awaitCondition(
                    () -> server.awaitRequestsInFlight() == 4,
                    "expected 4 active long-polls before close, saw " + server.awaitRequestsInFlight());

            // Verify all await worker threads are daemon threads
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.getName().startsWith("turboism-mcp-await-")) {
                    assertTrue(thread.isDaemon(), "await worker thread must be daemon: " + thread.getName());
                }
            }

            final long closeStartNanos = System.nanoTime();
            server.close();
            final long closeElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - closeStartNanos);
            assertTrue(
                    closeElapsedMs < 5_000L, "close() must not block on active awaits, took " + closeElapsedMs + "ms");

            // All in-flight client calls must unblock promptly rather than waiting 60s
            for (Future<?> pending : pendingAwaits) {
                pending.get(5, TimeUnit.SECONDS);
            }
            awaitCondition(
                    () -> server.awaitRequestsInFlight() == 0,
                    "await slots must be released after close(), saw " + server.awaitRequestsInFlight());
        } finally {
            server.close();
            files.completeCanceled();
            callers.shutdownNow();
        }
    }

    private McpHttpServer start(final UiScheduler host, final UserFileAccessService userFiles) throws Exception {
        final FakeReadServices reads = new FakeReadServices();
        return McpServerLauncher.start(new McpServerLauncher.Dependencies(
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
                host,
                stateDir,
                0,
                2400,
                false,
                userFiles));
    }

    private String bearer() throws IOException {
        return Files.readString(stateDir.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                .strip();
    }

    private HttpClient newClient() {
        return HttpClient.newBuilder()
                .executor(Executors.newCachedThreadPool(daemonFactory("http-client-")))
                .build();
    }

    private String initializeSession(final HttpClient client, final URI endpoint) throws Exception {
        final HttpResponse<byte[]> init = post(
                client,
                endpoint,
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
                                "protocolVersion",
                                McpProtocol.VERSION,
                                "capabilities",
                                Map.of(),
                                "clientInfo",
                                Map.of("name", "await-pool-test", "version", "1"))),
                REQUEST_TIMEOUT);
        assertEquals(200, init.statusCode());
        final String session = init.headers().firstValue("MCP-Session-Id").orElseThrow();
        final HttpResponse<byte[]> initialized = post(
                client,
                endpoint,
                null,
                session,
                Map.of("jsonrpc", "2.0", "method", "notifications/initialized"),
                REQUEST_TIMEOUT);
        assertEquals(202, initialized.statusCode());
        return session;
    }

    private void startPendingGrant(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String session,
            final int id,
            final String operationId)
            throws Exception {
        final HttpResponse<byte[]> response = toolCall(
                client,
                endpoint,
                token,
                session,
                id,
                McpFileGrantDomain.REQUEST,
                Map.of(
                        "operationId",
                        operationId,
                        "mode",
                        "READ",
                        "purpose",
                        "await pool test",
                        "allowedExtensions",
                        List.of("png")),
                REQUEST_TIMEOUT);
        assertEquals(200, response.statusCode());
        assertEquals("PENDING", structured(response).get("state"));
    }

    private HttpResponse<byte[]> toolCall(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String session,
            final int id,
            final String tool,
            final Map<String, Object> args,
            final Duration timeout)
            throws Exception {
        return post(
                client,
                endpoint,
                token,
                session,
                Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        id,
                        "method",
                        "tools/call",
                        "params",
                        Map.of("name", tool, "arguments", args)),
                timeout);
    }

    private HttpResponse<byte[]> post(
            final HttpClient client,
            final URI endpoint,
            final String token,
            final String session,
            final Map<String, Object> body,
            final Duration timeout)
            throws Exception {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(timeout)
                .header("Accept", "application/json, text/event-stream")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(Json.bytes(body)));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (session != null) {
            builder.header("MCP-Session-Id", session).header("MCP-Protocol-Version", McpProtocol.VERSION);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> delete(
            final HttpClient client, final URI endpoint, final String token, final String session) throws Exception {
        return client.send(
                HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofSeconds(2))
                        .header("MCP-Session-Id", session)
                        .header("Authorization", "Bearer " + token)
                        .DELETE()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void awaitCondition(final java.util.function.BooleanSupplier condition, final String message) {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_CONDITION_TIMEOUT_MS);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError(message);
            }
            try {
                Thread.sleep(10L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
    }

    private static java.util.concurrent.ThreadFactory daemonFactory(final String prefix) {
        final AtomicInteger seq = new AtomicInteger();
        return task -> {
            final Thread thread = new Thread(task, prefix + seq.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    private static Map<String, Object> structured(final HttpResponse<byte[]> response) {
        final Map<String, Object> envelope = object(Json.parseObject(response.body()));
        return object(object(envelope.get("result")).get("structuredContent"));
    }

    /** Controllable async user-file chooser whose completion future stays pending until released. */
    private static final class PendingUserFiles implements UserFileAccessService {
        private final CompletableFuture<UserFileRequestResult> pending = new CompletableFuture<>();

        void completeCanceled() {
            pending.complete(
                    new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            return pending;
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(new UserFileReadResult<>(
                    Optional.empty(),
                    Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "unused")),
                    false));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(new UserFileReadResult<>(
                    Optional.empty(),
                    Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "unused")),
                    false));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(
                    false, Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "unused"))));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(
                final UserFileHandle handle, final byte[] content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(
                    false, Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "unused"))));
        }
    }

    /** Records host work and never runs it, standing in for a busy host thread. */
    private static final class StalledUi implements UiScheduler {
        private final AtomicInteger submitted = new AtomicInteger();

        int submitted() {
            return submitted.get();
        }

        @Override
        public Registration runOnUiThread(final Runnable work) {
            submitted.incrementAndGet();
            return () -> {};
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
            return runOnUiThread(work);
        }
    }
}
