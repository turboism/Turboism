package dev.turboism.plugin.mcp;

import dev.turboism.plugin.mcp.support.McpBridgeHelp;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stdio-to-loopback relay for the Turboism MCP server. The class intentionally uses only
 * {@code java.base} and {@code java.net.http} so it can run on the bundled Cubism JRE, which
 * ships no {@code jdk.compiler} module. The plugin publishes this same source file for
 * single-file clients ({@code java TurboismMcpBridge.java}); the ACP path instead launches
 * the compiled class from the plugin JAR and passes the state directory as an argument.
 * Each stdin JSON-RPC line is posted to the published loopback endpoint with the persisted
 * bearer token, and each non-empty response line is written back to stdout. Mutating tools
 * stay token-gated while users never have to copy a credential themselves.
 *
 * <p>One {@link HttpClient} serves every frame so the transport keeps a single keep-alive
 * connection instead of a handshake per call. Session establishment stays synchronous, and
 * later frames run on a bounded daemon pool: a slow {@code tools/call} must not delay the
 * {@code notifications/cancelled} frame that stops it, nor a direct query queued behind it.
 * This file must stay pure US-ASCII: clients compile it with {@code java TurboismMcpBridge.java}
 * under whatever platform codepage the client process runs with.</p>
 */
public final class TurboismMcpBridge {

    private static final Path EMBEDDED_STATE_DIR = Path.of("__TURBOISM_STATE_DIR__");
    private static final Duration ENDPOINT_WAIT = Duration.ofSeconds(30);
    private static final String TOKEN_FILE = "mcp.token";
    private static final String CONNECTION_FILE = "mcp-connection.json";
    private static final String INSTANCES_DIR = "instances";
    private static final long START_INSTANT_TOLERANCE_MILLIS = 2_000L;
    private static final String INSTANCE_FLAG = "--instance";
    private static final String PROJECT_FLAG = "--project";
    private static final String ENDPOINT_FLAG = "--endpoint";
    private static final String LIST_INSTANCES_FLAG = "--list-instances";
    private static final String ENV_INSTANCE = "TURBOISM_MCP_INSTANCE";
    private static final String ENV_PROJECT = "TURBOISM_MCP_PROJECT";
    private static final String ENV_ENDPOINT = "TURBOISM_MCP_ENDPOINT";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(300);
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(30);
    private static final int DISPATCH_THREADS = 4;
    private static final int DISPATCH_QUEUE_CAPACITY = 64;
    private static final int MAX_ATTEMPTS = 2;
    private static final int HTTP_OK = 200;
    private static final int HTTP_ACCEPTED = 202;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final String SSE_PROPERTY = "turboism.mcp.bridge.sse";
    private static final String ACCEPT_SSE = "text/event-stream";
    private static final int HTTP_FORBIDDEN = 403;
    private static final String READ_ONLY_MESSAGE = "ACP project access is read-only. Ask the user to enable Write.";
    private static final int HTTP_NOT_FOUND = 404;
    private static final int AUTH_FAILURE_CODE = -32001;
    private static final int RELAY_FAILURE_CODE = -32000;
    private static final String SESSION_HEADER = "MCP-Session-Id";
    private static final String PROTOCOL_HEADER = "MCP-Protocol-Version";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String PORTABLE_NAMES = "--portable-tool-names";
    private static final String TOOL_SHAPE_PREFIX = "--tool-shape=";
    private static final String TOOL_SCOPE_PREFIX = "--tool-scope=";
    private static final String STRICT_SCOPE_FLAG = "--strict-scope";
    private static final String STRICT_SCOPE_PREFIX = "--strict-scope=";
    /** Cross-package constant or field for portable header. */
    public static final String PORTABLE_HEADER = "X-Turboism-Portable-Names";
    /** Cross-package constant or field for tool shape header. */
    public static final String TOOL_SHAPE_HEADER = "X-Turboism-Tool-Shape";
    /** Cross-package constant or field for tool scope header. */
    public static final String TOOL_SCOPE_HEADER = "X-Turboism-Tool-Scope";
    /** Cross-package constant or field for strict scope header. */
    public static final String STRICT_SCOPE_HEADER = "X-Turboism-Strict-Scope";

    private final boolean portableNames;
    private final String toolShape;
    private final String toolScope;
    private final boolean strictScope;
    private static final String READ_ONLY_HEADER = "X-Turboism-Read-Only";
    private static final String WRITE_MODE = "write";
    private final Path accessFile;
    private final TargetSelector selector;
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String METHOD_INITIALIZE = "initialize";
    private static final String METHOD_INITIALIZED = "notifications/initialized";
    private static final String AUTH_FAILURE_MESSAGE =
            "Turboism MCP authentication failed (HTTP 401). Reconnect the stdio bridge;"
                    + " this is a credential failure, not a read-only tool limitation.";
    private static final String UNREACHABLE_MESSAGE = "Turboism MCP server is unreachable";
    private static final String TRANSPORT_INTERRUPTED_MESSAGE =
            "MCP transport interrupted before response was received; request outcome is unknown.";
    private static final String TRANSPORT_INTERRUPTED_RECOVERY =
            "Resend the exact original JSON-RPC request with the same id in this MCP session to safely recover "
                    + "the cached outcome without re-executing a committed write.";

    private final Path stateDir;
    private final HttpClient client;
    private final ExecutorService dispatch;
    private final boolean sseEnabled = !"false".equalsIgnoreCase(System.getProperty(SSE_PROPERTY));
    private final AtomicBoolean shuttingDown = new AtomicBoolean();
    private final Object stdoutLock = new Object();
    private final Object sseLock = new Object();
    private volatile PrintWriter stdout;
    private volatile String endpoint;
    private volatile String token;
    private volatile String sessionId;
    private volatile String protocolVersion;
    private volatile Thread sseThread;
    private volatile InputStream sseStream;

    /**
     * Parsed CLI options for {@link TurboismMcpBridge}.
     *
     * @param stateDir the Turboism MCP plugin state directory
     * @param accessFile optional project access preference file
     * @param portableNames whether {@code X-Turboism-Portable-Names} is enabled
     * @param toolShape optional {@code X-Turboism-Tool-Shape} wire value ({@code minimal}, {@code grouped}, or {@code flat})
     * @param toolScope optional {@code X-Turboism-Tool-Scope} wire value
     * @param strictScope whether {@code X-Turboism-Strict-Scope: true} is enabled
     */
    public record Options(
            Path stateDir,
            Path accessFile,
            boolean portableNames,
            String toolShape,
            String toolScope,
            boolean strictScope) {}

