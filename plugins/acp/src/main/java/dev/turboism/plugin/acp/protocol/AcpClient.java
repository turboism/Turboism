package dev.turboism.plugin.acp.protocol;

import static dev.turboism.plugin.acp.protocol.AcpPayloadCodec.*;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpProjectAccess;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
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
    private static final int MAX_PENDING_REQUESTS = 64;
    private static final String SET_MODEL = "session/set_model";
    private static final String MODEL_ID_KEY = "modelId";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(15);

    private final AcpTransport transport;
    private final ConcurrentHashMap<String, AcpConfigCatalog.LegacyModels> legacyModels = new ConcurrentHashMap<>();
    private final AcpListener listener;
    private final BufferedWriter writer;
    private final Object writeLock = new Object();
    private final ConcurrentHashMap<Long, CompletableFuture<Object>> pending = new ConcurrentHashMap<>();
    private final AcpInteractiveRequestRouter interactiveRouter;
    private final AcpSessionUpdateDispatcher updateDispatcher;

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
        this.interactiveRouter = new AcpInteractiveRequestRouter(new RouterHost(), MAX_PENDING_REQUESTS);
        this.updateDispatcher = new AcpSessionUpdateDispatcher(this, this.listener);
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
        authMethods = AcpPayloadCodec.authMethods(result.get("authMethods"));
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
        interactiveRouter.cancelAllPermissions();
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
        final var scope = interactiveRouter.permissionScope(sessionId, true);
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
        final String session = requireText(sessionId, "sessionId", 512);
        final String id = requireText(configId, "configId", 128);
        if (AcpConfigCatalog.MODEL_OPTION_ID.equals(id) && legacyModels.containsKey(session)) {
            final String modelId = requireLegacyModelId(value);
            final CompletableFuture<Object> request =
                    request(SET_MODEL, Map.of(SESSION_ID_KEY, session, MODEL_ID_KEY, modelId));
            return new PendingConfigUpdate(
                    request, request.thenApply(result -> legacyModelUpdate(session, modelId, result)));
        }
        final CompletableFuture<Object> request = request(
                "session/set_config_option",
                Map.of(SESSION_ID_KEY, session, "configId", id, "value", requireText(value, "value", 8192)));
        return new PendingConfigUpdate(
                request,
                request.thenApply(result ->
                        AcpConfigCatalog.parseConfigOptions(object(result).get("configOptions"))));
    }

    private List<AcpConfigOption> legacyModelUpdate(final String sessionId, final String modelId, final Object result) {
        final AcpConfigCatalog.LegacyModels current = legacyModels.get(sessionId);
        if (current == null) {
            return AcpConfigCatalog.parseConfigOptions(objectOrEmpty(result).get("configOptions"));
        }
        final AcpConfigCatalog.LegacyUpdate update =
                AcpConfigCatalog.updateLegacy(current, modelId, objectOrEmpty(result));
        legacyModels.put(sessionId, update.state());
        return update.options();
    }

    private static String requireLegacyModelId(final String value) {
        final String modelId = requireText(value, MODEL_ID_KEY, AcpConfigCatalog.MAX_MODEL_ID_CHARS);
        for (int index = 0; index < modelId.length(); index++) {
            final char character = modelId.charAt(index);
            if (Character.isWhitespace(character) || Character.isISOControl(character)) {
                throw new IllegalArgumentException("modelId is invalid");
            }
        }
        return modelId;
    }

    static AcpConfigOption modelOption(final List<AcpConfigOption> options) {
        for (AcpConfigOption option : options) {
            if (AcpConfigCatalog.MODEL_OPTION_ID.equalsIgnoreCase(option.id())
                    || AcpConfigCatalog.MODEL_CATEGORY.equalsIgnoreCase(option.category())) {
                return option;
            }
        }
        return null;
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
        interactiveRouter.cancelPermissions(target);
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
        interactiveRouter.cancelPermissions(target);
        await(request("session/close", Map.of("sessionId", target)), timeout);
        legacyModels.remove(target);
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
        interactiveRouter.cancelPermissions(target);
        await(request(SESSION_DELETE, Map.of(SESSION_ID_KEY, target)), timeout);
        legacyModels.remove(target);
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
        updateDispatcher.dispatch(method, params);
    }

    private void incomingRequest(final Object id, final String method, final Map<String, Object> params) {
        interactiveRouter.handleIncomingRequest(id, method, params);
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
        final AcpConfigCatalog.SessionCatalog catalog =
                AcpConfigCatalog.parseSession(response.get("configOptions"), response.get("models"));
        if (catalog.legacy() != null) {
            legacyModels.put(resolvedId, catalog.legacy());
        } else {
            legacyModels.remove(resolvedId);
        }
        return new AcpSession(resolvedId, catalog.options(), capabilities, attachment);
    }

    /**
     * Handles commands.
     *
     * @param sessionId the session id
     * @return the result
     */
    public List<String> commands(final String sessionId) {
        return updateDispatcher.commands(sessionId);
    }

    /**
     * Returns the structured slash command descriptors advertised for a session.
     *
     * @param sessionId the session id
     * @return normalized command descriptors
     */
    public List<AcpSlashCommandSupport.CommandDescriptor> commandDescriptors(final String sessionId) {
        return updateDispatcher.commandDescriptors(sessionId);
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
     * Handles failure details.
     *
     * @param failure the failure
     * @return the result
     */
    public static String failureDetails(final Throwable failure) {
        return redactedUi(Objects.requireNonNullElse(failure.getMessage(), ""), 1024);
    }

    private void fail(final AcpException failure) {
        if (!closed.compareAndSet(false, true)) return;
        interactiveRouter.cancelAllAndShutdown();
        legacyModels.clear();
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
        interactiveRouter.cancelAllAndShutdown();
        completePendingExceptionally(new AcpException("ACP client closed"));
        legacyModels.clear();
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

    private String protocolFailureMessage() {
        final String hint = protocolFailureHint.get();
        final String preview = protocolFailurePreview.get();
        final StringBuilder message = new StringBuilder("ACP output is invalid");
        if (hint != null) message.append(": ").append(hint);
        if (preview != null) message.append("; first line: ").append(preview);
        return message.toString();
    }

    private final class RouterHost implements AcpInteractiveRequestRouter.Host {
        @Override
        public AcpClient client() {
            return AcpClient.this;
        }

        @Override
        public AcpListener listener() {
            return listener;
        }

        @Override
        public boolean isClosed() {
            return closed.get();
        }

        @Override
        public void sendResult(final Object id, final Object result) {
            AcpClient.this.sendResult(id, result);
        }

        @Override
        public void sendError(final Object id, final long code, final String message) {
            AcpClient.this.sendError(id, code, message);
        }

        @Override
        public void fail(final AcpException failure) {
            AcpClient.this.fail(failure);
        }
    }
}
