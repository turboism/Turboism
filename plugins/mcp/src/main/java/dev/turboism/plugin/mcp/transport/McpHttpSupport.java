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
import java.util.function.Supplier;

/**
 * Low-level HTTP validation, framing, classification, rate-limiting, and resource cleanup
 * utilities backing {@link McpHttpServer}.
 */
final class McpHttpSupport {

    static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    static final String METHOD_TOOLS_CALL = "tools/call";
    static final String METHOD_RESOURCES_READ = "resources/read";
    static final String RETRY_AFTER_HEADER = "Retry-After";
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

    static void shutdownExecutorAfterFailure(final ExecutorService executor, final Throwable failure) {
        if (executor != null) {
            try {
                executor.shutdownNow();
            } catch (RuntimeException cleanup) {
                if (cleanup != failure) {
                    failure.addSuppressed(cleanup);
                }
            }
        }
    }

    static void startToolSurfaceWarmup(
            final McpHttpServer transport, final Supplier<McpHttpServer.Surface> surfaceFactory) {
        final Thread warmup = new Thread(
                () -> {
                    final long startedNanos = System.nanoTime();
                    try {
                        transport.installSurface(surfaceFactory.get());
                        transport
                                .logger()
                                .info("Turboism MCP tool surface ready after "
                                        + ((System.nanoTime() - startedNanos) / 1_000_000L) + "ms");
                    } catch (ThreadDeath | VirtualMachineError fatal) {
                        throw fatal;
                    } catch (RuntimeException | Error failure) {
                        transport.failGraph(failure);
                        transport.logger().warn("Turboism MCP tool surface failed to initialize: " + failure);
                    }
                },
                "turboism-mcp-tool-surface");
        warmup.setDaemon(true);
        warmup.start();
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

    static boolean acceptsEventStream(final String accept) {
        if (accept == null) return false;
        return accept.toLowerCase(Locale.ROOT).contains("text/event-stream");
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
}