    /**
     * Entry point launched by the MCP client. Relays stdin JSON-RPC frames to the loopback
     * endpoint until stdin closes.
     *
     * @param arguments optional positional arguments ({@code stateDir}, {@code accessFile}) and
     *     flags ({@code --instance}, {@code --project}, {@code --endpoint}, {@code --list-instances},
     *     {@code --portable-tool-names}, {@code --tool-shape=<minimal|grouped|flat>},
     *     {@code --tool-scope=<read_only|modeling|animation|authoring|all>}, {@code --strict-scope})
     */
    public static void main(final String[] arguments) {
        try {
            if (McpBridgeHelp.isHelpInvocation(arguments)) {
                final int exitCode = McpBridgeHelp.run(
                        defaultStateDir(),
                        arguments,
                        new java.io.PrintStream(System.out, true, StandardCharsets.UTF_8),
                        new java.io.PrintStream(System.err, true, StandardCharsets.UTF_8));
                if (exitCode != 0) System.exit(exitCode);
                return;
            }
            final BridgeOptions options = parseArguments(arguments, System.getenv());
            if (options.listInstances) {
                System.out.println(formatInstancesJson(discoverLiveInstancesWithFallback(options.stateDir)));
                return;
            }
            new TurboismMcpBridge(options).run();
        } catch (Throwable failure) {
            // @containment-exempt: bridge process reports failures to stderr and exits non-zero.
            failure.printStackTrace(System.err);
            System.err.println("turboism-mcp-bridge: " + failure);
            System.exit(1);
        }
    }

    /**
     * Parses bridge CLI arguments while preserving backward-compatible positional ordering.
     *
     * <p>A blank first positional argument falls back to the embedded default state directory while
     * still advancing the positional slot so a second positional argument binds to {@code accessFile},
     * matching legacy {@code stateDirOf}/{@code ACCESS_FILE_INDEX} behavior.</p>
     *
     * @param arguments raw command-line arguments
     * @return validated bridge options
     * @throws IllegalArgumentException if an unknown flag or invalid option value is supplied
     */
    public static Options parseArguments(final String[] arguments) {
        return parseArguments(arguments, Map.of()).toOptions();
    }

    static BridgeOptions parseArguments(final String[] arguments, final Map<String, String> env) {
        Path stateDir = null;
        Path accessFile = null;
        boolean portable = false;
        String shape = null;
        String scope = null;
        boolean strict = false;
        boolean listInstances = false;
        String instance = envValue(env, ENV_INSTANCE);
        String project = envValue(env, ENV_PROJECT);
        String endpoint = envValue(env, ENV_ENDPOINT);
        int positionalCount = 0;

        if (arguments != null) {
            for (int index = 0; index < arguments.length; index++) {
                final String raw = arguments[index];
                if (raw != null && raw.startsWith("--")) {
                    if (PORTABLE_NAMES.equals(raw)) {
                        portable = true;
                    } else if (raw.startsWith(TOOL_SHAPE_PREFIX)) {
                        shape = validateToolShape(raw.substring(TOOL_SHAPE_PREFIX.length()));
                    } else if (raw.startsWith(TOOL_SCOPE_PREFIX)) {
                        scope = validateToolScope(raw.substring(TOOL_SCOPE_PREFIX.length()));
                    } else if (STRICT_SCOPE_FLAG.equals(raw)) {
                        strict = true;
                    } else if (raw.startsWith(STRICT_SCOPE_PREFIX)) {
                        strict = parseStrictFlag(raw.substring(STRICT_SCOPE_PREFIX.length()));
                    } else if (LIST_INSTANCES_FLAG.equals(raw)) {
                        listInstances = true;
                    } else if (INSTANCE_FLAG.equals(raw)) {
                        instance = requireFlagValue(INSTANCE_FLAG, arguments, ++index);
                    } else if (raw.startsWith(INSTANCE_FLAG + "=")) {
                        instance = requireInlineValue(INSTANCE_FLAG, raw.substring(INSTANCE_FLAG.length() + 1));
                    } else if (PROJECT_FLAG.equals(raw)) {
                        project = requireFlagValue(PROJECT_FLAG, arguments, ++index);
                    } else if (raw.startsWith(PROJECT_FLAG + "=")) {
                        project = requireInlineValue(PROJECT_FLAG, raw.substring(PROJECT_FLAG.length() + 1));
                    } else if (ENDPOINT_FLAG.equals(raw)) {
                        endpoint = requireFlagValue(ENDPOINT_FLAG, arguments, ++index);
                    } else if (raw.startsWith(ENDPOINT_FLAG + "=")) {
                        endpoint = requireInlineValue(ENDPOINT_FLAG, raw.substring(ENDPOINT_FLAG.length() + 1));
                    } else {
                        throw new IllegalArgumentException("Unknown option: " + raw);
                    }
                } else {
                    final boolean blank = raw == null || raw.isBlank();
                    if (positionalCount == 0) {
                        if (!blank) {
                            stateDir = Path.of(raw);
                        }
                        positionalCount++;
                    } else if (positionalCount == 1) {
                        if (!blank) {
                            accessFile = Path.of(raw);
                        }
                        positionalCount++;
                    } else if (!blank) {
                        throw new IllegalArgumentException("Unexpected positional argument: " + raw);
                    }
                }
            }
        }
        if (stateDir == null) {
            stateDir = defaultStateDir();
        }
        final String validatedEndpoint = endpoint == null ? null : validateLoopbackEndpoint(endpoint);
        return new BridgeOptions(
                stateDir,
                accessFile,
                portable,
                shape,
                scope,
                strict,
                listInstances,
                new TargetSelector(validatedEndpoint, instance, project));
    }

