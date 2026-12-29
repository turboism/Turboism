package dev.turboism.plugin.mcp.transport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.json.Json;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Low-level HTTP validation, framing, classification, rate-limiting, and resource cleanup
 * utilities backing {@link McpHttpServer}.
 */
final class McpHttpSupport {

    static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    static final String METHOD_TOOLS_CALL = "tools/call";
    static final String METHOD_RESOURCES_READ = "resources/read";
    static final String RETRY_AFTER_HEADER = "Retry-After";
    private static final long RATE_LIMIT_WINDOW_NANOS = 60_000_000_000L;
    private static final long RATE_LIMIT_WINDOW_SECONDS = RATE_LIMIT_WINDOW_NANOS / 1_000_000_000L;
    private static final long MINIMUM_RETRY_AFTER_SECONDS = 1L;
    private static final Set<String> READ_AND_DISCOVERY_METHODS = Set.of(
            METHOD_TOOLS_CALL,
            METHOD_RESOURCES_READ,
            "resources/list",
            "resources/templates/list",
            "resources/subscribe",
            "resources/unsubscribe",
            "tools/list",
            "prompts/list",
            "prompts/get");

    private McpHttpSupport() {}

    static HttpServer bindLoopback(
            final InetAddress loopback,
            final int preferredPort,
            final boolean autoPortFallback,
            final int maxPortProbeCount)
            throws IOException {
        if (preferredPort == 0 || !autoPortFallback) {
            return HttpServer.create(new InetSocketAddress(loopback, preferredPort), 0);
        }
        final int maxPort = Math.min(McpHttpServer.MAX_PORT, preferredPort + maxPortProbeCount);
        for (int candidate = preferredPort; candidate <= maxPort; candidate++) {
            try {
                return HttpServer.create(new InetSocketAddress(loopback, candidate), 0);
            } catch (BindException occupied) {
                if (candidate == maxPort) {
                    throw occupied;
                }
            }
        }
        throw new BindException("No available loopback port found starting at " + preferredPort);
    }

    static void closeAfterStartupFailure(
            final McpHttpServer transport,
            final HttpServer server,
            final ExecutorService executor,
            final Throwable original) {
        if (transport != null) {
            try {
                transport.close();
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable cleanup) {
                if (cleanup != original) {
                    original.addSuppressed(cleanup);
                }
            }
        }
        if (server != null) {
            try {
                server.stop(0);
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable cleanup) {
                if (cleanup != original) {
                    original.addSuppressed(cleanup);
                }
            }
        }
        if (executor != null) {
            try {
                executor.shutdownNow();
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable cleanup) {
                if (cleanup != original) {
                    original.addSuppressed(cleanup);
                }
            }
        }
    }

