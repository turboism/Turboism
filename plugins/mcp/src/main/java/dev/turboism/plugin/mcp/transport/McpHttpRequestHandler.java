package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.transport.McpHttpRequestGuards.acceptsMcp;
import static dev.turboism.plugin.mcp.transport.McpHttpRequestGuards.hostAllowed;
import static dev.turboism.plugin.mcp.transport.McpHttpRequestGuards.isJson;
import static dev.turboism.plugin.mcp.transport.McpHttpRequestGuards.originAllowed;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.awaitsInFlightIdempotent;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.awaitsJob;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.clientName;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.isInitializeRequest;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.isInitializedNotification;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.isPingRequest;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.readBounded;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.requestId;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.requestMethod;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.requiresReadAuth;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.requiresWriteAccess;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.sendEmpty;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.sendJson;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.unauthorized;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.waitsOnHost;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Handles HTTP request routing, validation, rate limiting, and JSON-RPC dispatch for
 * {@link McpHttpServer}.
 */
final class McpHttpRequestHandler {

    private static final Set<String> ACCEPTED_PROTOCOL_VERSIONS = McpProtocol.SUPPORTED_VERSIONS;
    private static final List<String> PREFERRED_PROTOCOL_VERSIONS =
            List.of(McpProtocol.VERSION, "2025-06-18", "2025-03-26");
    private static final long HOST_WORK_ACQUIRE_TIMEOUT_MILLIS = 1500L;
    private static final String READ_ONLY_HEADER = McpProtocolConstants.READ_ONLY_HEADER;
    private static final int FORBIDDEN_STATUS = 403;
    private static final String METHOD_CANCELLED = "notifications/cancelled";
    private static final String METHOD_GET = "GET";
    private static final String METHOD_POST = "POST";
    private static final String METHOD_DELETE = "DELETE";
    private static final String ALLOW_HEADER = "Allow";
    private static final String ALLOWED_METHODS = METHOD_GET + ", " + METHOD_POST + ", " + METHOD_DELETE;

    private McpHttpRequestHandler() {}

    static void handle(final McpHttpServer server, final HttpExchange exchange) throws IOException {
        boolean handedOff = false;
        try {
            final Headers responseHeaders = exchange.getResponseHeaders();
            server.awaitGraph();
            responseHeaders.set("Cache-Control", "no-store");
            responseHeaders.set("X-Content-Type-Options", "nosniff");

            // DNS-rebinding surface: the socket only binds 127.0.0.1, but a
            // browser sandboxed to a hostile origin can still reach it. The Host
            // header must therefore name the loopback listener itself.
            if (!hostAllowed(exchange.getRequestHeaders().getFirst("Host"))) {
                sendEmpty(exchange, 403);
                return;
            }
            if (!originAllowed(exchange.getRequestHeaders().getFirst("Origin"))) {
                sendEmpty(exchange, 403);
                return;
            }
            final String method = exchange.getRequestMethod();
            if (METHOD_GET.equalsIgnoreCase(method)) {
                handedOff = server.handleSseGet(exchange);
                return;
            }
            if (METHOD_DELETE.equalsIgnoreCase(method)) {
                handleDelete(server, exchange);
                return;
            }
            if (!METHOD_POST.equalsIgnoreCase(method)) {
                responseHeaders.set(ALLOW_HEADER, ALLOWED_METHODS);
                sendEmpty(exchange, 405);
                return;
            }
            handedOff = handlePost(server, exchange, responseHeaders);
        } catch (IOException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            server.logger().error("Unhandled Turboism MCP transport failure", failure);
            if (exchange.getResponseCode() < 0) {
                try {
                    sendEmpty(exchange, 500);
                } catch (IOException ignored) {
                    // The client may already have disconnected.
                }
            }
        } finally {
            if (!handedOff) {
                exchange.close();
            }
        }
    }

    private static void handleDelete(final McpHttpServer server, final HttpExchange exchange) throws IOException {
        // Session close stays outside the window budget: a client that exhausted its
        // budget must still be able to dispose its session state.
        if (!server.authorized(exchange)) {
            unauthorized(exchange);
            return;
        }
        final String sessionId = exchange.getRequestHeaders().getFirst("MCP-Session-Id");
        if (sessionId == null || !server.sessions().remove(sessionId)) {
            sendEmpty(exchange, 404);
        } else {
            server.releaseSession(sessionId);
            server.history().record(McpConnectionHistory.Event.SESSION_CLOSED, "", "client requested session close");
            sendEmpty(exchange, 200);
        }
    }

