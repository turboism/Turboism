package dev.turboism.plugin.mcp.support;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Streamable HTTP MCP client for {@link McpCallCli}.
 *
 * <p>Performs a single {@code initialize} / {@code notifications/initialized} handshake per session,
 * reuses the session across batch calls, refreshes {@code mcp.token} once on HTTP 401, and reads
 * both JSON and event-driven {@code text/event-stream} (SSE) responses without polling or timers.</p>
 */
final class McpCallHttpClient implements AutoCloseable {

    private static final String PROTOCOL_VERSION = "2025-11-25";
    private static final String SESSION_HEADER = "MCP-Session-Id";
    private static final String PROTOCOL_HEADER = "MCP-Protocol-Version";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String PORTABLE_HEADER = "X-Turboism-Portable-Names";
    private static final String TOOL_SHAPE_HEADER = "X-Turboism-Tool-Shape";
    private static final String TOOL_SCOPE_HEADER = "X-Turboism-Tool-Scope";
    private static final String STRICT_SCOPE_HEADER = "X-Turboism-Strict-Scope";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(5);
    private static final int HTTP_OK = 200;
    private static final int HTTP_ACCEPTED = 202;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final int HTTP_FORBIDDEN = 403;

    private final URI endpointUri;
    private final Path stateDir;
    private final Duration requestTimeout;
    private final boolean portableNames;
    private final String toolShape;
    private final String toolScope;
    private final boolean strictScope;
    private final HttpClient httpClient;
    private final AtomicInteger nextId = new AtomicInteger(1);

    private volatile String token;
    private volatile String sessionId;
    private volatile String protocolVersion = PROTOCOL_VERSION;

