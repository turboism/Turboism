package dev.turboism.plugin.mcp.support;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpCallCliTest {

    @TempDir
    Path tempDir;

    private static Map<String, Map<String, Object>> sampleSchemas() {
        final Map<String, Object> renderSchema = Map.of(
                "type",
                "object",
                "additionalProperties",
                false,
                "required",
                List.of("width"),
                "properties",
                Map.of(
                        "width",
                        Map.of("type", "integer", "minimum", 1, "maximum", 4096),
                        "scale",
                        Map.of("type", "number"),
                        "includeHidden",
                        Map.of("type", "boolean"),
                        "label",
                        Map.of("type", "string"),
                        "tags",
                        Map.of("type", "array", "items", Map.of("type", "string")),
                        "meta",
                        Map.of("type", "object")));
        final Map<String, Object> echoSchema = Map.of(
                "type",
                "object",
                "additionalProperties",
                false,
                "properties",
                Map.of("message", Map.of("type", "string")));
        return Map.of(
                "turboism.test.render", renderSchema,
                "turboism.test.echo", echoSchema);
    }

    @Test
    void rejectsInvalidArgumentsBeforeSendingAnyHttpRequest() throws Exception {
        final AtomicInteger requestCount = new AtomicInteger();
        try (FakeMcpServer server = FakeMcpServer.start((method, params, exchange) -> {
            requestCount.incrementAndGet();
            return FakeMcpServer.jsonResult(Map.of("content", List.of()));
        })) {
            final Path stateDir = writeStateDir("valid-token", server.endpoint());
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();

            final int code = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {"turboism.test.render", "--state-dir", stateDir.toString(), "--width", "99999"},
                    InputStreamEmpty(),
                    utf8PrintStream(out),
                    utf8PrintStream(err),
                    Map.of());

            assertEquals(McpCallCli.EXIT_USAGE_ERROR, code);
            assertEquals(0, requestCount.get(), "No HTTP request may be sent when McpJsonSchema rejects args");
            final Map<String, Object> json = parseJsonObject(out.toString(StandardCharsets.UTF_8));
            assertEquals(Boolean.FALSE, json.get("ok"));
            final Map<String, Object> error = McpBridgeHelpCodec.asStringMap((Map<?, ?>) json.get("error"));
            assertEquals("INVALID_ARGUMENTS", error.get("code"));
        }
    }

    @Test
    void coercesSchemaDrivenFlagsAndMergesBodyJson() throws Exception {
        final AtomicReference<Map<String, Object>> capturedArgs = new AtomicReference<>();
        final List<String> seenMethods = new CopyOnWriteArrayList<>();
        try (FakeMcpServer server = FakeMcpServer.start((method, params, exchange) -> {
            seenMethods.add(method);
            if ("tools/call".equals(method)) {
                capturedArgs.set(McpBridgeHelpCodec.asStringMap((Map<?, ?>) params.get("arguments")));
                return FakeMcpServer.jsonResult(
                        Map.of("content", List.of(Map.of("type", "text", "text", "ok")), "isError", false));
            }
            return FakeMcpServer.jsonResult(Map.of());
        })) {
            final Path stateDir = writeStateDir("secret-token", server.endpoint());
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();

            final int code = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {
                        "turboism.test.render",
                        "--state-dir",
                        stateDir.toString(),
                        "--body-json",
                        "{\"label\":\"base\",\"width\":256}",
                        "--width",
                        "512",
                        "--scale",
                        "1.5",
                        "--include-hidden",
                        "--tags",
                        "front",
                        "--tags",
                        "pose",
                        "--meta",
                        "{\"author\":\"agent\"}"
                    },
                    InputStreamEmpty(),
                    utf8PrintStream(out),
                    utf8PrintStream(err),
                    Map.of());

            assertEquals(McpCallCli.EXIT_OK, code, err.toString(StandardCharsets.UTF_8));
            assertEquals(List.of("initialize", "notifications/initialized", "tools/call", "DELETE"), seenMethods);
            final Map<String, Object> sent = capturedArgs.get();
            assertNotNull(sent);
            assertEquals(512L, ((Number) sent.get("width")).longValue());
            assertEquals(1.5, sent.get("scale"));
            assertEquals(Boolean.TRUE, sent.get("includeHidden"));
            assertEquals("base", sent.get("label"));
            assertEquals(List.of("front", "pose"), sent.get("tags"));
            assertEquals(Map.of("author", "agent"), sent.get("meta"));
        }
    }

    @Test
    void decodesAndSavesPngJpegAndWebpImagesToOutDirAndSupportsInlineImages() throws Exception {
        final byte[] pngBytes = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        final byte[] jpegBytes = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        final byte[] webpBytes = "RIFF\0\0\0\0WEBP".getBytes(StandardCharsets.US_ASCII);
        final String pngB64 = Base64.getEncoder().encodeToString(pngBytes);
        final String jpegB64 = Base64.getEncoder().encodeToString(jpegBytes);
        final String webpB64 = Base64.getEncoder().encodeToString(webpBytes);

        try (FakeMcpServer server = FakeMcpServer.start((method, params, exchange) -> FakeMcpServer.jsonResult(Map.of(
                "content",
                List.of(
                        Map.of("type", "text", "text", "rendered"),
                        Map.of("type", "image", "mimeType", "image/png", "data", pngB64),
                        Map.of("type", "image", "mimeType", "image/jpeg", "data", jpegB64),
                        Map.of("type", "image", "mimeType", "image/webp", "data", webpB64)))))) {
            final Path stateDir = writeStateDir("img-token", server.endpoint());
            final Path outDir = tempDir.resolve("shots");
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();

            final int code = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {
                        "turboism.test.render",
                        "--state-dir",
                        stateDir.toString(),
                        "--out-dir",
                        outDir.toString(),
                        "--width",
                        "128"
                    },
                    InputStreamEmpty(),
                    utf8PrintStream(out),
                    utf8PrintStream(err),
                    Map.of());

            assertEquals(McpCallCli.EXIT_OK, code);
            final Map<String, Object> json = parseJsonObject(out.toString(StandardCharsets.UTF_8));
            assertEquals(Boolean.TRUE, json.get("ok"));
            final List<String> images = McpBridgeHelpCodec.listOfStrings(json.get("images"));
            assertEquals(3, images.size());
            assertTrue(images.get(0).endsWith(".png"));
            assertTrue(images.get(1).endsWith(".jpg"));
            assertTrue(images.get(2).endsWith(".webp"));
            assertArrayEquals(pngBytes, Files.readAllBytes(Path.of(images.get(0))));
            assertArrayEquals(jpegBytes, Files.readAllBytes(Path.of(images.get(1))));
            assertArrayEquals(webpBytes, Files.readAllBytes(Path.of(images.get(2))));

            final Map<String, Object> resultObj = McpBridgeHelpCodec.asStringMap((Map<?, ?>) json.get("result"));
            final List<Map<String, Object>> content = McpBridgeHelpCodec.listOfMaps(resultObj.get("content"));
            assertNull(content.get(1).get("data"), "Base64 payload must be stripped when saved to disk");
            assertEquals(images.get(0), content.get(1).get("path"));

            // Now verify --inline-images preserves Base64 and writes no files.
            final Path inlineDir = tempDir.resolve("inline-unused");
            final ByteArrayOutputStream inlineOut = new ByteArrayOutputStream();
            final int inlineCode = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {
                        "turboism.test.render",
                        "--state-dir",
                        stateDir.toString(),
                        "--out-dir",
                        inlineDir.toString(),
                        "--inline-images",
                        "--width",
                        "128"
                    },
                    InputStreamEmpty(),
                    utf8PrintStream(inlineOut),
                    utf8PrintStream(err),
                    Map.of());

            assertEquals(McpCallCli.EXIT_OK, inlineCode);
            assertFalse(Files.exists(inlineDir));
            final Map<String, Object> inlineJson = parseJsonObject(inlineOut.toString(StandardCharsets.UTF_8));
            assertNull(inlineJson.get("images"));
            final Map<String, Object> inlineResult =
                    McpBridgeHelpCodec.asStringMap((Map<?, ?>) inlineJson.get("result"));
            final List<Map<String, Object>> inlineContent = McpBridgeHelpCodec.listOfMaps(inlineResult.get("content"));
            assertEquals(pngB64, inlineContent.get(1).get("data"));
        }
    }

    @Test
    void readsEventDrivenSseToolCallResponseWithoutPolling() throws Exception {
        try (FakeMcpServer server = FakeMcpServer.start((method, params, exchange) -> {
            if ("tools/call".equals(method)) {
                return FakeMcpServer.sseResult(
                        "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\",\"params\":{\"progress\":50}}",
                        "{\"jsonrpc\":\"2.0\",\"id\":__ID__,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"done-via-sse\"}]}}");
            }
            return FakeMcpServer.jsonResult(Map.of());
        })) {
            final Path stateDir = writeStateDir("sse-token", server.endpoint());
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();

            final int code = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {"turboism.test.echo", "--state-dir", stateDir.toString(), "--message", "hello"},
                    InputStreamEmpty(),
                    utf8PrintStream(out),
                    utf8PrintStream(err),
                    Map.of());

            assertEquals(McpCallCli.EXIT_OK, code);
            final Map<String, Object> json = parseJsonObject(out.toString(StandardCharsets.UTF_8));
            assertEquals(Boolean.TRUE, json.get("ok"));
            final Map<String, Object> result = McpBridgeHelpCodec.asStringMap((Map<?, ?>) json.get("result"));
            final List<Map<String, Object>> content = McpBridgeHelpCodec.listOfMaps(result.get("content"));
            assertEquals("done-via-sse", content.get(0).get("text"));
        }
    }

    @Test
    void batchStdinReusesSingleSessionAndNumbersSavedImages() throws Exception {
        final AtomicInteger initCount = new AtomicInteger();
        final AtomicInteger callCount = new AtomicInteger();
        final byte[] pngBytes = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47};
        final String pngB64 = Base64.getEncoder().encodeToString(pngBytes);

        try (FakeMcpServer server = FakeMcpServer.start((method, params, exchange) -> {
            if ("initialize".equals(method)) {
                initCount.incrementAndGet();
                return FakeMcpServer.jsonResult(Map.of());
            }
            if ("tools/call".equals(method)) {
                final int n = callCount.incrementAndGet();
                return FakeMcpServer.jsonResult(Map.of(
                        "content",
                        List.of(
                                Map.of("type", "text", "text", "call-" + n),
                                Map.of("type", "image", "mimeType", "image/png", "data", pngB64))));
            }
            return FakeMcpServer.jsonResult(Map.of());
        })) {
            final Path stateDir = writeStateDir("batch-token", server.endpoint());
            final Path outDir = tempDir.resolve("batch-shots");
            final String batchInput = String.join(
                    "\n",
                    "{\"id\":\"a\",\"tool\":\"turboism.test.render\",\"arguments\":{\"width\":64}}",
                    "{\"id\":\"b\",\"tool\":\"turboism.test.render\",\"arguments\":{\"width\":128}}");

            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();
            final int code = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {"--batch-stdin", "--state-dir", stateDir.toString(), "--out-dir", outDir.toString()},
                    new ByteArrayInputStream(batchInput.getBytes(StandardCharsets.UTF_8)),
                    utf8PrintStream(out),
                    utf8PrintStream(err),
                    Map.of());

            assertEquals(McpCallCli.EXIT_OK, code);
            assertEquals(1, initCount.get(), "Batch mode must reuse one MCP initialize handshake");
            assertEquals(2, callCount.get());

            final String[] lines = out.toString(StandardCharsets.UTF_8).strip().split("\\R");
            assertEquals(2, lines.length);
            final Map<String, Object> first = parseJsonObject(lines[0]);
            final Map<String, Object> second = parseJsonObject(lines[1]);
            assertEquals("a", first.get("id"));
            assertEquals("b", second.get("id"));
            final String img1 =
                    McpBridgeHelpCodec.listOfStrings(first.get("images")).get(0);
            final String img2 =
                    McpBridgeHelpCodec.listOfStrings(second.get("images")).get(0);
            assertTrue(Path.of(img1).getFileName().toString().startsWith("call-001-"));
            assertTrue(Path.of(img2).getFileName().toString().startsWith("call-002-"));
            assertArrayEquals(pngBytes, Files.readAllBytes(Path.of(img1)));
            assertArrayEquals(pngBytes, Files.readAllBytes(Path.of(img2)));
        }
    }

    @Test
    void refreshesTokenOnceOnHttp401AndReturnsSemanticExitCodes() throws Exception {
        final AtomicReference<String> expectedToken = new AtomicReference<>("new-token");
        final Path stateDir = tempDir.resolve("auth-state");
        Files.createDirectories(stateDir);
        Files.writeString(stateDir.resolve("mcp.token"), "stale-token\n", StandardCharsets.UTF_8);

        try (FakeMcpServer server = FakeMcpServer.start((method, params, exchange) -> {
            final String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (!("Bearer " + expectedToken.get()).equals(auth)) {
                // Rotate token on disk so the client's 401 refresh picks it up.
                Files.writeString(stateDir.resolve("mcp.token"), expectedToken.get() + "\n", StandardCharsets.UTF_8);
                return FakeMcpServer.httpStatus(401, "unauthorized");
            }
            if ("tools/call".equals(method)) {
                return FakeMcpServer.jsonResult(Map.of(
                        "content", List.of(Map.of("type", "text", "text", "business-failure")), "isError", true));
            }
            return FakeMcpServer.jsonResult(Map.of());
        })) {
            writeConnectionFile(stateDir, server.endpoint());
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();

            final int toolErrorCode = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {"turboism.test.echo", "--state-dir", stateDir.toString()},
                    InputStreamEmpty(),
                    utf8PrintStream(out),
                    utf8PrintStream(err),
                    Map.of());
            assertEquals(McpCallCli.EXIT_TOOL_ERROR, toolErrorCode);
            assertEquals(
                    Boolean.FALSE,
                    parseJsonObject(out.toString(StandardCharsets.UTF_8)).get("ok"));

            // Unreachable endpoint -> EXIT_CONNECTION_ERROR (3)
            final ByteArrayOutputStream connOut = new ByteArrayOutputStream();
            final int connCode = McpCallCli.run(
                    sampleSchemas(),
                    new String[] {
                        "turboism.test.echo",
                        "--state-dir",
                        tempDir.resolve("missing-state").toString(),
                        "--discover-timeout-ms",
                        "0"
                    },
                    InputStreamEmpty(),
                    utf8PrintStream(connOut),
                    utf8PrintStream(err),
                    Map.of());
            assertEquals(McpCallCli.EXIT_CONNECTION_ERROR, connCode);
        }
    }

    @Test
    void discoversInstancesByProjectAndAwaitsConnectionViaWatchService() throws Exception {
        final Path stateDir = tempDir.resolve("watch-state");
        Files.createDirectories(stateDir);
        final Path instancesDir = Files.createDirectories(stateDir.resolve("instances"));
        final long pid = ProcessHandle.current().pid();
        final String startInstant = ProcessHandle.current()
                .info()
                .startInstant()
                .map(Instant::toString)
                .orElse(Instant.now().toString());
        final String older = "{\"instanceId\":\"inst-a\",\"pid\":" + pid + ",\"processStartInstant\":\""
                + startInstant
                + "\",\"endpoint\":\"http://127.0.0.1:43101/mcp\",\"lastActiveAt\":\"2026-01-01T00:00:00Z\","
                + "\"activeDocument\":{\"documentId\":\"doc-1\",\"name\":\"Hero.cmo3\",\"relativePath\":\"Hero.cmo3\"}}";
        final String newer = "{\"instanceId\":\"inst-b\",\"pid\":" + pid + ",\"processStartInstant\":\""
                + startInstant
                + "\",\"endpoint\":\"http://127.0.0.1:43102/mcp\",\"lastActiveAt\":\"2026-01-02T00:00:00Z\","
                + "\"activeDocument\":{\"documentId\":\"doc-2\",\"name\":\"Villain.cmo3\",\"relativePath\":\"Villain.cmo3\"}}";
        Files.writeString(instancesDir.resolve("inst-a.json"), older, StandardCharsets.UTF_8);
        Files.writeString(instancesDir.resolve("inst-b.json"), newer, StandardCharsets.UTF_8);

        assertEquals(
                "http://127.0.0.1:43102/mcp",
                McpCallTargetResolver.resolveEndpoint(stateDir, McpCallTargetResolver.TargetSelector.NONE, null));
        assertEquals(
                "http://127.0.0.1:43101/mcp",
                McpCallTargetResolver.resolveEndpoint(
                        stateDir, new McpCallTargetResolver.TargetSelector(null, null, "Hero.cmo3"), null));
        assertEquals(
                "http://127.0.0.1:43101/mcp",
                McpCallTargetResolver.resolveEndpoint(
                        stateDir, new McpCallTargetResolver.TargetSelector(null, "inst-a", null), null));

        // Event-driven WatchService test: publish connection file asynchronously after await starts.
        final Path delayedDir = Files.createDirectories(tempDir.resolve("delayed-watch"));
        final CountDownLatch started = new CountDownLatch(1);
        final ExecutorService writer = Executors.newSingleThreadExecutor();
        try {
            final var future = writer.submit(() -> {
                started.await(5, TimeUnit.SECONDS);
                writeConnectionFile(delayedDir, "http://127.0.0.1:43199/mcp");
                return null;
            });
            started.countDown();
            final String discovered = McpCallTargetResolver.awaitEndpoint(
                    delayedDir, McpCallTargetResolver.TargetSelector.NONE, Duration.ofSeconds(5), null);
            assertEquals("http://127.0.0.1:43199/mcp", discovered);
            future.get(5, TimeUnit.SECONDS);
        } finally {
            writer.shutdownNow();
        }
    }

    @Test
    void bundledCatalogSmokeTestRejectsUnknownToolBeforeNetwork() {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int code = McpCallCli.execute(
                new String[] {"turboism.nonexistent.tool"},
                InputStreamEmpty(),
                utf8PrintStream(out),
                utf8PrintStream(err),
                Map.of());
        assertEquals(McpCallCli.EXIT_USAGE_ERROR, code);
        final Map<String, Object> json = parseJsonObject(out.toString(StandardCharsets.UTF_8));
        final Map<String, Object> error = McpBridgeHelpCodec.asStringMap((Map<?, ?>) json.get("error"));
        assertEquals("UNKNOWN_TOOL", error.get("code"));
    }

    @Test
    void callCliSourcesContainNoTimersOrPollingSleep() throws Exception {
        final Path supportDir = Path.of("src/main/java/dev/turboism/plugin/mcp/support");
        final List<String> files = List.of(
                "McpCallCli.java",
                "McpCallTargetResolver.java",
                "McpCallArgBuilder.java",
                "McpCallImageSaver.java",
                "McpCallHttpClient.java");
        final List<String> forbidden =
                List.of("javax.swing.Timer", "java.util.Timer", "ScheduledExecutorService", "Thread.sleep");
        for (final String name : files) {
            final String source = Files.readString(supportDir.resolve(name), StandardCharsets.UTF_8);
            for (final String token : forbidden) {
                assertFalse(source.contains(token), name + " must not contain " + token);
            }
        }
    }

    @Test
    void sharedLivenessTimestampAndStaleFileHelpersHandleEdgeCases() throws Exception {
        assertFalse(McpCallTargetResolver.isProcessAlive(0L, null));
        assertFalse(McpCallTargetResolver.isProcessAlive(-1L, null));
        final long livePid = ProcessHandle.current().pid();
        assertTrue(McpCallTargetResolver.isProcessAlive(livePid, null));
        assertFalse(McpCallTargetResolver.isProcessAlive(livePid, "invalid-timestamp"));
        final var startOpt = ProcessHandle.current().info().startInstant();
        if (startOpt.isPresent()) {
            final Instant start = startOpt.get();
            assertTrue(McpCallTargetResolver.isProcessAlive(
                    livePid,
                    start.plusMillis(McpCallTargetResolver.START_INSTANT_TOLERANCE_MILLIS)
                            .toString()));
            assertFalse(McpCallTargetResolver.isProcessAlive(
                    livePid,
                    start.plusMillis(McpCallTargetResolver.START_INSTANT_TOLERANCE_MILLIS + 1L)
                            .toString()));
        }

        assertNull(McpCallTargetResolver.parseInstantOrNull(null));
        assertNull(McpCallTargetResolver.parseInstantOrNull("   "));
        assertNull(McpCallTargetResolver.parseInstantOrNull("not-a-timestamp"));
        assertEquals(
                Instant.parse("2026-01-02T03:04:05Z"),
                McpCallTargetResolver.parseInstantOrNull("  2026-01-02T03:04:05Z  "));

        assertEquals(
                Instant.parse("2026-01-02T00:00:00Z"),
                McpCallTargetResolver.sortTimestamp("2026-01-02T00:00:00Z", "2026-01-01T00:00:00Z"));
        assertEquals(
                Instant.parse("2026-01-01T00:00:00Z"),
                McpCallTargetResolver.sortTimestamp("invalid", "2026-01-01T00:00:00Z"));
        assertEquals(Instant.EPOCH, McpCallTargetResolver.sortTimestamp(null, "invalid"));
        assertEquals(Instant.EPOCH, McpCallTargetResolver.sortTimestamp("", ""));

        final Path regularFile = Files.writeString(tempDir.resolve("stale.json"), "{}", StandardCharsets.UTF_8);
        McpCallTargetResolver.deleteStaleFileQuietly(regularFile);
        assertTrue(Files.notExists(regularFile));

        final Path targetFile = Files.writeString(tempDir.resolve("target.json"), "{}", StandardCharsets.UTF_8);
        final Path symlinkFile = tempDir.resolve("stale-link.json");
        Files.createSymbolicLink(symlinkFile, targetFile);
        McpCallTargetResolver.deleteStaleFileQuietly(symlinkFile);
        assertTrue(Files.isSymbolicLink(symlinkFile), "Symlinks must never be deleted by deleteStaleFileQuietly");
        assertTrue(Files.exists(targetFile), "Symlink target must remain intact");
    }

    private Path writeStateDir(final String token, final String endpoint) throws IOException {
        final Path dir = Files.createTempDirectory(tempDir, "mcp-state-");
        Files.writeString(dir.resolve("mcp.token"), token + "\n", StandardCharsets.UTF_8);
        writeConnectionFile(dir, endpoint);
        return dir;
    }

    private static void writeConnectionFile(final Path stateDir, final String endpoint) throws IOException {
        final long pid = ProcessHandle.current().pid();
        final String json = "{\"endpoint\":\"" + endpoint + "\",\"pid\":" + pid + "}";
        Files.writeString(stateDir.resolve("mcp-connection.json"), json, StandardCharsets.UTF_8);
    }

    private static ByteArrayInputStream InputStreamEmpty() {
        return new ByteArrayInputStream(new byte[0]);
    }

    private static PrintStream utf8PrintStream(final ByteArrayOutputStream out) {
        return new PrintStream(out, true, StandardCharsets.UTF_8);
    }

    private static Map<String, Object> parseJsonObject(final String text) {
        return McpBridgeHelpCodec.asStringMap((Map<?, ?>) McpBridgeHelpCodec.parseJson(text.strip()));
    }

    private static final class FakeMcpServer implements AutoCloseable {
        @FunctionalInterface
        interface Handler {
            ResponseSpec handle(String method, Map<String, Object> params, HttpExchange exchange) throws IOException;
        }

        record ResponseSpec(int status, String contentType, String rawBody, Map<String, Object> result) {}

        static ResponseSpec jsonResult(final Map<String, Object> result) {
            return new ResponseSpec(200, "application/json", null, result);
        }

        static ResponseSpec sseResult(final String... dataFrames) {
            final StringBuilder sb = new StringBuilder();
            for (final String frame : dataFrames) {
                sb.append("data: ").append(frame).append("\n\n");
            }
            return new ResponseSpec(200, "text/event-stream; charset=utf-8", sb.toString(), null);
        }

        static ResponseSpec httpStatus(final int status, final String body) {
            return new ResponseSpec(status, "text/plain", body, null);
        }

        private final HttpServer server;
        private final ExecutorService executor;

        private FakeMcpServer(final HttpServer server, final ExecutorService executor) {
            this.server = server;
            this.executor = executor;
        }

        static FakeMcpServer start(final Handler handler) throws IOException {
            final HttpServer server =
                    HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            final ExecutorService executor = Executors.newCachedThreadPool();
            server.setExecutor(executor);
            server.createContext("/mcp", exchange -> {
                try {
                    if ("DELETE".equals(exchange.getRequestMethod())) {
                        handler.handle("DELETE", Map.of(), exchange);
                        exchange.sendResponseHeaders(202, -1);
                        exchange.close();
                        return;
                    }
                    final String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    final Map<String, Object> req =
                            McpBridgeHelpCodec.asStringMap((Map<?, ?>) McpBridgeHelpCodec.parseJson(reqBody));
                    final String method = McpBridgeHelpCodec.str(req.get("method"));
                    final Object id = req.get("id");
                    final Map<String, Object> params =
                            req.get("params") instanceof Map<?, ?> m ? McpBridgeHelpCodec.asStringMap(m) : Map.of();
                    final ResponseSpec spec = handler.handle(method, params, exchange);
                    if (spec.status() != 200) {
                        final byte[] bytes = spec.rawBody().getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", spec.contentType());
                        exchange.sendResponseHeaders(spec.status(), bytes.length);
                        try (OutputStream os = exchange.getResponseBody()) {
                            os.write(bytes);
                        }
                        return;
                    }
                    if ("notifications/initialized".equals(method)) {
                        exchange.sendResponseHeaders(202, -1);
                        exchange.close();
                        return;
                    }
                    if ("initialize".equals(method)) {
                        exchange.getResponseHeaders().set("MCP-Session-Id", "sess-test-1");
                        final Map<String, Object> initRes = Map.of(
                                "jsonrpc",
                                "2.0",
                                "id",
                                id,
                                "result",
                                Map.of("protocolVersion", "2025-11-25", "capabilities", Map.of()));
                        final byte[] bytes = McpBridgeHelpCodec.toJson(initRes).getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, bytes.length);
                        try (OutputStream os = exchange.getResponseBody()) {
                            os.write(bytes);
                        }
                        return;
                    }
                    if (spec.contentType().startsWith("text/event-stream")) {
                        final String ssePayload = spec.rawBody().replace("__ID__", String.valueOf(id));
                        final byte[] bytes = ssePayload.getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", spec.contentType());
                        exchange.sendResponseHeaders(200, bytes.length);
                        try (OutputStream os = exchange.getResponseBody()) {
                            os.write(bytes);
                        }
                        return;
                    }
                    final LinkedHashMap<String, Object> envelope = new LinkedHashMap<>();
                    envelope.put("jsonrpc", "2.0");
                    envelope.put("id", id);
                    envelope.put("result", spec.result());
                    final byte[] bytes = McpBridgeHelpCodec.toJson(envelope).getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(bytes);
                    }
                } finally {
                    exchange.close();
                }
            });
            server.start();
            return new FakeMcpServer(server, executor);
        }

        String endpoint() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
