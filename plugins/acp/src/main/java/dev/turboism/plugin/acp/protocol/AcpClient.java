package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpDigests;
import dev.turboism.plugin.acp.support.AcpPermissionCancellation;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpProjectAccess;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentProtocol;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dependency-free ACP v1 JSON-RPC client over a supervised agent JSONL process.
 *
 * <p>One daemon reader owns stdout parsing, one daemon reader drains stderr, and all writes are
 * serialized under a private lock. Response correlation is bounded by the client's pending map;
 * EOF, malformed UTF-8, invalid JSON, oversized lines, and process closure fail every pending
 * request. The client never logs protocol lines and redacts credential-shaped material from
 * forwarded stderr.</p>
 */
public final class AcpClient implements AutoCloseable {

    static final int MAX_ACP_LINE_CHARS = 8 * 1024 * 1024;
    /** Cross-package constant or field for auth required code. */
    public static final long AUTH_REQUIRED_CODE = -32000L;

    private static final long RPC_INTERNAL_ERROR = -32603L;
    private static final String DEEPSEEK_AGENT_NAME = "deepseek-harness-acp";
    private static final String ANTIGRAVITY_AGENT_NAME = "Antigravity ACP Server";
    private static final String PORTABLE_NAMES = "--portable-tool-names";
    private static final String MCP_STARTUP_FAILURE =
            "mcp-client(turboism): initial connection or tool synchronization failed";
    private static final String SESSION_NEW = "session/new";
    private static final String SESSION_LOAD = "session/load";
    private static final String SESSION_RESUME = "session/resume";
    private static final String SESSION_DELETE = "session/delete";
    private static final String SESSION_ID_KEY = "sessionId";
    private static final String CWD_KEY = "cwd";
    private static final String MCP_SERVERS_KEY = "mcpServers";
    private static final String ERROR_DATA_KEY = "data";
    private static final String ERROR_DETAILS_KEY = "details";
    private static final int MAX_STDERR_LINE_CHARS = 16 * 1024;
    private static final int MAX_PERMISSION_DETAILS_CHARS = 32 * 1024;
    private static final int MAX_UI_METADATA_CHARS = 8 * 1024;
    private static final int MAX_UI_CONTENT_CHARS = 256 * 1024;
    private static final int MAX_PENDING_REQUESTS = 64;
    private static final int MAX_SESSION_ID_CHARS = 512;
    private static final String CONFIG_CHOICES_KEY = "options";
    private static final String CONFIG_CHOICE_GROUP_KEY = "group";
    private static final java.util.regex.Pattern GRAPHEME = java.util.regex.Pattern.compile("\\X");
    private static final java.util.regex.Pattern CREDENTIAL_ASSIGNMENT = java.util.regex.Pattern.compile(
            "(?i)(\\b(?:authorization|token|secret|credential|password)\\s*[:=]\\s*)" + "(?:bearer\\s+)?[^\\s,;]+");
    private static final java.util.regex.Pattern BEARER_VALUE =
            java.util.regex.Pattern.compile("(?i)\\bbearer\\s+[^\\s,;]+");
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(15);

    private final AcpTransport transport;
    private static final int COMMAND_SESSION_LIMIT = 32;
    private final Map<String, List<AcpSlashCommandSupport.CommandDescriptor>> commandCatalogs = new LinkedHashMap<>();
    private final AcpListener listener;
    private final BufferedWriter writer;
    private final Object writeLock = new Object();
    private final ConcurrentHashMap<Long, CompletableFuture<Object>> pending = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AcpPermissionCancellation> permissionScopes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Object, Object> permissionRequests = new ConcurrentHashMap<>();