    private static boolean handlePost(
            final McpHttpServer server, final HttpExchange exchange, final Headers responseHeaders) throws IOException {
        if (!acceptsMcp(exchange.getRequestHeaders().getFirst("Accept"))) {
            sendEmpty(exchange, 406);
            return false;
        }
        if (!isJson(exchange.getRequestHeaders().getFirst("Content-Type"))) {
            sendEmpty(exchange, 415);
            return false;
        }
        final String protocolVersion = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
        final String requestedProtocolVersion = protocolVersion == null ? null : protocolVersion.strip();
        if (requestedProtocolVersion != null
                && !requestedProtocolVersion.isEmpty()
                && !ACCEPTED_PROTOCOL_VERSIONS.contains(requestedProtocolVersion)) {
            sendJson(
                    exchange,
                    400,
                    McpProtocol.unsupportedProtocolVersion(requestedProtocolVersion, PREFERRED_PROTOCOL_VERSIONS));
            return false;
        }

        final byte[] body;
        try {
            body = readBounded(exchange);
        } catch (McpHttpSupport.BodyTooLarge failure) {
            sendEmpty(exchange, 413);
            return false;
        } catch (IllegalArgumentException failure) {
            sendEmpty(exchange, 400);
            return false;
        }
        final boolean portable = exchange.getRequestHeaders().containsKey(McpProtocolConstants.PORTABLE_HEADER);
        final boolean readOnly = exchange.getRequestHeaders().containsKey(READ_ONLY_HEADER);
        final McpProtocol protocol = server.protocol();
        final Object request;
        try {
            final var parsed = Json.parseObject(body);
            request = protocol.resolveRequest(parsed, portable);
        } catch (IllegalArgumentException failure) {
            if (!server.rateLimiter().acquire(false)) {
                server.rejectRateLimited(exchange);
                return false;
            }
            sendJson(exchange, 200, McpProtocol.parseError(failure.getMessage()));
            return false;
        }
        if (!server.rateLimiter().acquire(METHOD_CANCELLED.equals(requestMethod(request)))) {
            server.rejectRateLimited(exchange);
            return false;
        }
        final boolean initializeRequest = isInitializeRequest(request);
        final boolean initializedNotification = isInitializedNotification(request);
        final String sessionId = exchange.getRequestHeaders().getFirst("MCP-Session-Id");
        if (initializeRequest) {
            handleInitialize(server, exchange, responseHeaders, request);
            return false;
        }
        if (requestedProtocolVersion == null || requestedProtocolVersion.isEmpty()) {
            sendEmpty(exchange, 400);
            return false;
        }
        final McpSessionRegistry.Session session =
                sessionId == null ? null : server.sessions().find(sessionId).orElse(null);
        if (session == null) {
            sendEmpty(exchange, 404);
            return false;
        }
        if (!session.protocolVersion().equals(requestedProtocolVersion)) {
            sendEmpty(exchange, 400);
            return false;
        }
        if (initializedNotification) {
            server.touchActivity(true);
            server.sessions().initialize(session.id());
            server.history()
                    .record(McpConnectionHistory.Event.SESSION_INITIALIZED, "", "client completed initialization");
            sendEmpty(exchange, 202);
            return false;
        }
        if (!session.initialized() && !isPingRequest(request)) {
            sendEmpty(exchange, 400);
            return false;
        }
        final McpToolDispatcher tools = server.toolCatalog();
        final boolean write = requiresWriteAccess(request, tools);
        if (write && readOnly) {
            sendEmpty(exchange, FORBIDDEN_STATUS);
            return false;
        }
        if ((write || (server.requireAuthForRead() && requiresReadAuth(request))) && !server.authorized(exchange)) {
            unauthorized(exchange);
            return false;
        }
        server.history().record(McpConnectionHistory.Event.REQUEST, "", requestMethod(request));
        server.touchActivity(false);
        if (awaitsJob(request, tools) || awaitsInFlightIdempotent(request, session.id(), protocol)) {
            return server.handOffJobAwait(exchange, request, session.id(), portable, session.toolPolicy(), readOnly);
        }
        final boolean hostWork = waitsOnHost(request, tools);
        if (hostWork && !server.hostWork().tryEnter(HOST_WORK_ACQUIRE_TIMEOUT_MILLIS)) {
            // The host-work lane stayed saturated past the grace wait: fail explicitly
            // rather than queueing indefinitely behind a stalled host write.
            responseHeaders.set("Retry-After", "1");
            sendEmpty(exchange, 503);
            return false;
        }
        final McpProtocol.Outcome outcome;
        try {
            outcome = protocol.handle(request, session.id(), portable, session.toolPolicy(), readOnly);
        } finally {
            if (hostWork) {
                server.hostWork().exit();
            }
        }
        if (outcome.body() == null) {
            sendEmpty(exchange, outcome.status());
        } else {
            sendJson(exchange, outcome.status(), outcome.body());
        }
        return false;
    }

    private static void handleInitialize(
            final McpHttpServer server,
            final HttpExchange exchange,
            final Headers responseHeaders,
            final Object request)
            throws IOException {
        final McpSessionToolPolicy toolPolicy;
        try {
            final McpSessionToolPolicy fallback = server.defaultToolPolicy();
            final String rawShape = exchange.getRequestHeaders().getFirst(McpProtocolConstants.TOOL_SHAPE_HEADER);
            final String rawScope = exchange.getRequestHeaders().getFirst(McpProtocolConstants.TOOL_SCOPE_HEADER);
            final String rawStrict = exchange.getRequestHeaders().getFirst(McpProtocolConstants.STRICT_SCOPE_HEADER);
            final McpToolShape shape =
                    rawShape == null || rawShape.isBlank() ? fallback.shape() : McpToolShape.parse(rawShape);
            final McpCapabilityScope scope =
                    rawScope == null || rawScope.isBlank() ? fallback.scope() : McpCapabilityScope.parse(rawScope);
            final boolean strict = rawStrict == null || rawStrict.isBlank()
                    ? fallback.strictScope()
                    : McpSessionToolPolicy.parseStrictScope(rawStrict);
            toolPolicy = new McpSessionToolPolicy(shape, scope, strict);
        } catch (IllegalArgumentException invalidHeader) {
            sendJson(exchange, 400, McpProtocol.invalidHeaderParams(requestId(request), invalidHeader.getMessage()));
            return;
        }
        server.touchActivity(true);
        final McpProtocol.Outcome outcome = server.protocol().handle(request);
        if (outcome.body() == null) {
            sendEmpty(exchange, outcome.status());
        } else {
            McpProtocol.negotiatedVersion(outcome).ifPresent(version -> {
                final McpSessionRegistry.Session session = server.sessions().create(version, toolPolicy);
                responseHeaders.set("MCP-Session-Id", session.id());
                server.history()
                        .record(McpConnectionHistory.Event.SESSION_CREATED, clientName(request), "protocol " + version);
            });
            sendJson(exchange, outcome.status(), outcome.body());
        }
    }
}
