package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.transport.McpHttpSupport.RETRY_AFTER_HEADER;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.acceptsEventStream;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.sendEmpty;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.sendJson;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.unauthorized;
import static dev.turboism.plugin.mcp.transport.McpHttpSupport.writeSseEvent;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import dev.turboism.sdk.plugin.PluginLogger;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Handles Server-Sent Events streams ({@code GET /mcp}) and long-polling job-await handoffs
 * offloaded from {@link McpHttpServer}'s bounded HTTP pool.
 */
final class McpHttpSseHandler {

    private static final Set<String> ACCEPTED_PROTOCOL_VERSIONS = McpProtocol.SUPPORTED_VERSIONS;
    private static final List<String> PREFERRED_PROTOCOL_VERSIONS =
            List.of(McpProtocol.VERSION, "2025-06-18", "2025-03-26");

    private McpHttpSseHandler() {}

    static boolean handleSseGet(
            final HttpExchange exchange,
            final McpHttpSupport.WindowRateLimiter rateLimiter,
            final McpSessionRegistry sessions,
            final boolean requireAuthForRead,
            final Predicate<HttpExchange> authorized,
            final McpEventBroker broker,
            final ExecutorService sseExecutor,
            final AtomicBoolean closed)
            throws IOException {
        if (!acceptsEventStream(exchange.getRequestHeaders().getFirst("Accept"))) {
            sendEmpty(exchange, 406);
            return false;
        }
        if (!rateLimiter.acquire(false)) {
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, Long.toString(rateLimiter.retryAfterSeconds()));
            sendEmpty(exchange, 429);
            return false;
        }
        final String sessionId = exchange.getRequestHeaders().getFirst("MCP-Session-Id");
        final McpSessionRegistry.Session session =
                sessionId == null ? null : sessions.find(sessionId).orElse(null);
        if (session == null) {
            sendEmpty(exchange, 404);
            return false;
        }
        final String protocolVersion = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
        final String requestedProtocolVersion = protocolVersion == null ? null : protocolVersion.strip();
        if (requestedProtocolVersion == null || requestedProtocolVersion.isEmpty()) {
            sendEmpty(exchange, 400);
            return false;
        }
        if (!ACCEPTED_PROTOCOL_VERSIONS.contains(requestedProtocolVersion)) {
            sendJson(
                    exchange,
                    400,
                    McpProtocol.unsupportedProtocolVersion(requestedProtocolVersion, PREFERRED_PROTOCOL_VERSIONS));
            return false;
        }
        if (!session.protocolVersion().equals(requestedProtocolVersion) || !session.initialized()) {
            sendEmpty(exchange, 400);
            return false;
        }
        if (requireAuthForRead && !authorized.test(exchange)) {
            unauthorized(exchange);
            return false;
        }
        final OptionalLong lastEventId;
        final String rawLastEventId = exchange.getRequestHeaders().getFirst("Last-Event-ID");
        if (rawLastEventId == null || rawLastEventId.isBlank()) {
            lastEventId = OptionalLong.empty();
        } else {
            try {
                final long parsed = Long.parseLong(rawLastEventId.strip());
                if (parsed < 0L) {
                    sendEmpty(exchange, 400);
                    return false;
                }
                lastEventId = OptionalLong.of(parsed);
            } catch (NumberFormatException invalid) {
                sendEmpty(exchange, 400);
                return false;
            }
        }
        if (broker == null) {
            sendEmpty(exchange, 503);
            return false;
        }
        final McpEventBroker.OpenResult open = broker.openStream(session.id(), lastEventId);
        if (open instanceof McpEventBroker.OpenResult.Gap gap) {
            final Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "EVENT_GAP");
            body.put("requestedLastEventId", gap.requestedLastEventId());
            body.put("earliestAvailableEventId", gap.earliestAvailableEventId());
            body.put("latestEventId", gap.latestEventId());
            body.put(
                    "message",
                    "Requested Last-Event-ID has been evicted from the bounded session buffer; refresh resource snapshots.");
            sendJson(exchange, 409, body);
            return false;
        }
        if (open instanceof McpEventBroker.OpenResult.CapacityExceeded) {
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
        final McpEventBroker.StreamHandle handle = ((McpEventBroker.OpenResult.Opened) open).handle();
        try {
            final Headers responseHeaders = exchange.getResponseHeaders();
            responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8");
            responseHeaders.set("Cache-Control", "no-cache, no-store");
            responseHeaders.set("X-Accel-Buffering", "no");
            exchange.sendResponseHeaders(200, 0);
            final OutputStream out = exchange.getResponseBody();
            out.write(": connected\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            handle.setOnForceClose(exchange::close);
            sseExecutor.execute(() -> runSseStream(exchange, handle, closed));
            return true;
        } catch (RejectedExecutionException | IOException failure) {
            handle.close();
            if (failure instanceof IOException io) {
                throw io;
            }
            return false;
        }
    }

    private static void runSseStream(
            final HttpExchange exchange, final McpEventBroker.StreamHandle handle, final AtomicBoolean closed) {
        try (exchange;
                handle) {
            final OutputStream out = exchange.getResponseBody();
            for (McpEventBroker.SequencedEvent event : handle.replay()) {
                writeSseEvent(out, event.id(), "message", event.data());
            }
            while (!closed.get() && !Thread.currentThread().isInterrupted()) {
                final McpEventBroker.StreamFrame frame = handle.take();
                if (frame.kind() == McpEventBroker.FrameKind.CLOSE) {
                    break;
                }
                if (frame.kind() == McpEventBroker.FrameKind.GAP) {
                    writeSseEvent(out, frame.id(), "gap", frame.data());
                    break;
                }
                writeSseEvent(out, frame.id(), "message", frame.data());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // Client disconnected or session closed; try-with-resources releases the stream handle.
        }
    }

    static boolean handOffJobAwait(
            final HttpExchange exchange,
            final Object request,
            final String sessionId,
            final boolean portable,
            final McpSessionToolPolicy toolPolicy,
            final boolean readOnly,
            final AtomicBoolean closed,
            final McpHostWorkLane awaitLane,
            final ExecutorService awaitExecutor,
            final McpProtocol protocol,
            final PluginLogger logger)
            throws IOException {
        if (closed.get() || !awaitLane.tryEnter()) {
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
        try {
            awaitExecutor.execute(() -> runJobAwait(
                    exchange, request, sessionId, portable, toolPolicy, readOnly, awaitLane, protocol, logger));
            return true;
        } catch (RejectedExecutionException rejected) {
            awaitLane.exit();
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
    }

    private static void runJobAwait(
            final HttpExchange exchange,
            final Object request,
            final String sessionId,
            final boolean portable,
            final McpSessionToolPolicy toolPolicy,
            final boolean readOnly,
            final McpHostWorkLane awaitLane,
            final McpProtocol protocol,
            final PluginLogger logger) {
        try (exchange) {
            final McpProtocol.Outcome outcome = protocol.handle(request, sessionId, portable, toolPolicy, readOnly);
            if (outcome.body() == null) {
                sendEmpty(exchange, outcome.status());
            } else {
                sendJson(exchange, outcome.status(), outcome.body());
            }
        } catch (IOException ignored) {
            // The client disconnected or the server is shutting down; try-with-resources closes exchange.
        } catch (RuntimeException failure) {
            logger.error("Unhandled Turboism MCP await transport failure", failure);
            if (exchange.getResponseCode() < 0) {
                try {
                    sendEmpty(exchange, 500);
                } catch (IOException ignored) {
                    // The client may already have disconnected.
                }
            }
        } finally {
            awaitLane.exit();
        }
    }
}