    private final AtomicLong requestIds = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean terminationReported = new AtomicBoolean();
    private final AtomicReference<String> protocolFailureHint = new AtomicReference<>();
    private final AtomicReference<String> protocolFailurePreview = new AtomicReference<>();
    private final AtomicReference<String> stderrFailureHint = new AtomicReference<>();
    private final CountDownLatch stderrFinished = new CountDownLatch(1);
    private volatile boolean promptImages;
    private volatile boolean promptEmbedded;
    private volatile AcpCapabilities capabilities = AcpCapabilities.NONE;
    private volatile AcpAgentInfo agentInfo = AcpAgentInfo.UNKNOWN;
    private volatile List<AcpAuthMethod> authMethods = List.of();
    private final java.util.concurrent.ThreadPoolExecutor permissionExecutor =
            new java.util.concurrent.ThreadPoolExecutor(
                    1,
                    1,
                    0L,
                    TimeUnit.MILLISECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(8),
                    runnable -> {
                        final Thread thread = new Thread(runnable, "turboism-acp-permission");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
    private final Thread stdoutThread;
    private final Thread stderrThread;

    /**
     * Starts the resolved agent process and completes the ACP initialize handshake.
     *
     * @param configuration the configuration
     * @param listener the listener
     * @return the result
     * @throws IOException if starting the agent transport fails
     * @throws AcpException if the ACP initialize handshake fails
     */
    public static AcpClient start(final AgentLaunchSpec configuration, final AcpListener listener)
            throws IOException, AcpException {
        final AcpClient client = new AcpClient(
                configuration.protocol() == AgentProtocol.ACP
                        ? AcpProcessTransport.start(configuration)
                        : new NativeAgentTransport(configuration),
                listener);
        try {
            client.initialize(DEFAULT_TIMEOUT);
            return client;
        } catch (AcpException | RuntimeException failure) {
            client.close();
            throw failure;
        }
    }

    /**
     * Creates a new {@code AcpClient} instance.
     *
     * @param transport the transport
     * @param listener the listener
     */
    public AcpClient(final AcpTransport transport, final AcpListener listener) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.writer = new BufferedWriter(new OutputStreamWriter(transport.stdin(), StandardCharsets.UTF_8));
        stdoutThread = daemon("turboism-acp-stdout", this::readStdout);
        stderrThread = daemon("turboism-acp-stderr", this::readStderr);
        stdoutThread.start();
        stderrThread.start();
    }

    /**
     * Performs the ACP v1 initialize handshake, advertising terminal-authentication support but no
     * filesystem, terminal, or elicitation hosts.
     */
    void initialize(final Duration timeout) throws AcpException {
        final LinkedHashMap<String, Object> clientInfo = new LinkedHashMap<>();
        clientInfo.put("name", "turboism-acp");
        clientInfo.put("title", "Turboism ACP");
        clientInfo.put("version", "0.1.0");
        final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", 1L);
        params.put("clientCapabilities", Map.of("auth", Map.of("terminal", true)));
        params.put("clientInfo", clientInfo);
        final Map<String, Object> result = object(await(request("initialize", params), timeout));
        if (longValue(result.get("protocolVersion")) != 1L) {
            throw new AcpException("agent returned an unsupported ACP protocol version");
        }
        final Map<String, Object> info = objectOrEmpty(result.get("agentInfo"));
        agentInfo = new AcpAgentInfo(
                redactedUi(display(info.get("name")), MAX_UI_METADATA_CHARS),
                redactedUi(display(info.get("title")), MAX_UI_METADATA_CHARS),
                redactedUi(display(info.get("version")), MAX_UI_METADATA_CHARS));
        capabilities = AcpCapabilities.from(result.get("agentCapabilities"));
        final Map<String, Object> promptCapabilities =
                objectOrEmpty(objectOrEmpty(result.get("agentCapabilities")).get("promptCapabilities"));
        promptImages = Boolean.TRUE.equals(promptCapabilities.get("image"));
        promptEmbedded = Boolean.TRUE.equals(promptCapabilities.get("embeddedContext"));
        authMethods = authMethods(result.get("authMethods"));
    }

    /** Identity advertised by the connected agent during initialization. */
    public record AcpAgentInfo(String name, String title, String version) {
        /** Cross-package constant or field for unknown. */
        public static final AcpAgentInfo UNKNOWN = new AcpAgentInfo("", "", "");

        /**
         * Creates a new {@code AcpAgentInfo} instance.
         *
         * @param name the name
         * @param title the title
         * @param version the version
         */
        public AcpAgentInfo {
            name = Objects.requireNonNullElse(name, "");
            title = Objects.requireNonNullElse(title, "");
            version = Objects.requireNonNullElse(version, "");
        }

        /**
         * Handles display name.
         *
         * @return the result
         */
        public String displayName() {
            return !title.isBlank() ? title : name;
        }
    }

    /**
     * Returns the connected agent's self-reported identity.
     *
     * @return the result
     */
    public AcpAgentInfo agentInfo() {
        return agentInfo;
    }

    /**
     * Returns the exact session lifecycle surface advertised by the agent during initialization.
     *
     * @return the result
     */
    public AcpCapabilities capabilities() {
        return capabilities;
    }

    /**
     * Returns the authentication methods the agent advertised during initialization.
     *
     * @return the result
     */
    public List<AcpAuthMethod> authMethods() {
        return authMethods;
    }

    /**
     * Creates a new session with the available Turboism MCP transport.
     *
     * @param cwd the cwd
     * @param connection the connection
     * @param timeout the timeout
     * @return the result
     * @throws AcpException if creating the session fails
     */
    public AcpSession newSession(final Path cwd, final McpHttpConnection connection, final Duration timeout)
            throws AcpException {
        return openSession(SESSION_NEW, null, cwd, connection, timeout);
    }

    /**
     * Loads a durable session and rebinds its MCP runtime to the current Turboism endpoint.
     *
     * @param sessionId the session id
     * @param cwd the cwd
     * @param connection the connection
     * @param timeout the timeout
     * @return the result
     * @throws AcpException if loading the session fails
     */
    public AcpSession loadSession(
            final String sessionId, final Path cwd, final McpHttpConnection connection, final Duration timeout)
            throws AcpException {
        return openSession(
                SESSION_LOAD, requireText(sessionId, SESSION_ID_KEY, MAX_SESSION_ID_CHARS), cwd, connection, timeout);
    }

    /**
     * Resumes a durable session without replaying its conversation history.
     *
     * @param sessionId the session id
     * @param cwd the cwd
     * @param connection the connection
     * @param timeout the timeout
     * @return the result
     * @throws AcpException if resuming the session fails
     */
    public AcpSession resumeSession(
            final String sessionId, final Path cwd, final McpHttpConnection connection, final Duration timeout)
            throws AcpException {
        return openSession(
                SESSION_RESUME, requireText(sessionId, SESSION_ID_KEY, MAX_SESSION_ID_CHARS), cwd, connection, timeout);
    }

    private AcpSession openSession(
            final String method,
            final String sessionId,
            final Path cwd,
            final McpHttpConnection connection,
            final Duration timeout)
            throws AcpException {
        final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        if (sessionId != null) params.put(SESSION_ID_KEY, sessionId);
        params.put(CWD_KEY, absolute(cwd));
        final McpAttachment attachment = mcpAttachment(connection, capabilities);
        params.put(MCP_SERVERS_KEY, mcpServers(connection, attachment, cwd));
        cancelAllPermissions();
        try {
            return sessionResponse(sessionId, await(request(method, params), timeout), attachment);
        } catch (AcpException failure) {
            if (attachment == McpAttachment.NONE
                    || !MCP_STARTUP_FAILURE.equals(failure.getMessage())
                    || !Long.valueOf(RPC_INTERNAL_ERROR).equals(failure.code())
                    || !DEEPSEEK_AGENT_NAME.equals(agentInfo.name())) throw failure;
        }
        // DeepSeek rejects the MCP mount before it activates the session, so one retry can restore access.
        params.put(MCP_SERVERS_KEY, List.of());
        return sessionResponse(sessionId, await(request(method, params), timeout), McpAttachment.NONE);
    }

    /**
     * Lists agent-owned durable sessions in the workspace established during ACP initialization.
     *
     * @param timeout the timeout
     * @return the result
     * @throws AcpException if listing sessions fails
     */
    public List<AcpSessionSummary> listSessions(final Duration timeout) throws AcpException {
        final Map<String, Object> response = object(await(request("session/list", Map.of()), timeout));
        final ArrayList<AcpSessionSummary> sessions = new ArrayList<>();
        for (Object rawSession : list(response.get("sessions"))) {
            final Map<String, Object> entry = object(rawSession);
            final String sessionId = string(entry.get("sessionId"));
            final String updatedAt = string(entry.get("updatedAt"));
            if (sessionId != null) {
                sessions.add(new AcpSessionSummary(
                        sessionId,
                        redactedUi(display(entry.get("title")), MAX_UI_METADATA_CHARS),
                        redactedUi(display(updatedAt), MAX_UI_METADATA_CHARS)));
            }
        }
        return List.copyOf(sessions);
    }

    /**
     * Sends one text prompt and completes with the agent's ACP stop reason.
     *
     * @param sessionId the session id
     * @param text the text
     * @return the result
     */
    public CompletableFuture<String> prompt(final String sessionId, final String text) {
        return prompt(sessionId, text, List.of());
    }

    /**
     * Handles prompt.
     *
     * @param sessionId the session id
     * @param text the text
     * @param attachments the attachments
     * @return the result
     */
    public CompletableFuture<String> prompt(
            final String sessionId, final String text, final List<AcpAttachment> attachments) {
        return prompt(sessionId, text, attachments, false);
    }

    /**
     * Handles prompt.
     *
     * @param sessionId the session id
     * @param text the text
     * @param attachments the attachments
     * @param automaticApproval the automatic approval
     * @return the result
     */
    public CompletableFuture<String> prompt(
            final String sessionId,
            final String text,
            final List<AcpAttachment> attachments,
            final boolean automaticApproval) {
        final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
        if (automaticApproval && transport instanceof NativeAgentTransport) {
            params.put(NativeAgentTransport.AUTOMATIC_APPROVAL, true);
        }
        params.put("sessionId", requireText(sessionId, "sessionId", 512));
        final List<Map<String, Object>> blocks = new ArrayList<>();
        if (!text.isEmpty() || attachments.isEmpty()) {
            blocks.add(Map.of("type", "text", "text", requireText(text, "text", 1024 * 1024)));
        }
        if (attachments.size() > AcpAttachment.MAX_COUNT
                || attachments.stream().mapToLong(AcpAttachment::byteSize).sum() > AcpAttachment.MAX_BYTES)
            throw new IllegalArgumentException("Attachments exceed 4 MiB total or 8 files");
        for (AcpAttachment attachment : attachments) blocks.add(attachment.promptBlock(promptImages, promptEmbedded));
        params.put("prompt", blocks);
        final var scope = permissionScope(sessionId, true);
        if (scope == null)
            return CompletableFuture.failedFuture(new AcpException("permission session unavailable; reconnect"));
        return request("session/prompt", params)
                .thenApply(result -> {
                    final String stopReason = string(object(result).get("stopReason"));
                    return stopReason == null ? "unknown" : redactedUi(stopReason, MAX_UI_METADATA_CHARS);
                })
                .whenComplete((result, failure) -> scope.cancel());
    }

    /**
     * Applies an agent-owned configuration option and returns the refreshed catalog.
     *
     * @param sessionId the session id
     * @param configId the config id
     * @param value the value
     * @return the result
     */
    public PendingConfigUpdate setConfigOption(final String sessionId, final String configId, final String value) {
        final CompletableFuture<Object> request = request(
                "session/set_config_option",
                Map.of(
                        "sessionId", requireText(sessionId, "sessionId", 512),
                        "configId", requireText(configId, "configId", 128),
                        "value", requireText(value, "value", 8192)));
        return new PendingConfigUpdate(
                request,
                request.thenApply(result -> configOptions(object(result).get("configOptions"))));
    }

    /**
     * Runs one advertised protocol-driven authentication method.
     *
     * @param methodId the method id
     * @param timeout the timeout
     * @throws AcpException if authentication fails
     */
    public void authenticate(final String methodId, final Duration timeout) throws AcpException {
        await(request("authenticate", Map.of("methodId", requireText(methodId, "methodId", 512))), timeout);
    }

    /**
     * Ends the agent's authenticated state when it advertises the logout capability.
     *
     * @param timeout the timeout
     * @throws AcpException if logout fails
     */
    public void logout(final Duration timeout) throws AcpException {
        await(request("logout", Map.of()), timeout);
    }

    /**
     * Removes a request that the caller stopped waiting for.
     *
     * <p>Conditional removal leaves a concurrently completed response untouched and makes a later
     * response for an abandoned request harmless.</p>
     * @param future the future
     */
    public void abandon(final CompletableFuture<?> future) {
        Objects.requireNonNull(future, "future");
        pending.entrySet().removeIf(entry -> entry.getValue() == future);
        future.cancel(false);
    }

    /** Cross-package type {@code PendingConfigUpdate}. */
    public record PendingConfigUpdate(
            CompletableFuture<Object> request, CompletableFuture<List<AcpConfigOption>> result) {
        /**
         * Creates a new {@code PendingConfigUpdate} instance.
         *
         * @param request the request
         * @param result the result
         */
        public PendingConfigUpdate {
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(result, "result");
        }
    }

    /** Closed ACP session lifecycle surface; omitted fields remain unsupported. */
    public record AcpCapabilities(
            boolean loadSession,
            boolean listSessions,
            boolean closeSession,
            boolean resumeSession,
            boolean deleteSession,
            boolean mcpHttp,
            boolean authLogout) {
        /** Cross-package constant or field for none. */
        public static final AcpCapabilities NONE = new AcpCapabilities(false, false, false, false, false, false, false);

        private static AcpCapabilities from(final Object value) {
            final Map<String, Object> advertised = objectOrEmpty(value);
            final Map<String, Object> sessions = objectOrEmpty(advertised.get("sessionCapabilities"));
            final Map<String, Object> mcp = objectOrEmpty(advertised.get("mcpCapabilities"));
            final Map<String, Object> auth = objectOrEmpty(advertised.get("auth"));
            return new AcpCapabilities(
                    Boolean.TRUE.equals(advertised.get("loadSession")),
                    sessions.containsKey("list"),
                    sessions.containsKey("close"),
                    sessions.containsKey("resume"),
                    sessions.containsKey("delete"),
                    Boolean.TRUE.equals(mcp.get("http")),
                    auth.containsKey("logout"));
        }
    }

    /**
     * Best-effort notification that interrupts the active agent prompt.
     *
     * @param sessionId the session id
     */
    public void cancel(final String sessionId) {
        final String target = requireText(sessionId, "sessionId", 512);
        cancelPermissions(target);
        sendNotification("session/cancel", Map.of("sessionId", target));
    }

    /**
     * Flushes and closes the active durable session before process teardown.
     *
     * @param sessionId the session id
     * @param timeout the timeout
     * @throws AcpException if closing the session fails
     */
    public void closeSession(final String sessionId, final Duration timeout) throws AcpException {
        final String target = requireText(sessionId, "sessionId", 512);
        cancelPermissions(target);
        await(request("session/close", Map.of("sessionId", target)), timeout);
    }

    /**
     * Deletes a durable session owned by the connected agent.
     *
     * @param sessionId the session id
     * @param timeout the timeout
     * @throws AcpException if deleting the session fails
     */
    public void deleteSession(final String sessionId, final Duration timeout) throws AcpException {
        final String target = requireText(sessionId, SESSION_ID_KEY, MAX_SESSION_ID_CHARS);
        cancelPermissions(target);
        await(request(SESSION_DELETE, Map.of(SESSION_ID_KEY, target)), timeout);
    }

    private CompletableFuture<Object> request(final String method, final Object params) {
        if (closed.get()) {
            return CompletableFuture.failedFuture(new AcpException("ACP client is closed"));
        }
        if (pending.size() >= MAX_PENDING_REQUESTS) {
            return CompletableFuture.failedFuture(new AcpException("too many pending ACP requests"));
        }
        final long id = requestIds.getAndIncrement();
        final CompletableFuture<Object> result = new CompletableFuture<>();
        if (pending.putIfAbsent(id, result) != null) {
            return CompletableFuture.failedFuture(new AcpException("ACP request id collision"));
        }
        try {
            final LinkedHashMap<String, Object> message = new LinkedHashMap<>();
            message.put("jsonrpc", "2.0");
            message.put("id", id);
            message.put("method", method);
            message.put("params", params);
            write(message);
        } catch (RuntimeException | AcpException failure) {
            pending.remove(id);
            result.completeExceptionally(failure);
        }
        return result;
    }

    private void sendNotification(final String method, final Object params) {
        if (closed.get()) return;
        final LinkedHashMap<String, Object> message = new LinkedHashMap<>();
        message.put("jsonrpc", "2.0");
        message.put("method", method);
        message.put("params", params);
        try {
            write(message);
        } catch (AcpException failure) {
            fail(failure);
        }
    }

    private void write(final Map<String, ?> message) throws AcpException {
        final String line = Json.stringify(message);
        if (line.length() > MAX_ACP_LINE_CHARS) {
            throw new AcpException("outgoing ACP message exceeds the line limit");
        }
        synchronized (writeLock) {
            if (closed.get()) throw new AcpException("ACP client is closed");
            try {
                writer.write(line);
                writer.write('\n');
                writer.flush();
            } catch (IOException failure) {
                throw new AcpException("could not write to ACP", failure);
            }
        }
    }

    private void readStdout() {
        try (BoundedLineReader lines = new BoundedLineReader(strictUtf8(transport.stdout()), MAX_ACP_LINE_CHARS)) {
            for (String line; (line = lines.readLine()) != null; ) {
                if (line.isBlank()) continue;
                try {
                    dispatch(Json.parseObject(line.getBytes(StandardCharsets.UTF_8)));
                } catch (RuntimeException failure) {
                    protocolFailureHint.compareAndSet(null, protocolLineHint(line));
                    protocolFailurePreview.compareAndSet(null, protocolLinePreview(redact(line)));
                    throw failure;
                }
            }
            if (!closed.get()) {
                awaitStderrAfterProcessExit();
                final String hint = stderrFailureHint.get();
                fail(new AcpException(
                        hint == null ? "ACP stdout closed unexpectedly" : "ACP stdout closed unexpectedly: " + hint));
            }
        } catch (IOException | RuntimeException failure) {
            if (!closed.get()) {
                fail(new AcpException(protocolFailureMessage(), failure));
            }
        }
    }

    private void readStderr() {
        try (BoundedLineReader lines = new BoundedLineReader(strictUtf8(transport.stderr()), MAX_STDERR_LINE_CHARS)) {
            for (BoundedLineReader.Line line; (line = lines.readLineTruncated()) != null; ) {
                stderrFailureHint.compareAndSet(null, protocolLinePreview(redact(line.text())));
                final String redacted = redact(line.text());
                listener.stderr(
                        this,
                        unsafeTruncatedSecret(redacted, line.truncated())
                                ? "<redacted>…"
                                : redacted + (line.truncated() ? "…" : ""));
            }
        } catch (IOException failure) {
            if (!closed.get()) listener.stderr(this, "agent stderr could not be read");
        } finally {
            stderrFinished.countDown();
        }
    }

    private void awaitStderrAfterProcessExit() {
        try {
            stderrFinished.await(250L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void dispatch(final Object value) {
        final Map<String, Object> message = object(value);
        if (!"2.0".equals(string(message.get("jsonrpc")))) {
            throw new IllegalArgumentException("ACP message has an invalid jsonrpc version");
        }
        final Object idValue = message.get("id");
        final String method = string(message.get("method"));
        if (method != null) {
            if (idValue == null) {
                notification(method, objectOrEmpty(message.get("params")));
            } else {
                incomingRequest(idValue, method, objectOrEmpty(message.get("params")));
            }
            return;
        }
        final long id = longValue(idValue);
        final CompletableFuture<Object> future = pending.remove(id);
        if (future == null) return;
        if (message.containsKey("error")) {
            future.completeExceptionally(rpcError(message.get("error")));
        } else if (message.containsKey("result")) {
            future.complete(message.get("result"));
        } else {
            future.completeExceptionally(new AcpException("ACP response has no result or error"));
        }
    }

    private void notification(final String method, final Map<String, Object> params) {
        if (!"session/update".equals(method)) return;
        final String sessionId = safeSessionId(params.get("sessionId"));
        if (sessionId == null) return;
        final Map<String, Object> update = objectOrEmpty(params.get("update"));
        final String kind = string(update.get("sessionUpdate"));
        if ("user_message_chunk".equals(kind)) {
            final Map<String, Object> content = objectOrEmpty(update.get("content"));
            final String text = string(content.get("text"));
            if (text != null) {
                listener.userText(this, sessionId, redactedUi(text, MAX_UI_CONTENT_CHARS));
            }
            dispatchImage(sessionId, content, null, true);
        } else if ("agent_message_chunk".equals(kind)) {
            final Map<String, Object> content = objectOrEmpty(update.get("content"));
            final String text = string(content.get("text"));
            if (text != null) {
                listener.agentText(this, sessionId, redactedUi(text, MAX_UI_CONTENT_CHARS));
            }
            dispatchImage(sessionId, content);
        } else if ("agent_thought_chunk".equals(kind)) {
            final Map<String, Object> content = objectOrEmpty(update.get("content"));
            final String text = string(content.get("text"));
            if (text != null) {
                listener.agentThought(this, sessionId, redactedUi(text, MAX_UI_CONTENT_CHARS));
            }
        } else if ("tool_call".equals(kind)) {
            listener.toolCall(
                    this,
                    sessionId,
                    toolCallKey(update.get("toolCallId")),
                    redactedUi(display(update.get("title")), MAX_UI_METADATA_CHARS),
                    redactedUi(display(update.get("kind")), MAX_UI_METADATA_CHARS),
                    redactedUi(display(update.get("status")), MAX_UI_METADATA_CHARS));
            dispatchToolInput(sessionId, update);
            final List<?> contents = toolContents(update);
            dispatchToolImages(sessionId, toolCallKey(update.get("toolCallId")), contents);
            final String content = contentText(contents);
            if (!content.isEmpty()) {
                listener.toolCallUpdate(
                        this,
                        sessionId,
                        toolCallKey(update.get("toolCallId")),
                        redactedUi(display(update.get("status")), MAX_UI_METADATA_CHARS),
                        redactedUi(content, MAX_UI_CONTENT_CHARS));
            }
        } else if ("tool_call_update".equals(kind)) {
            final List<?> contents = toolContents(update);
            listener.toolCallUpdate(
                    this,
                    sessionId,
                    toolCallKey(update.get("toolCallId")),
                    redactedUi(display(update.get("status")), MAX_UI_METADATA_CHARS),
                    redactedUi(contentText(contents), MAX_UI_CONTENT_CHARS));
            dispatchToolInput(sessionId, update);
            dispatchToolImages(sessionId, toolCallKey(update.get("toolCallId")), contents);
        } else if ("config_option_update".equals(kind)) {
            listener.configOptions(this, sessionId, configOptions(update.get("configOptions")));
        } else if ("available_commands_update".equals(kind)) {
            final var commands = AcpSlashCommandSupport.parseRawDescriptors(
                    update.get("availableCommands"), text -> redactedUi(text, MAX_UI_METADATA_CHARS));
            synchronized (commandCatalogs) {
                commandCatalogs.put(sessionId, commands);
                if (commandCatalogs.size() > COMMAND_SESSION_LIMIT) {
                    commandCatalogs.remove(commandCatalogs.keySet().iterator().next());
                }
            }
            listener.availableCommandDescriptors(this, sessionId, commands);
        } else if ("plan".equals(kind)) {
            listener.plan(this, sessionId, AcpPlanTracker.parseRawEntries(update.get("entries")));
        } else if ("usage_update".equals(kind)) {
            final Object outputTokens = update.get("outputTokens");
            if (outputTokens instanceof Number number && number.longValue() > 0L) {
                listener.usage(this, sessionId, number.longValue());
            }
        }
    }

    private static List<?> toolContents(final Map<String, Object> update) {
        final List<?> contents = list(update.get("content"));
        // ACP content is the adapter's canonical projection. Never merge raw images into it:
        // rawOutput can describe the same image or an older/unrelated representation.
        if (!contents.isEmpty() || update.get("rawOutput") == null) return contents;
        // Some ACP adapters emit only the original result. Reuse the native typed conversion
        // so MCP images/resources stay binary and unsupported audio is not dumped as text.
        return NativeToolContent.from(update.get("rawOutput"));
    }

    private void dispatchToolImages(final String sessionId, final String toolId, final Object contents) {
        var blocks = list(contents);
        for (int index = 0; index < blocks.size(); index++) {
            var content = objectOrEmpty(objectOrEmpty(blocks.get(index)).get("content"));
            if (!"image".equals(content.get("type")) && !"resource".equals(content.get("type"))) continue;
            dispatchImage(
                    sessionId,
                    content,
                    redactedUi(AcpToolImageLabel.label(toolId, blocks, index, AcpClient::redact), 1024));
        }
    }

    private void dispatchImage(final String sessionId, final Map<String, Object> content) {
        dispatchImage(sessionId, content, null, false);
    }

    private void dispatchImage(final String sessionId, final Map<String, Object> content, final String label) {
        dispatchImage(sessionId, content, label, false);
    }

    private void dispatchImage(
            final String sessionId, final Map<String, Object> content, final String label, final boolean user) {
        final Map<String, Object> image =
                "resource".equals(content.get("type")) ? objectOrEmpty(content.get("resource")) : content;
        final String mime = string(image.get("mimeType"));
        final String data = string(image.get(image == content ? "data" : "blob"));
        if (mime == null || !mime.startsWith("image/") || data == null) return;
        try {
            var attachment = AcpAttachment.receivedImage(mime, data);
            if (label != null)
                attachment = new AcpAttachment(
                        label, attachment.mimeType(), attachment.uri(), attachment.data(), attachment.byteSize());
            if (user) listener.userImage(this, sessionId, attachment);
            else listener.agentImage(this, sessionId, attachment);
        } catch (IllegalArgumentException failure) {
            if (!user) listener.agentText(this, sessionId, "[Image unavailable: " + failure.getMessage() + "]");
        }
    }

    private void dispatchToolInput(final String sessionId, final Map<String, Object> update) {
        final Object input = update.get("rawInput");
        if (input == null) return;
        String details = null;
        if (input instanceof Map<?, ?> map) {
            for (String key : List.of("command", "cmd", "script")) {
                if (map.get(key) instanceof String command) {
                    details = command;
                    break;
                }
            }
        }
        if (details == null) {
            if (input instanceof Map<?, ?>) details = Json.stringify(objectOrEmpty(input));
            else if (input instanceof List<?> items) details = Json.stringify(items);
            else details = String.valueOf(input);
        }
        listener.toolInput(
                this, sessionId, toolCallKey(update.get("toolCallId")), redactedUi(details, MAX_UI_CONTENT_CHARS));
    }

    private void incomingRequest(final Object id, final String method, final Map<String, Object> params) {
        if (AcpQuestion.REQUEST_METHOD.equals(method)) {
            incomingQuestionRequest(id, params);
            return;
        }
        if (!"session/request_permission".equals(method)) {
            sendError(id, -32601L, "Method not found");
            return;
        }
        final String sessionId = safeSessionId(params.get("sessionId"));
        if (sessionId == null) {
            sendError(id, -32602L, "Invalid session id");
            return;
        }
        final Map<String, Object> toolCall = objectOrEmpty(params.get("toolCall"));
        final PermissionOptionSet optionSet = permissionOptions(params.get("options"));
        if (optionSet == null) {
            sendError(id, -32602L, "Unsupported permission options");
            return;
        }
        final AcpListener.PermissionRequest request = new AcpListener.PermissionRequest(
                redactedUi(display(toolCall.get("title")), MAX_UI_METADATA_CHARS),
                redactedUi(display(toolCall.get("kind")), MAX_UI_METADATA_CHARS),
                redactedUi(display(toolCall.get("toolCallId")), MAX_UI_METADATA_CHARS),
                permissionDetails(toolCall.get("rawInput")),
                optionSet);
        if (permissionRequests.size() >= 9) {
            sendCancelledPermission(id);
            return;
        }
        final var scope = permissionScope(sessionId, false);
        if (scope == null) {
            sendCancelledPermission(id);
            return;
        }
        final var pendingPermission = new PendingPermission(id, sessionId, request, scope);
        if (permissionRequests.putIfAbsent(id, pendingPermission) != null) {
            fail(new AcpException("duplicate permission request id"));
            return;
        }
        pendingPermission.register();
        if (pendingPermission.answered.get()) return;
        try {
            permissionExecutor.execute(pendingPermission.work);
            if (pendingPermission.answered.get()) permissionExecutor.remove(pendingPermission.work);
        } catch (java.util.concurrent.RejectedExecutionException failure) {
            pendingPermission.answer(AcpListener.PermissionDecision.CANCELLED);
        }
    }

    private final class PendingPermission {
        final Object id;
        final String sessionId;
        final AcpListener.PermissionRequest request;
        final AcpPermissionCancellation scope;
        final AtomicBoolean answered = new AtomicBoolean();
        final Runnable work;
        volatile AcpPermissionCancellation.Registration scopeRegistration;

        PendingPermission(
                Object id, String sessionId, AcpListener.PermissionRequest request, AcpPermissionCancellation scope) {
            this.id = id;
            this.sessionId = sessionId;
            this.request = request;
            this.scope = scope;
            work = () -> answerPermission(this);
        }

        void register() {
            request.cancellation().onCancel(() -> answer(AcpListener.PermissionDecision.CANCELLED));
            scopeRegistration = scope.onCancel(request.cancellation()::cancel);
            if (answered.get()) scopeRegistration.close();
        }

        void answer(AcpListener.PermissionDecision decision) {
            if (!answered.compareAndSet(false, true)) return;
            permissionRequests.remove(id, this);
            permissionExecutor.remove(work);
            if (scopeRegistration != null) scopeRegistration.close();
            if (scope.isCancelled() || request.cancellation().isCancelled())
                decision = AcpListener.PermissionDecision.CANCELLED;
            request.cancellation().cancel();
            if (closed.get()) return;
            final String optionId =
                    switch (decision) {
                        case ALLOW_ONCE -> request.options().allowOnce();
                        case ALLOW_ALWAYS ->
                            request.options().allowAlways() != null
                                    ? request.options().allowAlways()
                                    : request.options().allowOnce();
                        case REJECT_ONCE -> request.options().rejectOnce();
                        case CANCELLED -> null;
                    };
            final Map<String, Object> outcome = optionId == null
                    ? Map.of("outcome", "cancelled")
                    : Map.of("outcome", "selected", "optionId", optionId);
            sendResult(id, Map.of("outcome", outcome));
        }
    }

    private void incomingQuestionRequest(final Object id, final Map<String, Object> params) {
        final String sessionId = safeSessionId(params.get("sessionId"));
        if (sessionId == null) {
            sendError(id, -32602L, "Invalid session id");
            return;
        }
        final AcpQuestion.Request parsed = AcpQuestion.fromRequestParams(params);
        if (parsed.items().isEmpty()) {
            sendError(id, -32602L, "Question request contains no items");
            return;
        }
        if (permissionRequests.size() >= 9) {
            sendResult(id, AcpQuestion.toResponseResult(AcpQuestion.Response.CANCELLED));
            return;
        }
        final var scope = permissionScope(sessionId, false);
        if (scope == null) {
            sendResult(id, AcpQuestion.toResponseResult(AcpQuestion.Response.CANCELLED));
            return;
        }
        final var pendingQuestion = new PendingQuestion(id, sessionId, parsed, scope);
        if (permissionRequests.putIfAbsent(id, pendingQuestion) != null) {
            fail(new AcpException("duplicate question request id"));
            return;
        }
        pendingQuestion.register();
        if (pendingQuestion.answered.get()) return;
        try {
            permissionExecutor.execute(pendingQuestion.work);
            if (pendingQuestion.answered.get()) permissionExecutor.remove(pendingQuestion.work);
        } catch (java.util.concurrent.RejectedExecutionException failure) {
            pendingQuestion.answer(AcpQuestion.Response.CANCELLED);
        }
    }

    private final class PendingQuestion {
        final Object id;
        final String sessionId;
        final AcpQuestion.Request request;
        final AcpPermissionCancellation scope;
        final AtomicBoolean answered = new AtomicBoolean();
        final Runnable work;
        volatile AcpPermissionCancellation.Registration scopeRegistration;

        PendingQuestion(Object id, String sessionId, AcpQuestion.Request request, AcpPermissionCancellation scope) {
            this.id = id;
            this.sessionId = sessionId;
            this.request = request;
            this.scope = scope;
            work = () -> answerQuestion(this);
        }

        void register() {
            request.cancellation().onCancel(() -> answer(AcpQuestion.Response.CANCELLED));
            scopeRegistration = scope.onCancel(request.cancellation()::cancel);
            if (answered.get()) scopeRegistration.close();
        }

        void answer(AcpQuestion.Response response) {
            if (!answered.compareAndSet(false, true)) return;
            permissionRequests.remove(id, this);
            permissionExecutor.remove(work);
            if (scopeRegistration != null) scopeRegistration.close();
            if (scope.isCancelled() || request.cancellation().isCancelled() || response == null) {
                response = AcpQuestion.Response.CANCELLED;
            }
            request.cancellation().cancel();
            if (closed.get()) return;
            sendResult(id, AcpQuestion.toResponseResult(response));
        }
    }

    private void answerQuestion(final PendingQuestion pendingQuestion) {
        if (pendingQuestion.answered.get()) return;
        try {
            pendingQuestion.answer(Objects.requireNonNullElse(
                    listener.question(this, pendingQuestion.sessionId, pendingQuestion.request),
                    AcpQuestion.Response.CANCELLED));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            pendingQuestion.answer(AcpQuestion.Response.CANCELLED);
        }
    }

    private void answerPermission(final PendingPermission pendingPermission) {
        if (pendingPermission.answered.get()) return;
        try {
            pendingPermission.answer(Objects.requireNonNullElse(
                    listener.permission(this, pendingPermission.sessionId, pendingPermission.request),
                    AcpListener.PermissionDecision.CANCELLED));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            pendingPermission.answer(AcpListener.PermissionDecision.CANCELLED);
        }
    }

    private AcpPermissionCancellation permissionScope(final String sessionId, final boolean replace) {
        final AcpPermissionCancellation previous;
        final AcpPermissionCancellation scope;
        synchronized (permissionScopes) {
            if (closed.get()) return null;
            previous = permissionScopes.get(sessionId);
            if (!replace && previous != null) return previous;
            if (previous == null && permissionScopes.size() >= MAX_PENDING_REQUESTS) return null;
            scope = new AcpPermissionCancellation();
            permissionScopes.put(sessionId, scope);
        }
        if (previous != null) previous.cancel();
        return scope;
    }

    private void cancelPermissions(final String sessionId) {
        final var scope = permissionScopes.get(sessionId);
        if (scope != null) scope.cancel();
    }

    private void cancelAllPermissions() {
        permissionScopes.values().forEach(AcpPermissionCancellation::cancel);
    }

    private void sendCancelledPermission(final Object id) {
        sendResult(id, Map.of("outcome", Map.of("outcome", "cancelled")));
    }

    private void sendResult(final Object id, final Object result) {
        final LinkedHashMap<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("result", result);
        try {
            write(response);
        } catch (AcpException failure) {
            fail(failure);
        }
    }

    private void sendError(final Object id, final long code, final String message) {
        final LinkedHashMap<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("error", Map.of("code", code, "message", message));
        try {
            write(response);
        } catch (AcpException failure) {
            fail(failure);
        }
    }

    private AcpSession sessionResponse(final String sessionId, final Object result, final McpAttachment attachment) {
        final Map<String, Object> response = sessionId == null ? object(result) : objectOrEmpty(result);
        final String resolvedId = sessionId == null ? safeSessionId(response.get(SESSION_ID_KEY)) : sessionId;
        if (resolvedId == null) {
            throw new IllegalArgumentException("ACP new-session response has an invalid sessionId");
        }
        return new AcpSession(resolvedId, configOptions(response.get("configOptions")), capabilities, attachment);
    }

    private List<AcpConfigOption> configOptions(final Object value) {
        final List<Object> entries = list(value);
        final ArrayList<AcpConfigOption> options = new ArrayList<>();
        for (Object entry : entries) {
            final Map<String, Object> option = object(entry);
            if (!"select".equals(string(option.get("type")))) continue;
            final String id = configId(option);
            final String name = string(option.get("name"));
            final String current = string(option.get("currentValue"));
            if (id == null || name == null || current == null) continue;
            final ArrayList<AcpConfigOption.Choice> choices = new ArrayList<>();
            for (Object rawChoice : list(option.get(CONFIG_CHOICES_KEY))) {
                final Map<String, Object> choice = object(rawChoice);
                if (string(choice.get(CONFIG_CHOICE_GROUP_KEY)) == null) {
                    addConfigChoice(choices, choice);
                    continue;
                }
                for (Object item : list(choice.get(CONFIG_CHOICES_KEY))) {
                    addConfigChoice(choices, object(item));
                }
            }
            if (!choices.isEmpty()) {
                options.add(new AcpConfigOption(
                        id,
                        redactedUi(name, MAX_UI_METADATA_CHARS),
                        redactedUi(display(option.get("category")), MAX_UI_METADATA_CHARS),
                        redactedUi(display(option.get("description")), MAX_UI_METADATA_CHARS),
                        current,
                        choices));
            }
        }
        return List.copyOf(options);
    }

    private static void addConfigChoice(final List<AcpConfigOption.Choice> choices, final Map<String, Object> choice) {
        final String value = string(choice.get("value"));
        final String name = string(choice.get("name"));
        if (value != null && name != null) {
            choices.add(new AcpConfigOption.Choice(
                    value,
                    redactedUi(name, MAX_UI_METADATA_CHARS),
                    redactedUi(display(choice.get("description")), MAX_UI_METADATA_CHARS)));
        }
    }

    private static String configId(final Map<String, Object> option) {
        // The ACP v1 schema used "id" while later revisions renamed the field to "configId".
        final String renamed = string(option.get("configId"));
        return renamed == null ? string(option.get("id")) : renamed;
    }

    private static List<AcpAuthMethod> authMethods(final Object value) {
        final ArrayList<AcpAuthMethod> methods = new ArrayList<>();
        for (Object entry : list(value)) {
            final Map<String, Object> method = object(entry);
            final String id = string(method.get("id"));
            if (id == null) continue;
            final ArrayList<String> args = new ArrayList<>();
            for (Object arg : list(method.get("args"))) {
                final String argument = string(arg);
                if (argument != null) args.add(argument);
            }
            final LinkedHashMap<String, String> env = new LinkedHashMap<>();
            final Object environment = method.get("env");
            if (environment instanceof Map<?, ?> map) {
                map.forEach((key, val) -> {
                    if (key instanceof String name && val instanceof String text) {
                        env.put(name, text);
                    }
                });
            }
            methods.add(new AcpAuthMethod(
                    id,
                    redactedUi(display(method.get("name")), MAX_UI_METADATA_CHARS),
                    redactedUi(display(method.get("description")), MAX_UI_METADATA_CHARS),
                    "terminal".equals(string(method.get("type")))
                            ? AcpAuthMethod.Kind.TERMINAL
                            : AcpAuthMethod.Kind.AGENT,
                    args,
                    env));
        }
        return List.copyOf(methods);
    }

    /**
     * Handles commands.
     *
     * @param sessionId the session id
     * @return the result
     */
    public List<String> commands(final String sessionId) {
        return AcpSlashCommandSupport.names(commandDescriptors(sessionId));
    }

    /**
     * Returns the structured slash command descriptors advertised for a session.
     *
     * @param sessionId the session id
     * @return normalized command descriptors
     */
    public List<AcpSlashCommandSupport.CommandDescriptor> commandDescriptors(final String sessionId) {
        synchronized (commandCatalogs) {
            return commandCatalogs.getOrDefault(sessionId, List.of());
        }
    }

    /**
     * Handles native codex.
     *
     * @return the result
     */
    public boolean nativeCodex() {
        return transport instanceof NativeAgentTransport nativeAgent && nativeAgent.isCodex();
    }

    private Object await(final CompletableFuture<Object> future, final Duration timeout) throws AcpException {
        try {
            return future.get(Objects.requireNonNull(timeout, "timeout").toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException failure) {
            abandon(future);
            throw new AcpException("timed out waiting for ACP", failure);
        } catch (InterruptedException failure) {
            abandon(future);
            Thread.currentThread().interrupt();
            throw new AcpException("interrupted while waiting for ACP", failure);
        } catch (java.util.concurrent.ExecutionException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof AcpException acp) throw acp;
            throw new AcpException("ACP request failed", cause);
        }
    }

    private List<Object> mcpServers(
            final McpHttpConnection connection, final McpAttachment attachment, final Path directory) {
        return switch (attachment) {
            case STDIO -> List.of(stdioMcpServer(connection.stdioLaunch().orElseThrow(), directory));
            case HTTP_READ_ONLY -> List.of(httpMcpServer(connection));
            case NONE -> List.of();
        };
    }

    /**
     * Picks the MCP attachment form the agent can actually use: a credential-free stdio
     * bridge whenever the connection publishes a launch descriptor — ACP v1 requires every
     * agent to support stdio MCP servers — else the credential-free HTTP form when the
     * agent advertises HTTP MCP support, which stays read-only because the bearer token is
     * never put into the session payload.
     */
    static McpAttachment mcpAttachment(final McpHttpConnection connection, final AcpCapabilities capabilities) {
        if (connection == null) {
            return McpAttachment.NONE;
        }
        if (connection.stdioLaunch().isPresent()) {
            return McpAttachment.STDIO;
        }
        return capabilities.mcpHttp() ? McpAttachment.HTTP_READ_ONLY : McpAttachment.NONE;
    }

    /** How the Turboism MCP server is attached to an ACP session. */
    public enum McpAttachment {
        /** Enum constant representing none. */
        NONE,
        /** Enum constant representing stdio. */
        STDIO,
        /** Enum constant representing http read only. */
        HTTP_READ_ONLY
    }

    private Map<String, Object> stdioMcpServer(final McpStdioLaunch launch, final Path directory) {
        final LinkedHashMap<String, Object> server = new LinkedHashMap<>();
        server.put("name", "turboism");
        server.put("command", launch.command());
        final List<String> arguments = new ArrayList<>(launch.args());
        arguments.add(new AcpProjectAccess(directory).file().toString());
        if (ANTIGRAVITY_AGENT_NAME.equalsIgnoreCase(agentInfo.name())) arguments.add(PORTABLE_NAMES);
        server.put("args", arguments);
        server.put("env", List.of());
        return server;
    }

    private static Map<String, Object> httpMcpServer(final McpHttpConnection connection) {
        final LinkedHashMap<String, Object> server = new LinkedHashMap<>();
        server.put("type", "http");
        server.put("name", "turboism");
        server.put("url", connection.endpoint().toString());
        return server;
    }

    /** Agent-side selectable outcome identifiers for a permission request. */
    public record PermissionOptionSet(String allowOnce, String allowAlways, String rejectOnce) {
        /**
         * Creates a new {@code PermissionOptionSet} instance.
         *
         * @param allowOnce the allow once
         * @param allowAlways the allow always
         * @param rejectOnce the reject once
         */
        public PermissionOptionSet {
            if (allowOnce == null && rejectOnce == null) {
                throw new IllegalArgumentException("at least one permission outcome id is required");
            }
        }
    }

    /**
     * Maps the agent's advertised permission option ids to the client's fixed decisions.
     *
     * <p>ACP v1 agents offer per-kind option sets whose ids are not fully fixed by the schema;
     * well-known ids are preferred and the first available option of each polarity is used as a
     * fallback so mainstream agents remain usable.</p>
     */
    private static PermissionOptionSet permissionOptions(final Object value) {
        String allowOnce = null;
        String allowAlways = null;
        String rejectOnce = null;
        for (Object entry : list(value)) {
            final Map<String, Object> option = object(entry);
            final String optionId = string(option.get("optionId"));
            final String kind = string(option.get("kind"));
            if (optionId == null) continue;
            if ("allow_once".equals(optionId) || "allow".equals(optionId)) {
                allowOnce = optionId;
            } else if ("allow_always".equals(optionId)) {
                allowAlways = optionId;
            } else if ("reject_once".equals(optionId) || "reject".equals(optionId)) {
                rejectOnce = optionId;
            } else if (kind != null) {
                if (allowOnce == null && kind.startsWith("allow")) allowOnce = optionId;
                if (allowAlways == null && "allow_always".equals(kind)) allowAlways = optionId;
                if (rejectOnce == null && kind.startsWith("reject")) rejectOnce = optionId;
            }
        }
        if (allowOnce == null && rejectOnce == null) return null;
        return new PermissionOptionSet(allowOnce, allowAlways, rejectOnce);
    }

    private String permissionDetails(final Object rawInput) {
        final String json;
        try {
            json = redact(
                    rawInput instanceof String text
                            ? text
                            : rawInput instanceof List<?> items
                                    ? Json.stringify(items)
                                    : Json.stringify(objectOrEmpty(rawInput)));
        } catch (RuntimeException failure) {
            return "<unavailable>";
        }
        return bounded(json, MAX_PERMISSION_DETAILS_CHARS);
    }

    private static String redact(final String text) {
        final String assignments = CREDENTIAL_ASSIGNMENT.matcher(text).replaceAll("$1<redacted>");
        return BEARER_VALUE.matcher(assignments).replaceAll("<redacted>");
    }

    private static boolean unsafeTruncatedSecret(final String redacted, final boolean truncated) {
        return truncated && redacted.contains("<redacted>");
    }

    /**
     * Handles failure details.
     *
     * @param failure the failure
     * @return the result
     */
    public static String failureDetails(final Throwable failure) {
        return redactedUi(Objects.requireNonNullElse(failure.getMessage(), ""), 1024);
    }

    private static String redactedUi(final String text, final int maximum) {
        return bounded(redact(text), maximum);
    }

    private static String toolCallKey(final Object value) {
        return AcpDigests.sha256Hex(display(value));
    }

    private static String bounded(final String text, final int maximum) {
        if (text.length() <= maximum) return text;
        final int limit = maximum - 1;
        final java.util.regex.Matcher graphemes = GRAPHEME.matcher(text);
        int end = 0;
        while (graphemes.find() && graphemes.end() <= limit) end = graphemes.end();
        return text.substring(0, end) + "…";
    }

    private void fail(final AcpException failure) {
        if (!closed.compareAndSet(false, true)) return;
        cancelAllPermissions();
        permissionExecutor.shutdownNow();
        completePendingExceptionally(failure);
        closeWriter();
        transport.close();
        if (terminationReported.compareAndSet(false, true)) {
            listener.terminated(this, failure.getMessage());
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            transport.close();
            return;
        }
        cancelAllPermissions();
        permissionExecutor.shutdownNow();
        completePendingExceptionally(new AcpException("ACP client closed"));
        closeWriter();
        transport.close();
    }

    private void closeWriter() {
        synchronized (writeLock) {
            try {
                writer.close();
            } catch (IOException ignored) {
                // Process termination below owns final cleanup.
            }
        }
    }

    private void completePendingExceptionally(final AcpException failure) {
        final List<CompletableFuture<Object>> requests = List.copyOf(pending.values());
        pending.clear();
        requests.forEach(future -> future.completeExceptionally(failure));
    }

    private static Thread daemon(final String name, final Runnable work) {
        final Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        return thread;
    }

    private static InputStreamReader strictUtf8(final java.io.InputStream stream) {
        return new InputStreamReader(
                Objects.requireNonNull(stream, "stream"),
                StandardCharsets.UTF_8
                        .newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT));
    }

    // ACP JSON object maps parsed by Json always have String keys.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("ACP value must be an object");
        }
        return (Map<String, Object>) map;
    }

    private static Map<String, Object> objectOrEmpty(final Object value) {
        return value == null ? Map.of() : object(value);
    }

    // instanceof List<?> verifies the ACP JSON array before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    private static List<Object> list(final Object value) {
        if (value == null) return List.of();
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("ACP value must be an array");
        }
        return (List<Object>) list;
    }

    private static long longValue(final Object value) {
        if (value instanceof Long number) return number;
        if (value instanceof Integer number) return number.longValue();
        if (value instanceof BigDecimal number) return number.longValueExact();
        throw new IllegalArgumentException("ACP id must be an integer");
    }

    private static String string(final Object value) {
        return value instanceof String text ? text : null;
    }

    private static String display(final Object value) {
        final String text = string(value);
        return text == null ? "" : text;
    }

    private static String contentText(final Object value) {
        final StringBuilder text = new StringBuilder();
        for (Object entry : list(value)) {
            final Map<String, Object> wrapper = object(entry);
            final Map<String, Object> content = objectOrEmpty(wrapper.get("content"));
            final String chunk = string(content.get("text"));
            if (chunk != null) text.append(chunk);
        }
        return text.toString();
    }

    private AcpException rpcError(final Object value) {
        final Map<String, Object> error = object(value);
        final String message = string(error.get("message"));
        final Long code = errorCode(error.get("code"));
        if (DEEPSEEK_AGENT_NAME.equals(agentInfo.name())
                && Long.valueOf(RPC_INTERNAL_ERROR).equals(code)
                && MCP_STARTUP_FAILURE.equals(
                        objectOrEmpty(error.get(ERROR_DATA_KEY)).get(ERROR_DETAILS_KEY))) {
            return new AcpException(MCP_STARTUP_FAILURE, code);
        }
        final String text = message == null ? "ACP request returned an error" : redact(message);
        return new AcpException(text, code);
    }

    private static Long errorCode(final Object value) {
        if (value instanceof Long number) return number;
        if (value instanceof Integer number) return number.longValue();
        if (value instanceof BigDecimal number) return number.longValueExact();
        return null;
    }

    private static String absolute(final Path path) {
        return Objects.requireNonNull(path, "cwd").toAbsolutePath().normalize().toString();
    }

    private static String protocolLineHint(final String line) {
        if (line.startsWith("Picked up JAVA_TOOL_OPTIONS")) {
            return "the selected Java launcher wrote JAVA_TOOL_OPTIONS text to ACP stdout";
        }
        if (line.startsWith("Error:") || line.startsWith("Usage:")) {
            return "the configured executable wrote launcher text to ACP stdout";
        }
        return "the configured executable wrote non-JSON text to ACP stdout";
    }

    private static String protocolLinePreview(final String line) {
        final String lower = line.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("bearer ")
                || containsCredentialAssignment(lower)
                || lower.contains("authorization:")
                || lower.contains("password=")) {
            return "<redacted>";
        }
        final int maximum = Math.min(line.length(), 160);
        final StringBuilder preview = new StringBuilder(maximum);
        for (int index = 0; index < maximum; index++) {
            final char value = line.charAt(index);
            preview.append(value >= 0x20 && value <= 0x7e ? value : '?');
        }
        return preview.toString();
    }

    private static boolean containsCredentialAssignment(final String lower) {
        return lower.contains("token=")
                || lower.contains("token:")
                || lower.contains("credential=")
                || lower.contains("credential:")
                || lower.contains("secret=")
                || lower.contains("secret:")
                || lower.contains("authorization=");
    }

    private String protocolFailureMessage() {
        final String hint = protocolFailureHint.get();
        final String preview = protocolFailurePreview.get();
        final StringBuilder message = new StringBuilder("ACP output is invalid");
        if (hint != null) message.append(": ").append(hint);
        if (preview != null) message.append("; first line: ").append(preview);
        return message.toString();
    }

    private String safeSessionId(final Object value) {
        final String sessionId = string(value);
        if (sessionId == null || sessionId.isBlank() || sessionId.length() > 512 || sessionId.indexOf('\0') >= 0) {
            return null;
        }
        final String redacted = redact(sessionId);
        if (!redacted.equals(sessionId) || sessionId.regionMatches(true, 0, "Bearer ", 0, "Bearer ".length())) {
            throw new IllegalArgumentException("ACP sessionId contained authorization material");
        }
        return sessionId;
    }

    private static String requireText(final String value, final String name, final int maximum) {
        final String text = Objects.requireNonNull(value, name);
        if (text.isBlank() || text.length() > maximum || text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return text;
    }
}