    McpCallHttpClient(
            final String endpoint,
            final Path stateDir,
            final String initialToken,
            final Duration requestTimeout,
            final boolean portableNames,
            final String toolShape,
            final String toolScope,
            final boolean strictScope) {
        this.endpointUri = URI.create(Objects.requireNonNull(endpoint, "endpoint"));
        this.stateDir = stateDir;
        this.token = initialToken;
        this.requestTimeout = requestTimeout == null ? Duration.ofSeconds(300) : requestTimeout;
        this.portableNames = portableNames;
        this.toolShape = toolShape;
        this.toolScope = toolScope;
        this.strictScope = strictScope;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    static final class ConnectionException extends IOException {
        ConnectionException(final String message) {
            super(message);
        }

        ConnectionException(final String message, final Throwable cause) {
            super(message, cause);
        }
    }

    void initialize() throws IOException, InterruptedException {
        final int requestId = nextId.getAndIncrement();
        final LinkedHashMap<String, Object> clientInfo = new LinkedHashMap<>();
        clientInfo.put("name", "turboism-mcp-call");
        clientInfo.put("version", "1.0");
        final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.put("capabilities", Map.of());
        params.put("clientInfo", clientInfo);
        final LinkedHashMap<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", requestId);
        body.put("method", "initialize");
        body.put("params", params);

        final Map<String, Object> response = sendJsonRpc(body, requestId, true);
        if (response.get("error") instanceof Map<?, ?> errMap) {
            throw new ConnectionException("MCP initialize failed: " + McpBridgeHelpCodec.str(errMap.get("message")));
        }
        if (response.get("result") instanceof Map<?, ?> resultMap) {
            final String negotiated = McpBridgeHelpCodec.str(resultMap.get("protocolVersion"));
            if (!negotiated.isEmpty()) {
                this.protocolVersion = negotiated;
            }
        }

        final LinkedHashMap<String, Object> notification = new LinkedHashMap<>();
        notification.put("jsonrpc", "2.0");
        notification.put("method", "notifications/initialized");
        notification.put("params", Map.of());
        sendNotification(notification);
    }

    Map<String, Object> callTool(final String toolName, final Map<String, Object> arguments)
            throws IOException, InterruptedException {
        final int requestId = nextId.getAndIncrement();
        final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        params.put("name", toolName);
        params.put("arguments", arguments == null ? Map.of() : arguments);
        final LinkedHashMap<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", requestId);
        body.put("method", "tools/call");
        body.put("params", params);
        return sendJsonRpc(body, requestId, false);
    }

    private void sendNotification(final Map<String, Object> payload) throws IOException, InterruptedException {
        final String json = McpBridgeHelpCodec.toJson(payload);
        for (int attempt = 0; attempt < 2; attempt++) {
            final HttpRequest request = buildPostRequest(json);
            final HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            final int status = response.statusCode();
            if (status == HTTP_UNAUTHORIZED) {
                if (attempt == 0 && refreshToken()) {
                    continue;
                }
                throw new ConnectionException("MCP authentication failed (HTTP 401)");
            }
            if (status != HTTP_OK && status != HTTP_ACCEPTED) {
                throw new ConnectionException("MCP notifications/initialized returned HTTP " + status);
            }
            return;
        }
    }

    private Map<String, Object> sendJsonRpc(
            final Map<String, Object> payload, final int expectedId, final boolean captureSession)
            throws IOException, InterruptedException {
        final String json = McpBridgeHelpCodec.toJson(payload);
        for (int attempt = 0; attempt < 2; attempt++) {
            final HttpRequest request = buildPostRequest(json);
            final HttpResponse<InputStream> response;
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (IOException failure) {
                throw new ConnectionException("MCP server request failed: " + failure.getMessage(), failure);
            }
            final int status = response.statusCode();
            if (status == HTTP_UNAUTHORIZED) {
                closeQuietly(response.body());
                if (attempt == 0 && refreshToken()) {
                    continue;
                }
                throw new ConnectionException("MCP authentication failed (HTTP 401)");
            }
            if (status == HTTP_FORBIDDEN) {
                closeQuietly(response.body());
                throw new ConnectionException("MCP server rejected request (HTTP 403)");
            }
            if (captureSession && status == HTTP_OK) {
                response.headers().firstValue(SESSION_HEADER).ifPresent(value -> {
                    if (!value.isBlank()) {
                        this.sessionId = value.strip();
                    }
                });
            }
            final String contentType =
                    response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
            if (contentType.contains("text/event-stream")) {
                return readSseResponse(response.body(), expectedId);
            }
            final String bodyText;
            try (InputStream stream = response.body()) {
                bodyText = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (status != HTTP_OK) {
                throw new ConnectionException(
                        "MCP server returned HTTP " + status + (bodyText.isBlank() ? "" : ": " + bodyText.strip()));
            }
            if (bodyText.isBlank()) {
                throw new ConnectionException("MCP server returned empty response body");
            }
            return parseResponseObject(bodyText);
        }
        throw new ConnectionException("MCP authentication failed (HTTP 401)");
    }

    /**
     * Reads a Streamable HTTP {@code text/event-stream} response using event-driven blocking stream
     * reads until the JSON-RPC response frame matching {@code expectedId} arrives.
     */
    private Map<String, Object> readSseResponse(final InputStream stream, final int expectedId) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            final StringBuilder data = new StringBuilder();
            Map<String, Object> lastResponse = null;
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isEmpty()) {
                    if (data.length() > 0) {
                        final Map<String, Object> candidate = parseSseDataEvent(data.toString());
                        data.setLength(0);
                        if (candidate != null) {
                            if (matchesId(candidate, expectedId)) {
                                return candidate;
                            }
                            if (candidate.containsKey("result") || candidate.containsKey("error")) {
                                lastResponse = candidate;
                            }
                        }
                    }
                    continue;
                }
                if (line.startsWith(":")) {
                    continue;
                }
                if (line.startsWith("data:")) {
                    final String value =
                            line.length() > 5 && line.charAt(5) == ' ' ? line.substring(6) : line.substring(5);
                    if (data.length() > 0) {
                        data.append('\n');
                    }
                    data.append(value);
                }
            }
            if (data.length() > 0) {
                final Map<String, Object> candidate = parseSseDataEvent(data.toString());
                if (candidate != null) {
                    if (matchesId(candidate, expectedId)) {
                        return candidate;
                    }
                    if (candidate.containsKey("result") || candidate.containsKey("error")) {
                        lastResponse = candidate;
                    }
                }
            }
            if (lastResponse != null) {
                return lastResponse;
            }
            throw new ConnectionException("SSE response stream closed without a JSON-RPC response frame");
        }
    }

    private static Map<String, Object> parseSseDataEvent(final String raw) {
        final String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            final Object decoded = McpBridgeHelpCodec.parseJson(trimmed);
            if (decoded instanceof Map<?, ?> map) {
                return McpBridgeHelpCodec.asStringMap(map);
            }
        } catch (IllegalArgumentException ignored) {
            // Non-JSON SSE control/keepalive event; skip.
        }
        return null;
    }

    private static boolean matchesId(final Map<String, Object> frame, final int expectedId) {
        final Object id = frame.get("id");
        if (id instanceof Number n) {
            return n.intValue() == expectedId;
        }
        return id != null && Integer.toString(expectedId).equals(id.toString());
    }

    private static Map<String, Object> parseResponseObject(final String bodyText) throws ConnectionException {
        try {
            final Object decoded = McpBridgeHelpCodec.parseJson(bodyText);
            if (!(decoded instanceof Map<?, ?> map)) {
                throw new ConnectionException("Expected JSON-RPC object response from MCP server");
            }
            return McpBridgeHelpCodec.asStringMap(map);
        } catch (IllegalArgumentException failure) {
            throw new ConnectionException("Malformed JSON response from MCP server: " + failure.getMessage(), failure);
        }
    }

    private HttpRequest buildPostRequest(final String jsonBody) {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(endpointUri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream");
        final String currentToken = token;
        if (currentToken != null && !currentToken.isBlank()) {
            builder.header(AUTHORIZATION_HEADER, BEARER_PREFIX + currentToken);
        }
        if (portableNames) {
            builder.header(PORTABLE_HEADER, Boolean.TRUE.toString());
        }
        if (toolShape != null) {
            builder.header(TOOL_SHAPE_HEADER, toolShape);
        }
        if (toolScope != null) {
            builder.header(TOOL_SCOPE_HEADER, toolScope);
        }
        if (strictScope) {
            builder.header(STRICT_SCOPE_HEADER, Boolean.TRUE.toString());
        }
        final String currentSession = sessionId;
        if (currentSession != null) {
            builder.header(SESSION_HEADER, currentSession);
        }
        final String currentProtocol = protocolVersion;
        if (currentProtocol != null) {
            builder.header(PROTOCOL_HEADER, currentProtocol);
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
    }

    private boolean refreshToken() {
        if (stateDir == null) {
            return false;
        }
        try {
            final String refreshed = McpCallTargetResolver.readToken(stateDir);
            if (refreshed.equals(token)) {
                return false;
            }
            token = refreshed;
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    @Override
    public void close() {
        final String currentSession = sessionId;
        if (currentSession == null) {
            return;
        }
        sessionId = null;
        try {
            final HttpRequest.Builder builder =
                    HttpRequest.newBuilder(endpointUri).timeout(CLOSE_TIMEOUT).header(SESSION_HEADER, currentSession);
            final String currentToken = token;
            if (currentToken != null && !currentToken.isBlank()) {
                builder.header(AUTHORIZATION_HEADER, BEARER_PREFIX + currentToken);
            }
            final String currentProtocol = protocolVersion;
            if (currentProtocol != null) {
                builder.header(PROTOCOL_HEADER, currentProtocol);
            }
            httpClient.send(builder.DELETE().build(), HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalArgumentException ignored) {
            // Best-effort session teardown.
        }
    }

    private static void closeQuietly(final InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // Best-effort stream close.
        }
    }
}