    private static String envValue(final Map<String, String> env, final String key) {
        if (env == null) return null;
        final String value = env.get(key);
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String requireFlagValue(final String flag, final String[] arguments, final int valueIndex) {
        if (valueIndex >= arguments.length || arguments[valueIndex] == null || arguments[valueIndex].isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return arguments[valueIndex].strip();
    }

    private static String requireInlineValue(final String flag, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(flag + " requires a non-blank value");
        }
        return value.strip();
    }

    // Note: TurboismMcpBridge is published verbatim as a standalone single-file Java program
    // launched via `java TurboismMcpBridge.java` with only java.base + java.net.http, so wire
    // shape/scope literals and header names stay self-contained and are parity-tested against
    // McpToolShape, McpCapabilityScope, and McpProtocolConstants in McpStdioBridgeTest.
    private static String validateToolShape(final String raw) {
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("minimal".equals(normalized) || "grouped".equals(normalized) || "flat".equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException(
                "Unsupported --tool-shape value: '" + raw.strip() + "' (expected minimal, grouped, or flat)");
    }

    private static String validateToolScope(final String raw) {
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("read_only".equals(normalized)
                || "modeling".equals(normalized)
                || "animation".equals(normalized)
                || "authoring".equals(normalized)
                || "all".equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException("Unsupported --tool-scope value: '"
                + raw.strip()
                + "' (expected read_only, modeling, animation, authoring, or all)");
    }

    private static boolean parseStrictFlag(final String raw) {
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw new IllegalArgumentException(
                "Unsupported --strict-scope value: '" + raw.strip() + "' (expected true or false)");
    }

    private static Path defaultStateDir() {
        if (Files.isDirectory(EMBEDDED_STATE_DIR)) {
            return EMBEDDED_STATE_DIR;
        }
        final String raw = EMBEDDED_STATE_DIR.toString();
        if (raw.length() >= 3 && raw.charAt(1) == ':' && (raw.charAt(2) == '\\' || raw.charAt(2) == '/')) {
            final Path unixPath = Path.of(raw.substring(2).replace('\\', '/'));
            if (Files.isDirectory(unixPath)) {
                return unixPath;
            }
        }
        return EMBEDDED_STATE_DIR;
    }

    private TurboismMcpBridge(final BridgeOptions options) throws IOException, InterruptedException {
        this.portableNames = options.portableNames;
        this.toolShape = options.toolShape;
        this.toolScope = options.toolScope;
        this.strictScope = options.strictScope;
        this.accessFile = options.accessFile;
        this.stateDir = options.stateDir;
        this.selector = options.selector;
        this.token = readToken();
        this.endpoint = awaitEndpoint();
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.dispatch = newDispatchPool();
    }

    private void run() throws IOException, InterruptedException {
        final PrintWriter output = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        this.stdout = output;
        final BufferedReader stdin = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line = stdin.readLine(); line != null; line = stdin.readLine()) {
            if (line.isBlank()) continue;
            submit(line);
        }
        drain();
        shuttingDown.set(true);
        stopSseReader();
        closeSession();
    }

    /**
     * Routes one stdin frame. Session-establishing frames run on the reader thread so every
     * later frame observes its session identity; all other frames run on the pool.
     */
    private void submit(final String line) {
        if (establishesSession(line)) {
            publish(relay(line));
            return;
        }
        try {
            dispatch.execute(() -> publish(relay(line)));
        } catch (RejectedExecutionException rejected) {
            // A closed pool means stdin already ended; the frame has no reader left to answer.
            System.err.println("turboism-mcp-bridge: frame dropped after shutdown");
        }
    }

    /**
     * Reports whether this frame must finish before the next frame starts. A batch may carry the
     * {@code initialize} request, so it stays on the reader thread as well.
     */
    private static boolean establishesSession(final String line) {
        if (line.strip().startsWith("[")) return true;
        final String method = jsonString(line, "method");
        return METHOD_INITIALIZE.equals(method) || METHOD_INITIALIZED.equals(method);
    }

    private void publish(final String response) {
        if (response == null) return;
        final PrintWriter output = stdout;
        if (output == null) return;
        synchronized (stdoutLock) {
            output.println(response);
        }
    }

    private String relay(final String line) {
        final boolean batch = line.strip().startsWith("[");
        final String id = batch ? null : jsonMember(line, "id");
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                final HttpRequest outgoing = request(line);
                final HttpResponse<String> response =
                        client.send(outgoing, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                final int status = response.statusCode();
                if (status == HTTP_FORBIDDEN
                        && outgoing.headers().firstValue(READ_ONLY_HEADER).isPresent()) {
                    return id == null ? null : error(id, AUTH_FAILURE_CODE, READ_ONLY_MESSAGE);
                }
                final String body = response.body() == null ? "" : response.body();
                if (status == HTTP_UNAUTHORIZED) {
                    // Authentication is checked before dispatch, so this rejected request
                    // cannot have mutated the model. Retry once only if the persisted
                    // credential changed; never turn a write rejection into read-only mode.
                    if (attempt == 0 && refreshToken()) continue;
                    return id == null ? null : error(id, AUTH_FAILURE_CODE, AUTH_FAILURE_MESSAGE);
                }
                captureSession(response, line, status, body);
                if (status == HTTP_ACCEPTED && !batch && METHOD_INITIALIZED.equals(jsonString(line, "method"))) {
                    final String currentSession = sessionId;
                    final String currentProtocol = protocolVersion;
                    if (sseEnabled && currentSession != null && currentProtocol != null) {
                        startSseReader(currentSession, currentProtocol);
                    }
                }
                if (status == HTTP_NOT_FOUND) {
                    stopSseReader();
                    sessionId = null;
                    protocolVersion = null;
                }
                if (!body.isEmpty()) return body;
                return id == null ? null : error(id, "MCP server returned HTTP " + status);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return id == null ? null : error(id, RELAY_FAILURE_CODE, "bridge relay was interrupted");
            } catch (IOException failure) {
                if (reachesEndpoint(failure)) {
                    // The listener may have restarted on a new port; republish before retrying.
                    refreshEndpoint();
                    continue;
                }
                // The wire error is fixed text; the exception detail (paths, class
                // names, endpoint internals) stays on stderr of the bridge process.
                System.err.println("turboism-mcp-bridge: relay failure: " + failure);
                return id == null ? null : transportInterruptedError(id, sessionId);
            } catch (IllegalArgumentException failure) {
                System.err.println("turboism-mcp-bridge: relay failure: " + failure);
                return id == null ? null : error(id, RELAY_FAILURE_CODE, "bridge relay failure");
            }
        }
        return id == null ? null : error(id, RELAY_FAILURE_CODE, UNREACHABLE_MESSAGE);
    }

    /**
     * Each ACP request uses the current plugin preference, even during a long turn.
     *
     * @param accessFile the access file
     * @return the result
     */
    public static boolean permitsWrites(final Path accessFile) {
        if (accessFile == null) return true;
        try {
            return WRITE_MODE.equals(Files.readString(accessFile));
        } catch (IOException | SecurityException unavailable) {
            return false;
        }
    }

    private HttpRequest request(final String line) {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header(AUTHORIZATION_HEADER, BEARER_PREFIX + token);
        if (!permitsWrites(accessFile)) builder.header(READ_ONLY_HEADER, Boolean.TRUE.toString());
        if (portableNames) builder.header(PORTABLE_HEADER, Boolean.TRUE.toString());
        if (toolShape != null) builder.header(TOOL_SHAPE_HEADER, toolShape);
        if (toolScope != null) builder.header(TOOL_SCOPE_HEADER, toolScope);
        if (strictScope) builder.header(STRICT_SCOPE_HEADER, Boolean.TRUE.toString());
        final String currentSession = sessionId;
        if (currentSession != null) builder.header(SESSION_HEADER, currentSession);
        final String currentProtocol = protocolVersion;
        if (currentProtocol != null) builder.header(PROTOCOL_HEADER, currentProtocol);
        return builder.POST(HttpRequest.BodyPublishers.ofString(line, StandardCharsets.UTF_8))
                .build();
    }

    /**
     * Reports whether the failure means the listener did not answer at all, as opposed to a
     * rejected request. Only an unreachable endpoint justifies re-reading the published port.
     */
    private static boolean reachesEndpoint(final IOException failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof ConnectException || current instanceof HttpConnectTimeoutException) {
                return true;
            }
            if (current.getCause() == current) return false;
        }
        return false;
    }

    private void captureSession(
            final HttpResponse<String> response, final String request, final int status, final String body) {
        if (!METHOD_INITIALIZE.equals(jsonString(request, "method"))) return;
        if (status != HTTP_OK) return;
        final String header = response.headers().firstValue(SESSION_HEADER).orElse(null);
        if (header != null && !header.isBlank()) sessionId = header;
        final String result = jsonMember(body, "result");
        final String negotiated = result == null ? null : jsonString(result, "protocolVersion");
        if (negotiated != null) protocolVersion = negotiated;
    }

    private void closeSession() {
        stopSseReader();
        final String current = sessionId;
        if (current == null) return;
        try {
            final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(CLOSE_TIMEOUT)
                    .header(AUTHORIZATION_HEADER, BEARER_PREFIX + token)
                    .header(SESSION_HEADER, current);
            final String negotiated = protocolVersion;
            if (negotiated != null) builder.header(PROTOCOL_HEADER, negotiated);
            client.send(builder.DELETE().build(), HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalArgumentException ignored) {
            // Best effort: the editor may already be shutting down.
        }
    }

    private void startSseReader(final String currentSession, final String currentProtocol) {
        synchronized (sseLock) {
            if (shuttingDown.get()) return;
            stopSseReaderLocked();
            final Thread reader =
                    new Thread(() -> readSseStream(currentSession, currentProtocol), "turboism-mcp-bridge-sse");
            reader.setDaemon(true);
            sseThread = reader;
            reader.start();
        }
    }

    private void stopSseReader() {
        synchronized (sseLock) {
            stopSseReaderLocked();
        }
    }

    private void stopSseReaderLocked() {
        final InputStream stream = sseStream;
        sseStream = null;
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // Best-effort stream close during shutdown or session reset.
            }
        }
        final Thread thread = sseThread;
        sseThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
        }
    }

    private void readSseStream(final String currentSession, final String currentProtocol) {
        try {
            final HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .header("Accept", ACCEPT_SSE)
                    .header(AUTHORIZATION_HEADER, BEARER_PREFIX + token)
                    .header(SESSION_HEADER, currentSession)
                    .header(PROTOCOL_HEADER, currentProtocol)
                    .GET()
                    .build();
            final HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != HTTP_OK) {
                try (InputStream ignored = response.body()) {
                    // Server declined SSE stream; stdio POST relay remains active.
                }
                return;
            }
            final InputStream body = response.body();
            synchronized (sseLock) {
                if (shuttingDown.get() || !currentSession.equals(sessionId)) {
                    body.close();
                    return;
                }
                sseStream = body;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                final StringBuilder data = new StringBuilder();
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (shuttingDown.get() || !currentSession.equals(sessionId)) break;
                    if (line.isEmpty()) {
                        if (data.length() > 0) {
                            publish(data.toString());
                            data.setLength(0);
                        }
                        continue;
                    }
                    if (line.startsWith(":")) continue;
                    if (line.startsWith("data:")) {
                        final String value =
                                line.length() > 5 && line.charAt(5) == ' ' ? line.substring(6) : line.substring(5);
                        if (data.length() > 0) data.append('\n');
                        data.append(value);
                    }
                }
                if (data.length() > 0 && !shuttingDown.get() && currentSession.equals(sessionId)) {
                    publish(data.toString());
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalArgumentException ignored) {
            // Stream closed by server, session termination, or bridge shutdown.
        } finally {
            synchronized (sseLock) {
                if (sseThread == Thread.currentThread()) {
                    sseThread = null;
                    sseStream = null;
                }
            }
        }
    }

    /** Waits for every dispatched frame so no response is lost when stdin ends. */
    private void drain() throws InterruptedException {
        dispatch.shutdown();
        if (!dispatch.awaitTermination(DRAIN_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
            dispatch.shutdownNow();
        }
    }

    /**
     * Builds the frame pool. A full queue runs the frame on the reader thread, which applies
     * backpressure to stdin instead of dropping a response or growing without a bound.
     */
    private static ExecutorService newDispatchPool() {
        final AtomicInteger sequence = new AtomicInteger();
        return new ThreadPoolExecutor(
                DISPATCH_THREADS,
                DISPATCH_THREADS,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(DISPATCH_QUEUE_CAPACITY),
                task -> {
                    final Thread thread = new Thread(task, "turboism-mcp-bridge-" + sequence.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
    }

    private String readToken() throws IOException {
        return Files.readString(stateDir.resolve(TOKEN_FILE), StandardCharsets.UTF_8)
                .strip();
    }

    private boolean refreshToken() {
        try {
            final String current = readToken();
            if (current.isEmpty() || current.equals(token)) return false;
            token = current;
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    private String awaitEndpoint() throws InterruptedException {
        return awaitEndpoint(stateDir, selector, ENDPOINT_WAIT, System.err);
    }

    static String awaitEndpoint(final Path stateDir, final Duration timeout) throws InterruptedException {
        return awaitEndpoint(stateDir, TargetSelector.NONE, timeout, null);
    }

    static String awaitEndpoint(final Path stateDir, final TargetSelector selector, final Duration timeout)
            throws InterruptedException {
        return awaitEndpoint(stateDir, selector, timeout, null);
    }

    static String awaitEndpoint(
            final Path stateDir, final TargetSelector selector, final Duration timeout, final PrintStream notices)
            throws InterruptedException {
        if (selector != null && selector.endpoint != null) {
            return validateLoopbackEndpoint(selector.endpoint);
        }
        final long deadline = System.nanoTime() + timeout.toNanos();
        final Path instancesDir = stateDir.resolve(INSTANCES_DIR);
        try {
            if (!Files.isDirectory(stateDir)) {
                Files.createDirectories(stateDir);
            }
        } catch (IOException unavailable) {
            final String found = resolveEndpoint(stateDir, selector, notices);
            if (found != null) return found;
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
        try (WatchService watchService = stateDir.getFileSystem().newWatchService()) {
            // Subscribe before the initial check so a file published concurrently is never missed.
            final WatchKey stateKey = stateDir.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.OVERFLOW);
            WatchKey instancesKey = registerInstancesWatch(watchService, instancesDir);
            final String initial = resolveEndpoint(stateDir, selector, notices);
            if (initial != null) return initial;
            for (; ; ) {
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    final String last = resolveEndpoint(stateDir, selector, notices);
                    if (last != null) return last;
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
                final WatchKey key = watchService.poll(remainingNanos, TimeUnit.NANOSECONDS);
                if (key == null) {
                    final String last = resolveEndpoint(stateDir, selector, notices);
                    if (last != null) return last;
                    continue;
                }
                boolean relevant = false;
                boolean checkInstancesDir = false;
                for (WatchEvent<?> event : key.pollEvents()) {
                    final WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        relevant = true;
                        checkInstancesDir = true;
                        continue;
                    }
                    final Object context = event.context();
                    if (key.equals(stateKey)) {
                        if (context instanceof Path relative) {
                            final String name = relative.toString();
                            if (CONNECTION_FILE.equals(name)) {
                                relevant = true;
                            } else if (INSTANCES_DIR.equals(name)) {
                                relevant = true;
                                checkInstancesDir = true;
                            }
                        }
                    } else if (context instanceof Path relative
                            && relative.toString().endsWith(".json")) {
                        relevant = true;
                    }
                }
                final boolean valid = key.reset();
                if (checkInstancesDir && (instancesKey == null || !instancesKey.isValid())) {
                    instancesKey = registerInstancesWatch(watchService, instancesDir);
                }
                if (relevant) {
                    final String found = resolveEndpoint(stateDir, selector, notices);
                    if (found != null) return found;
                }
                if (!valid && key.equals(stateKey)) {
                    final String last = resolveEndpoint(stateDir, selector, notices);
                    if (last != null) return last;
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
            }
        } catch (IOException | ClosedWatchServiceException unavailable) {
            final String found = resolveEndpoint(stateDir, selector, notices);
            if (found != null) return found;
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
    }

    private static WatchKey registerInstancesWatch(final WatchService watchService, final Path instancesDir) {
        try {
            if (Files.isDirectory(instancesDir, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(instancesDir)) {
                return instancesDir.register(
                        watchService,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY,
                        StandardWatchEventKinds.OVERFLOW);
            }
        } catch (IOException ignored) {
            // Directory may not exist yet; stateDir watch will observe its creation.
        }
        return null;
    }

    private void refreshEndpoint() {
        final String found = resolveEndpoint(stateDir, selector, null);
        if (found != null) endpoint = found;
    }

    static String validateLoopbackEndpoint(final String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("MCP endpoint must not be blank");
        }
        final String candidate = raw.strip();
        final URI uri;
        try {
            uri = URI.create(candidate);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid MCP endpoint URI: " + candidate, failure);
        }
        final String scheme = uri.getScheme();
        final String host = uri.getHost();
        final int port = uri.getPort();
        final boolean loopbackHost = "127.0.0.1".equals(host)
                || "localhost".equalsIgnoreCase(host)
                || "[::1]".equals(host)
                || "::1".equals(host);
        if (!"http".equalsIgnoreCase(scheme)
                || !loopbackHost
                || port <= 0
                || port > 65535
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || !"/mcp".equals(uri.getRawPath())) {
            throw new IllegalArgumentException(
                    "MCP endpoint must be an http loopback /mcp URL (127.0.0.1, localhost, or [::1])");
        }
        return candidate;
    }

    private static boolean isValidLoopbackEndpoint(final String raw) {
        try {
            validateLoopbackEndpoint(raw);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static String resolveEndpoint(final Path stateDir, final TargetSelector selector, final PrintStream notices) {
        final TargetSelector effective = selector == null ? TargetSelector.NONE : selector;
        if (effective.endpoint != null) {
            return validateLoopbackEndpoint(effective.endpoint);
        }
        final List<InstanceEntry> liveInstances = discoverLiveInstances(stateDir);
        if (effective.instance != null) {
            final InstanceEntry matched = matchInstance(liveInstances, effective.instance);
            if (matched != null) {
                return matched.endpoint;
            }
            final InstanceEntry legacy = readLegacyConnection(stateDir);
            if (legacy != null && matchesInstanceSelector(legacy, effective.instance)) {
                return legacy.endpoint;
            }
            return null;
        }
        if (effective.project != null) {
            final InstanceEntry matched = matchProject(liveInstances, effective.project);
            return matched == null ? null : matched.endpoint;
        }
        if (!liveInstances.isEmpty()) {
            final InstanceEntry selected = liveInstances.get(0);
            if (liveInstances.size() > 1 && notices != null) {
                emitMultiInstanceNotice(notices, selected, liveInstances);
            }
            return selected.endpoint;
        }
        final InstanceEntry legacy = readLegacyConnection(stateDir);
        return legacy == null ? null : legacy.endpoint;
    }

    private static void emitMultiInstanceNotice(
            final PrintStream notices, final InstanceEntry selected, final List<InstanceEntry> all) {
        notices.println("turboism-mcp-bridge: multiple live Cubism MCP instances detected; selecting most recently"
                + " active instance " + describeInstance(selected)
                + " (use --instance or --project to target a specific window):");
        for (InstanceEntry entry : all) {
            notices.println("  - " + describeInstance(entry));
        }
    }

    private static String describeInstance(final InstanceEntry entry) {
        final StringBuilder out = new StringBuilder();
        out.append(entry.instanceId != null ? entry.instanceId : ("pid-" + entry.pid));
        out.append(" (pid=").append(entry.pid).append(", endpoint=").append(entry.endpoint);
        if (entry.docName != null && !entry.docName.isBlank()) {
            out.append(", document=").append(entry.docName);
        }
        out.append(')');
        return out.toString();
    }

    static List<InstanceEntry> discoverLiveInstances(final Path stateDir) {
        final Path instancesDir = stateDir.resolve(INSTANCES_DIR);
        if (!Files.isDirectory(instancesDir, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(instancesDir)) {
            return List.of();
        }
        final List<InstanceEntry> live = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(instancesDir, "*.json")) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
                    continue;
                }
                final InstanceEntry entry = parseInstanceFile(file);
                if (entry == null) {
                    continue;
                }
                if (!isProcessAlive(entry.pid, entry.processStartInstant)) {
                    deleteStaleFileQuietly(file);
                    continue;
                }
                live.add(entry);
            }
        } catch (IOException ignored) {
            return List.of();
        }
        live.sort(Comparator.comparing(TurboismMcpBridge::sortTimestamp, Comparator.reverseOrder())
                .thenComparing(entry -> entry.startedAt == null ? "" : entry.startedAt, Comparator.reverseOrder())
                .thenComparing(entry -> entry.instanceId == null ? "" : entry.instanceId));
        return List.copyOf(live);
    }

    static List<InstanceEntry> discoverLiveInstancesWithFallback(final Path stateDir) {
        final List<InstanceEntry> live = discoverLiveInstances(stateDir);
        if (!live.isEmpty()) {
            return live;
        }
        final InstanceEntry legacy = readLegacyConnection(stateDir);
        return legacy == null ? List.of() : List.of(legacy);
    }

    private static InstanceEntry readLegacyConnection(final Path stateDir) {
        final Path file = stateDir.resolve(CONNECTION_FILE);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
            return null;
        }
        final InstanceEntry entry = parseInstanceFile(file);
        if (entry == null) {
            return null;
        }
        if (entry.pid > 0L && !isProcessAlive(entry.pid, entry.processStartInstant)) {
            return null;
        }
        return entry;
    }

    private static InstanceEntry parseInstanceFile(final Path file) {
        try {
            final String content = Files.readString(file, StandardCharsets.UTF_8);
            final String endpoint = jsonString(content, "endpoint");
            if (endpoint == null || !isValidLoopbackEndpoint(endpoint)) {
                return null;
            }
            final String instanceId = jsonString(content, "instanceId");
            final long pid = jsonLong(content, "pid", 0L);
            final String processStartInstant = jsonString(content, "processStartInstant");
            final int preferredPort = (int) jsonLong(content, "preferredPort", 0L);
            final boolean portFallback = "true".equals(jsonMember(content, "portFallback"));
            final String startedAt = jsonString(content, "startedAt");
            final String lastActiveAt = jsonString(content, "lastActiveAt");
            final String activeDocRaw = jsonMember(content, "activeDocument");
            final String docId = activeDocRaw == null ? null : jsonString(activeDocRaw, "documentId");
            final String docName = activeDocRaw == null ? null : jsonString(activeDocRaw, "name");
            final String docRelativePath = activeDocRaw == null ? null : jsonString(activeDocRaw, "relativePath");
            return new InstanceEntry(
                    instanceId,
                    pid,
                    processStartInstant,
                    endpoint,
                    preferredPort,
                    portFallback,
                    startedAt,
                    lastActiveAt,
                    docId,
                    docName,
                    docRelativePath);
        } catch (IOException unavailable) {
            return null;
        }
    }

    private static InstanceEntry matchInstance(final List<InstanceEntry> instances, final String selector) {
        for (InstanceEntry entry : instances) {
            if (matchesInstanceSelector(entry, selector)) {
                return entry;
            }
        }
        return null;
    }

    private static boolean matchesInstanceSelector(final InstanceEntry entry, final String selector) {
        if (entry.instanceId != null && entry.instanceId.equals(selector)) {
            return true;
        }
        return entry.pid > 0L && Long.toString(entry.pid).equals(selector);
    }

    private static InstanceEntry matchProject(final List<InstanceEntry> instances, final String selector) {
        final String needle = selector.strip().toLowerCase(Locale.ROOT);
        InstanceEntry partial = null;
        for (InstanceEntry entry : instances) {
            if (exactMatch(entry.docId, needle)
                    || exactMatch(entry.docName, needle)
                    || exactMatch(entry.docRelativePath, needle)) {
                return entry;
            }
            if (partial == null
                    && (containsIgnoreCase(entry.docName, needle)
                            || containsIgnoreCase(entry.docRelativePath, needle))) {
                partial = entry;
            }
        }
        return partial;
    }

    private static boolean exactMatch(final String value, final String lowerNeedle) {
        return value != null && value.strip().toLowerCase(Locale.ROOT).equals(lowerNeedle);
    }

    private static boolean containsIgnoreCase(final String value, final String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static boolean isProcessAlive(final long pid, final String processStartInstant) {
        if (pid <= 0L) {
            return false;
        }
        final Optional<ProcessHandle> handleOpt = ProcessHandle.of(pid);
        if (handleOpt.isEmpty()) {
            return false;
        }
        final ProcessHandle handle = handleOpt.get();
        if (!handle.isAlive()) {
            return false;
        }
        if (processStartInstant == null || processStartInstant.isBlank()) {
            return true;
        }
        final Instant recorded;
        try {
            recorded = Instant.parse(processStartInstant.strip());
        } catch (DateTimeParseException invalid) {
            return false;
        }
        final Optional<Instant> actualOpt = handle.info().startInstant();
        if (actualOpt.isEmpty()) {
            return true;
        }
        final long diffMillis =
                Math.abs(Duration.between(recorded, actualOpt.get()).toMillis());
        return diffMillis <= START_INSTANT_TOLERANCE_MILLIS;
    }

    private static Instant sortTimestamp(final InstanceEntry entry) {
        final Instant active = parseInstantOrNull(entry.lastActiveAt);
        if (active != null) return active;
        final Instant started = parseInstantOrNull(entry.startedAt);
        return started != null ? started : Instant.EPOCH;
    }

    private static Instant parseInstantOrNull(final String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Instant.parse(raw.strip());
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static void deleteStaleFileQuietly(final Path file) {
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file)) {
                Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // Best-effort lazy reclamation.
        }
    }

    static String formatInstancesJson(final List<InstanceEntry> instances) {
        final StringBuilder out = new StringBuilder(256);
        out.append('[');
        for (int index = 0; index < instances.size(); index++) {
            if (index > 0) out.append(',');
            final InstanceEntry entry = instances.get(index);
            out.append('{');
            boolean first = true;
            if (entry.instanceId != null) {
                appendJsonField(out, first, "instanceId", "\"" + escape(entry.instanceId) + "\"");
                first = false;
            }
            appendJsonField(out, first, "pid", Long.toString(entry.pid));
            first = false;
            appendJsonField(out, first, "endpoint", "\"" + escape(entry.endpoint) + "\"");
            appendJsonField(out, first, "preferredPort", Integer.toString(entry.preferredPort));
            appendJsonField(out, first, "portFallback", Boolean.toString(entry.portFallback));
            if (entry.startedAt != null) {
                appendJsonField(out, first, "startedAt", "\"" + escape(entry.startedAt) + "\"");
            }
            if (entry.lastActiveAt != null) {
                appendJsonField(out, first, "lastActiveAt", "\"" + escape(entry.lastActiveAt) + "\"");
            }
            if (entry.docId != null && entry.docName != null && entry.docRelativePath != null) {
                final String docJson = "{\"documentId\":\"" + escape(entry.docId)
                        + "\",\"name\":\"" + escape(entry.docName)
                        + "\",\"relativePath\":\"" + escape(entry.docRelativePath) + "\"}";
                appendJsonField(out, first, "activeDocument", docJson);
            }
            out.append('}');
        }
        out.append(']');
        return out.toString();
    }

    private static void appendJsonField(
            final StringBuilder out, final boolean first, final String name, final String rawJsonValue) {
        if (!first) out.append(',');
        out.append('"').append(name).append("\":").append(rawJsonValue);
    }

    private static long jsonLong(final String json, final String name, final long defaultValue) {
        final String token = jsonMember(json, name);
        if (token == null) return defaultValue;
        try {
            return Long.parseLong(token.strip());
        } catch (NumberFormatException invalid) {
            return defaultValue;
        }
    }

    static final class TargetSelector {
        static final TargetSelector NONE = new TargetSelector(null, null, null);
        final String endpoint;
        final String instance;
        final String project;

        TargetSelector(final String endpoint, final String instance, final String project) {
            this.endpoint = endpoint;
            this.instance = instance;
            this.project = project;
        }
    }

    static final class BridgeOptions {
        final Path stateDir;
        final Path accessFile;
        final boolean portableNames;
        final String toolShape;
        final String toolScope;
        final boolean strictScope;
        final boolean listInstances;
        final TargetSelector selector;

        BridgeOptions(
                final Path stateDir,
                final Path accessFile,
                final boolean portableNames,
                final String toolShape,
                final String toolScope,
                final boolean strictScope,
                final boolean listInstances,
                final TargetSelector selector) {
            this.stateDir = stateDir;
            this.accessFile = accessFile;
            this.portableNames = portableNames;
            this.toolShape = toolShape;
            this.toolScope = toolScope;
            this.strictScope = strictScope;
            this.listInstances = listInstances;
            this.selector = selector;
        }

        Options toOptions() {
            return new Options(stateDir, accessFile, portableNames, toolShape, toolScope, strictScope);
        }
    }

    static final class InstanceEntry {
        final String instanceId;
        final long pid;
        final String processStartInstant;
        final String endpoint;
        final int preferredPort;
        final boolean portFallback;
        final String startedAt;
        final String lastActiveAt;
        final String docId;
        final String docName;
        final String docRelativePath;

        InstanceEntry(
                final String instanceId,
                final long pid,
                final String processStartInstant,
                final String endpoint,
                final int preferredPort,
                final boolean portFallback,
                final String startedAt,
                final String lastActiveAt,
                final String docId,
                final String docName,
                final String docRelativePath) {
            this.instanceId = instanceId;
            this.pid = pid;
            this.processStartInstant = processStartInstant;
            this.endpoint = endpoint;
            this.preferredPort = preferredPort;
            this.portFallback = portFallback;
            this.startedAt = startedAt;
            this.lastActiveAt = lastActiveAt;
            this.docId = docId;
            this.docName = docName;
            this.docRelativePath = docRelativePath;
        }
    }

    /**
     * Returns the verbatim source token of the top-level member {@code name} in a
     * JSON object document, or {@code null} when the document is not an object or
     * the member is absent. The scan walks the document structurally - strings
     * honour backslash escapes and nested containers are skipped by depth - so a
     * same-named key inside a nested value cannot shadow the top-level member.
     */
    private static String jsonMember(final String json, final String name) {
        int index = skipWhitespace(json, 0);
        if (index >= json.length() || json.charAt(index) != '{') {
            return null;
        }
        index = skipWhitespace(json, index + 1);
        if (index < json.length() && json.charAt(index) == '}') {
            return null;
        }
        while (index < json.length()) {
            if (json.charAt(index) != '"') {
                return null;
            }
            final int keyStart = index;
            index = skipString(json, index);
            if (index < 0) {
                return null;
            }
            final String key = decodeString(json, keyStart, index);
            if (key == null) {
                return null;
            }
            index = skipWhitespace(json, index);
            if (index >= json.length() || json.charAt(index) != ':') {
                return null;
            }
            index = skipWhitespace(json, index + 1);
            final int valueStart = index;
            index = skipValue(json, index);
            if (index < 0) {
                return null;
            }
            if (key.equals(name)) {
                return json.substring(valueStart, index);
            }
            index = skipWhitespace(json, index);
            if (index >= json.length()) {
                return null;
            }
            final char separator = json.charAt(index++);
            if (separator == '}') {
                return null;
            }
            if (separator != ',') {
                return null;
            }
            index = skipWhitespace(json, index);
        }
        return null;
    }

    /** Returns the decoded string of the top-level member {@code name}, or {@code null}. */
    private static String jsonString(final String json, final String name) {
        final String token = jsonMember(json, name);
        if (token == null || !token.startsWith("\"") || token.length() < 2) {
            return null;
        }
        return decodeString(token, 0, token.length());
    }

    private static int skipWhitespace(final String json, final int start) {
        int index = start;
        while (index < json.length()) {
            final char c = json.charAt(index);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                break;
            }
            index++;
        }
        return index;
    }

    /** Returns the index after a complete string token, or -1 when unterminated. */
    private static int skipString(final String json, final int start) {
        for (int index = start + 1; index < json.length(); index++) {
            final char c = json.charAt(index);
            if (c == '\\') {
                index++;
            } else if (c == '"') {
                return index + 1;
            }
        }
        return -1;
    }

    /** Returns the index after a complete JSON value, or -1 when malformed. */
    private static int skipValue(final String json, final int start) {
        if (start >= json.length()) {
            return -1;
        }
        final char first = json.charAt(start);
        switch (first) {
            case '"':
                return skipString(json, start);
            case '{':
            case '[': {
                int depth = 0;
                for (int index = start; index < json.length(); index++) {
                    final char c = json.charAt(index);
                    if (c == '"') {
                        index = skipString(json, index) - 1;
                        if (index < -1) {
                            return -1;
                        }
                    } else if (c == '{' || c == '[') {
                        depth++;
                    } else if (c == '}' || c == ']') {
                        depth--;
                        if (depth == 0) {
                            return index + 1;
                        }
                    }
                }
                return -1;
            }
            default: {
                if (json.startsWith("true", start)) return start + 4;
                if (json.startsWith("false", start)) return start + 5;
                if (json.startsWith("null", start)) return start + 4;
                return skipNumber(json, start);
            }
        }
    }

    private static int skipNumber(final String json, final int start) {
        int index = start;
        if (index < json.length() && json.charAt(index) == '-') {
            index++;
        }
        index = skipDigits(json, index);
        if (index < 0) {
            return -1;
        }
        if (index < json.length() && json.charAt(index) == '.') {
            index = skipDigits(json, index + 1);
            if (index < 0) {
                return -1;
            }
        }
        if (index < json.length() && (json.charAt(index) == 'e' || json.charAt(index) == 'E')) {
            index++;
            if (index < json.length() && (json.charAt(index) == '+' || json.charAt(index) == '-')) {
                index++;
            }
            index = skipDigits(json, index);
            if (index < 0) {
                return -1;
            }
        }
        return index;
    }

    private static int skipDigits(final String json, final int start) {
        int index = start;
        while (index < json.length() && Character.isDigit(json.charAt(index))) {
            index++;
        }
        return index > start ? index : -1;
    }

    /**
     * Decodes the quoted JSON string token spanning {@code [start, end)}, honouring
     * every escape including surrogate pairs, or returns {@code null} when the
     * token is malformed.
     */
    private static String decodeString(final String json, final int start, final int end) {
        final StringBuilder out = new StringBuilder(end - start);
        int index = start + 1;
        final int last = end - 1;
        while (index < last) {
            final char c = json.charAt(index++);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (index >= last) {
                return null;
            }
            final char escape = json.charAt(index++);
            switch (escape) {
                case '"' -> out.append('"');
                case '\\' -> out.append('\\');
                case '/' -> out.append('/');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    try {
                        final int code = Integer.parseInt(json.substring(index, index + 4), 16);
                        index += 4;
                        if (Character.isHighSurrogate((char) code)) {
                            if (index + 6 > last || json.charAt(index) != '\\' || json.charAt(index + 1) != 'u') {
                                return null;
                            }
                            final int low = Integer.parseInt(json.substring(index + 2, index + 6), 16);
                            index += 6;
                            if (!Character.isLowSurrogate((char) low)) {
                                return null;
                            }
                            out.append((char) code).append((char) low);
                        } else {
                            out.append((char) code);
                        }
                    } catch (NumberFormatException | IndexOutOfBoundsException malformed) {
                        return null;
                    }
                }
                default -> {
                    return null;
                }
            }
        }
        return out.toString();
    }

    private static String error(final String id, final String message) {
        return error(id, RELAY_FAILURE_CODE, message);
    }

    static String transportInterruptedError(final String id, final String currentSession) {
        final StringBuilder data = new StringBuilder(256);
        data.append("{\"code\":\"OUTCOME_UNKNOWN\",\"retryWithSameId\":true");
        if (currentSession != null && !currentSession.isBlank()) {
            data.append(",\"sessionId\":\"").append(escape(currentSession)).append('"');
        }
        data.append(",\"recovery\":\"")
                .append(escape(TRANSPORT_INTERRUPTED_RECOVERY))
                .append("\"}");
        return errorWithData(id, RELAY_FAILURE_CODE, TRANSPORT_INTERRUPTED_MESSAGE, data.toString());
    }

    private static String error(final String id, final int code, final String message) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"error\":{\"code\":" + code + ",\"message\":\""
                + escape(message) + "\"}}";
    }

    private static String errorWithData(
            final String id, final int code, final String message, final String rawJsonData) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"error\":{\"code\":" + code + ",\"message\":\""
                + escape(message) + "\",\"data\":" + rawJsonData + "}}";
    }

    private static String escape(final String value) {
        final StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            final char c = value.charAt(index);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }
}