    static byte[] readBounded(final HttpExchange exchange) throws IOException {
        final String contentLength = exchange.getRequestHeaders().getFirst("Content-Length");
        if (contentLength != null) {
            try {
                final long length = Long.parseLong(contentLength);
                if (length < 0 || length > MAX_BODY_BYTES) throw new BodyTooLarge();
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("Invalid Content-Length", failure);
            }
        }
        try (InputStream input = exchange.getRequestBody();
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[8192];
            int total = 0;
            for (int read; (read = input.read(buffer)) >= 0; ) {
                if (read == 0) continue;
                total += read;
                if (total > MAX_BODY_BYTES) throw new BodyTooLarge();
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    static boolean requiresReadAuth(final Object request) {
        return READ_AND_DISCOVERY_METHODS.contains(requestMethod(request));
    }

    static boolean requiresWriteAccess(final Object request, final McpToolDispatcher tools) {
        if (!(request instanceof Map<?, ?> values)) return false;
        if (!METHOD_TOOLS_CALL.equals(values.get("method"))) return false;
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return false;
        final Object name = paramValues.get("name");
        if (!(name instanceof String toolName)) return false;
        try {
            return tools.registration(toolName).effect() != McpOperationEffect.READ;
        } catch (IllegalArgumentException unknownTool) {
            return false;
        }
    }

    static boolean awaitsInFlightIdempotent(final Object request, final String sessionId, final McpProtocol protocol) {
        if (!(request instanceof Map<?, ?> values)) return false;
        if (!values.containsKey("id")) return false;
        if (!METHOD_TOOLS_CALL.equals(values.get("method"))) return false;
        final Object id = values.get("id");
        if (!(id instanceof String || id instanceof Number)) return false;
        return protocol != null && protocol.requests().isInFlight(sessionId, id);
    }

    static boolean awaitsJob(final Object request, final McpToolDispatcher tools) {
        if (!(request instanceof Map<?, ?> values)) return false;
        if (!values.containsKey("id")) return false;
        if (!METHOD_TOOLS_CALL.equals(values.get("method"))) return false;
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return false;
        final Object name = paramValues.get("name");
        if (!(name instanceof String toolName)) return false;
        final Object arguments = paramValues.get("arguments");
        if (!(arguments instanceof Map<?, ?> argValues)) return false;
        if (!McpJobAwait.hasPositiveTimeout(argValues)) return false;
        if (tools == null) return false;
        try {
            final McpRegisteredTool registration = tools.registration(toolName);
            return registration.affinity() == McpExecutionAffinity.DIRECT
                    && registration.effect() == McpOperationEffect.READ
                    && registration.supportsJobAwait();
        } catch (IllegalArgumentException unknownTool) {
            return false;
        }
    }

    static boolean waitsOnHost(final Object request, final McpToolDispatcher tools) {
        if (!(request instanceof Map<?, ?> values)) return false;
        final Object method = values.get("method");
        if (METHOD_RESOURCES_READ.equals(method)) return true;
        if (!METHOD_TOOLS_CALL.equals(method)) return false;
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return false;
        final Object name = paramValues.get("name");
        if (!(name instanceof String toolName)) return false;
        if (tools == null) return false;
        try {
            final McpRegisteredTool registration = tools.registration(toolName);
            return registration.affinity() != McpExecutionAffinity.DIRECT
                    || registration.effect() == McpOperationEffect.EXTERNAL_SIDE_EFFECT;
        } catch (IllegalArgumentException unknownTool) {
            return false;
        }
    }

    static void unauthorized(final HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer realm=\"turboism-mcp\"");
        sendEmpty(exchange, 401);
    }

    static boolean hostAllowed(final String host) {
        if (host == null) {
            return false;
        }
        final String value = host.strip();
        if (value.isEmpty()) {
            return false;
        }
        if (value.startsWith("[")) {
            final int close = value.indexOf(']');
            if (close < 0 || !"::1".equals(value.substring(1, close))) {
                return false;
            }
            final String suffix = value.substring(close + 1);
            return suffix.isEmpty() || (suffix.startsWith(":") && isPort(suffix.substring(1)));
        }
        final int colon = value.indexOf(':');
        if (colon >= 0 && !isPort(value.substring(colon + 1))) {
            return false;
        }
        final String name = colon < 0 ? value : value.substring(0, colon);
        return "127.0.0.1".equals(name) || "localhost".equalsIgnoreCase(name);
    }

    private static boolean isPort(final String text) {
        if (text.isEmpty() || text.length() > 5) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            if (!Character.isDigit(text.charAt(index))) {
                return false;
            }
        }
        try {
            return Integer.parseInt(text) <= 65535;
        } catch (NumberFormatException overflow) {
            return false;
        }
    }

    static boolean originAllowed(final String origin) {
        if (origin == null || origin.isBlank()) return true;
        try {
            final URI value = URI.create(origin);
            final String scheme = value.getScheme();
            final String host = value.getHost();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && host != null
                    && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host))
                    && value.getRawUserInfo() == null
                    && value.getRawQuery() == null
                    && value.getRawFragment() == null
                    && (value.getRawPath() == null || value.getRawPath().isEmpty() || "/".equals(value.getRawPath()));
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    static boolean acceptsMcp(final String accept) {
        if (accept == null) return false;
        final String normalized = accept.toLowerCase(Locale.ROOT);
        return normalized.contains("application/json") && normalized.contains("text/event-stream");
    }

    static boolean acceptsEventStream(final String accept) {
        if (accept == null) return false;
        return accept.toLowerCase(Locale.ROOT).contains("text/event-stream");
    }

    static boolean isJson(final String contentType) {
        if (contentType == null) return false;
        final String normalized = contentType.toLowerCase(Locale.ROOT).strip();
        return normalized.equals("application/json") || normalized.startsWith("application/json;");
    }

    static boolean isInitializeRequest(final Object request) {
        return methodIs(request, "initialize");
    }

    static boolean isInitializedNotification(final Object request) {
        return methodIs(request, "notifications/initialized");
    }

    static boolean isPingRequest(final Object request) {
        return methodIs(request, "ping");
    }

    static Object requestId(final Object request) {
        if (request instanceof Map<?, ?> values) {
            return values.get("id");
        }
        return null;
    }

    static boolean methodIs(final Object request, final String method) {
        if (!(request instanceof Map<?, ?> values)) return false;
        return method.equals(values.get("method"));
    }

    static String requestMethod(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return "unknown request";
        final Object method = values.get("method");
        return method instanceof String text && !text.isBlank() ? text : "unknown request";
    }

    static String clientName(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return "unknown client";
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return "unknown client";
        final Object clientInfo = paramValues.get("clientInfo");
        if (!(clientInfo instanceof Map<?, ?> clientValues)) return "unknown client";
        final Object name = clientValues.get("name");
        return name instanceof String text && !text.isBlank() ? text : "unknown client";
    }

    static void sendJson(final HttpExchange exchange, final int status, final Map<String, ?> body) throws IOException {
        final byte[] bytes = Json.bytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    static void sendEmpty(final HttpExchange exchange, final int status) throws IOException {
        exchange.sendResponseHeaders(status, -1);
    }

    static void writeSseEvent(final OutputStream out, final long id, final String eventType, final String json)
            throws IOException {
        final StringBuilder frame = new StringBuilder(json.length() + 48);
        frame.append("id: ").append(id).append('\n');
        frame.append("event: ").append(eventType).append('\n');
        frame.append("data: ").append(json).append("\n\n");
        out.write(frame.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    static void closeResources(final List<AutoCloseable> resources) {
        if (resources == null) {
            return;
        }
        for (AutoCloseable resource : resources) {
            if (resource != null) {
                try {
                    resource.close();
                } catch (Exception ignored) {
                    // Best-effort cleanup during transport shutdown.
                }
            }
        }
    }

    static Map<String, Object> authenticationDescriptor(final boolean requireAuthForRead) {
        return Map.of(
                "scheme",
                "bearer",
                "scope",
                requireAuthForRead
                        ? "tools/call, resources/read, discovery methods, and DELETE"
                        : "mutating tools/call methods and DELETE",
                "tokenFile",
                McpAccessToken.FILE_NAME);
    }

    static void publishConnectionFile(
            final Path stateDir,
            final Path connectionFile,
            final String instanceId,
            final URI endpoint,
            final int preferredPort,
            final boolean portFallback,
            final boolean requireAuthForRead,
            final long pid,
            final String processStartInstant,
            final String startedAt,
            final Consumer<String> warn)
            throws IOException {
        final LinkedHashMap<String, Object> content = new LinkedHashMap<>();
        content.put("transport", "streamable-http");
        content.put("instanceId", instanceId);
        content.put("endpoint", endpoint.toString());
        content.put("preferredPort", preferredPort);
        content.put("portFallback", portFallback);
        content.put("protocolVersion", McpProtocol.VERSION);
        content.put("authentication", authenticationDescriptor(requireAuthForRead));
        content.put("stdio", McpStdioBridge.clientConfig(stateDir));
        content.put("pid", pid);
        if (processStartInstant != null && !processStartInstant.isBlank()) {
            content.put("processStartInstant", processStartInstant);
        }
        content.put("startedAt", startedAt);
        McpStateFiles.publish(connectionFile, ".mcp-connection-", Json.bytes(content), warn);
    }

    static void publishInstanceRecord(
            final Path stateDir,
            final String instanceId,
            final long pid,
            final String processStartInstant,
            final URI endpoint,
            final int preferredPort,
            final boolean portFallback,
            final boolean requireAuthForRead,
            final String startedAt,
            final String lastActiveAt,
            final McpInstanceRegistry.ActiveDocument activeDocument,
            final Consumer<String> warn)
            throws IOException {
        final McpInstanceRegistry.InstanceRecord record = new McpInstanceRegistry.InstanceRecord(
                instanceId,
                pid,
                processStartInstant,
                endpoint.toString(),
                preferredPort,
                portFallback,
                McpProtocol.VERSION,
                authenticationDescriptor(requireAuthForRead),
                McpStdioBridge.clientConfig(stateDir),
                startedAt,
                lastActiveAt,
                activeDocument);
        McpInstanceRegistry.publishInstance(stateDir, record, warn);
    }

    static String frameChain(final Throwable original) {
        final StackTraceElement[] trace = original.getStackTrace();
        if (trace.length == 0) {
            return "<empty stack>";
        }
        final StringBuilder chain = new StringBuilder();
        final int limit = Math.min(trace.length, 6);
        for (int index = 0; index < limit; index++) {
            if (index > 0) {
                chain.append(", ");
            }
            final StackTraceElement frame = trace[index];
            chain.append(frame.getClassName()).append('.').append(frame.getMethodName());
            if (frame.getLineNumber() >= 0) {
                chain.append(':').append(frame.getLineNumber());
            }
        }
        return chain.toString();
    }

    static final class BodyTooLarge extends IOException {}

    static final class DaemonThreadFactory implements ThreadFactory {
        private final String prefix;
        private final AtomicInteger sequence = new AtomicInteger();

        DaemonThreadFactory(final String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(final Runnable task) {
            final Thread thread = new Thread(task, prefix + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }

    static final class WindowRateLimiter {
        private int limit;
        private long windowStart = System.nanoTime();
        private int count;

        WindowRateLimiter(final int limit) {
            this.limit = limit;
        }

        synchronized void setLimit(final int limit) {
            this.limit = limit;
        }

        synchronized int limit() {
            return limit;
        }

        synchronized boolean acquire(final boolean exempt) {
            final long now = System.nanoTime();
            if (now - windowStart >= RATE_LIMIT_WINDOW_NANOS) {
                windowStart = now;
                count = 0;
            }
            if (exempt) return true;
            if (count >= limit) return false;
            count++;
            return true;
        }

        synchronized long retryAfterSeconds() {
            final long remaining = RATE_LIMIT_WINDOW_NANOS - (System.nanoTime() - windowStart);
            final long seconds = (remaining + 1_000_000_000L - 1L) / 1_000_000_000L;
            return Math.max(MINIMUM_RETRY_AFTER_SECONDS, Math.min(seconds, RATE_LIMIT_WINDOW_SECONDS));
        }
    }
}
