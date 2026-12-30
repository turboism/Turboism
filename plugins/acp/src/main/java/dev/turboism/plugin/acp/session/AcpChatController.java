package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpException;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.CustomModelOptionMerger;
import dev.turboism.plugin.acp.support.NativeCustomModelDiscovery;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Serial lifecycle controller joining the paired Swing view, the MCP registry, and one external
 * ACP agent process.
 *
 * <p>One serial executor owns local conversations and their provider-specific session bindings.</p>
 */
public final class AcpChatController implements AutoCloseable, AcpListener {

    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration CLIENT_START_TIMEOUT = Duration.ofSeconds(15);
    static final int MAX_ACTIVE_CHECKPOINTS = 32;
    static final int MAX_PENDING_LOAD_EVENTS = 4096;
    static final long MAX_PENDING_LOAD_TEXT_BYTES = 1024L * 1024L;
    static final int MAX_PROMPT_CHARS = 1024 * 1024;
    private static final String DEEPSEEK_AGENT_ID = "deepseek";
    private static final String USER_HOME_PROPERTY = "user.home";
    static final String SYSTEM_BOUNDARY = "Turboism session context:\n";
    static final List<AcpTargetSdk> DEFAULT_TARGET_SDK_CHOICES = List.of(AcpTargetSdk.values());

    final PluginContext context;
    final AcpPluginSettings settings;
    final ClientStarter clientStarter;
    final Duration clientStartTimeout;
    final View view;
    final ExecutorService serial;
    final ExecutorService detection;
    final Object stateLock = new Object();
    final Object uiLock = new Object();
    final ArrayDeque<AcpStreamDispatch.UiUpdate> pendingUi = new ArrayDeque<>();
    final AtomicBoolean closed = new AtomicBoolean();
    final AtomicLong receivedOutput = new AtomicLong();
    final AtomicReference<AcpClient> client = new AtomicReference<>();
    final AtomicReference<AcpConnectionCoordinator.PendingSettings> pendingSettings = new AtomicReference<>();
    ConversationHistory history;
    AcpHistoryCoordinator.HistoryTurn recording;
    boolean uiDrainScheduled;
    boolean uiOverflowReported;
    AcpStreamDispatch.LoadTransaction loadTransaction;
    CompletableFuture<?> activeConfigUpdate;
    long generationCounter;
    long sessionGeneration;
    volatile AcpSession session;
    volatile String ephemeralSessionId;
    volatile McpHttpConnection mcpConnection;
    volatile AgentLaunchSpec launchSpec;
    volatile String activeHarnessId;
    /** Harness the active conversation leaves behind; cleared once the new session is bound. */
    String pendingSwitchFrom;
    /** Harness that owns the live session, used to detect a real switch. */
    volatile String boundAgentLabel;
    /** Reads the Cubism model document the conversation runs in; blank when none is open. */
    final Supplier<String> activeModel;

    final AcpModelEntityIndex entityIndex;
    final Supplier<AcpSelectionContext> selectionContext;
    final BooleanSupplier includeSelectionContext;

    volatile boolean prompting;
    boolean initialPromptPending = true;
    AcpTargetSdk promptedTargetSdk;
    volatile PermissionMode permissionMode = PermissionMode.DEFAULT;
    final Set<String> sessionApprovedTools = ConcurrentHashMap.newKeySet();
    final AtomicReference<Registration> mcpSubscription = new AtomicReference<>();
    final AtomicReference<Optional<McpHttpConnection>> lastMcpSnapshot = new AtomicReference<>(Optional.empty());
    final AtomicBoolean mcpReconnectQueued = new AtomicBoolean();
    final AtomicBoolean detectionCompleted = new AtomicBoolean();
    final AtomicBoolean detectionRequested = new AtomicBoolean();
    final AtomicBoolean detectionRefresh = new AtomicBoolean();
    final AtomicReference<CompletableFuture<Boolean>> detectionPass = new AtomicReference<>();
    final Map<String, TurnCheckpoint> activeCheckpoints = new LinkedHashMap<>();
    final AtomicBoolean navigatingHistory = new AtomicBoolean();
    final AtomicLong checkpointEpoch = new AtomicLong();
    final AtomicBoolean checkpointRefreshQueued = new AtomicBoolean();
    final Object targetSdkLock = new Object();
    boolean targetSdkEditorBound;
    AcpTargetSdk editorTargetSdk;
    List<AcpTargetSdk> targetSdkChoices = DEFAULT_TARGET_SDK_CHOICES;
    CubismModelAccess cachedSupportedTargetSdkModelAccess;
    List<AcpTargetSdk> cachedSupportedTargetSdkChoices;
    AcpTargetSdk lastPublishedTargetSdk;
    List<AcpTargetSdk> lastPublishedTargetSdkChoices;
    boolean targetSdkHostUnsupportedLogged;

    final AcpTurnCheckpointCoordinator checkpoints;
    final AcpStreamDispatch streamDispatch;
    final AcpAgentDetectionCoordinator detectionCoordinator;
    final AcpHistoryCoordinator historyCoordinator;
    final AcpConnectionCoordinator connection;
    final AcpSessionOperations sessionOperations;

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     */
    public AcpChatController(final PluginContext context, final AcpPluginSettings settings, final View view) {
        this(context, settings, view, AcpClient::start);
    }

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     * @param activeModel the active model
     */
    public AcpChatController(
            final PluginContext context,
            final AcpPluginSettings settings,
            final View view,
            final Supplier<String> activeModel) {
        this(context, settings, view, AcpClient::start, CLIENT_START_TIMEOUT, activeModel);
    }

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     * @param activeModel the active model
     * @param entityIndex the event-driven model entity index
     * @param selectionContext supplier of the current editor selection context
     * @param includeSelectionContext supplier reporting whether selection context should be attached
     */
    public AcpChatController(
            final PluginContext context,
            final AcpPluginSettings settings,
            final View view,
            final Supplier<String> activeModel,
            final AcpModelEntityIndex entityIndex,
            final Supplier<AcpSelectionContext> selectionContext,
            final BooleanSupplier includeSelectionContext) {
        this(
                context,
                settings,
                view,
                AcpClient::start,
                CLIENT_START_TIMEOUT,
                activeModel,
                entityIndex,
                selectionContext,
                includeSelectionContext);
    }

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     * @param clientStarter the client starter
     */
    public AcpChatController(
            final PluginContext context,
            final AcpPluginSettings settings,
            final View view,
            final ClientStarter clientStarter) {
        this(context, settings, view, clientStarter, CLIENT_START_TIMEOUT);
    }

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     * @param clientStarter the client starter
     * @param clientStartTimeout the client start timeout
     */
    public AcpChatController(
            final PluginContext context,
            final AcpPluginSettings settings,
            final View view,
            final ClientStarter clientStarter,
            final Duration clientStartTimeout) {
        this(context, settings, view, clientStarter, clientStartTimeout, () -> "");
    }

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     * @param clientStarter the client starter
     * @param clientStartTimeout the client start timeout
     * @param activeModel the active model
     */
    public AcpChatController(
            final PluginContext context,
            final AcpPluginSettings settings,
            final View view,
            final ClientStarter clientStarter,
            final Duration clientStartTimeout,
            final Supplier<String> activeModel) {
        this(
                context,
                settings,
                view,
                clientStarter,
                clientStartTimeout,
                activeModel,
                new AcpModelEntityIndex(),
                () -> AcpSelectionContext.EMPTY,
                () -> true);
    }

    /**
     * Creates a new {@code AcpChatController} instance.
     *
     * @param context the context
     * @param settings the settings
     * @param view the view
     * @param clientStarter the client starter
     * @param clientStartTimeout the client start timeout
     * @param activeModel the active model
     * @param entityIndex the event-driven model entity index
     * @param selectionContext supplier of the current editor selection context
     * @param includeSelectionContext supplier reporting whether selection context should be attached
     */
    public AcpChatController(
            final PluginContext context,
            final AcpPluginSettings settings,
            final View view,
            final ClientStarter clientStarter,
            final Duration clientStartTimeout,
            final Supplier<String> activeModel,
            final AcpModelEntityIndex entityIndex,
            final Supplier<AcpSelectionContext> selectionContext,
            final BooleanSupplier includeSelectionContext) {
        this.activeModel = Objects.requireNonNull(activeModel, "activeModel");
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex");
        this.selectionContext = Objects.requireNonNull(selectionContext, "selectionContext");
        this.includeSelectionContext = Objects.requireNonNull(includeSelectionContext, "includeSelectionContext");
        this.context = Objects.requireNonNull(context, "context");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clientStarter = Objects.requireNonNull(clientStarter, "clientStarter");
        this.clientStartTimeout = Objects.requireNonNull(clientStartTimeout, "clientStartTimeout");
        if (clientStartTimeout.isZero() || clientStartTimeout.isNegative()) {
            throw new IllegalArgumentException("clientStartTimeout must be positive");
        }
        this.view = Objects.requireNonNull(view, "view");
        this.serial = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "turboism-acp-controller");
            thread.setDaemon(true);
            return thread;
        });
        this.detection = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "turboism-acp-detection");
            thread.setDaemon(true);
            return thread;
        });
        this.checkpoints = new AcpTurnCheckpointCoordinator(this);
        this.streamDispatch = new AcpStreamDispatch(this);
        this.detectionCoordinator = new AcpAgentDetectionCoordinator(this);
        this.historyCoordinator = new AcpHistoryCoordinator(this);
        this.connection = new AcpConnectionCoordinator(this);
        this.sessionOperations = new AcpSessionOperations(this);
    }

    /** Connects using the persisted or auto-detected agent selection. */
    public void connect() {
        connection.connectDefault();
    }

    /**
     * Persists the editor state, then connects to the selected agent.
     *
     * @param agentId the agent id
     * @param customCommand the custom command
     * @param initialPrompt the initial prompt
     */
    public void connect(final String agentId, final String customCommand, final String initialPrompt) {
        connect(agentId, customCommand, initialPrompt, settings.proxyAddress());
    }

    /**
     * Persists the editor state including proxy configuration, then connects to the selected agent.
     *
     * @param agentId the agent id
     * @param customCommand the custom command
     * @param initialPrompt the initial prompt
     * @param proxyAddress the proxy address
     */
    public void connect(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        connection.connectWithSettings(agentId, customCommand, initialPrompt, proxyAddress);
    }

    /**
     * Persists the editor state without reconnecting.
     *
     * @param agentId the agent id
     * @param customCommand the custom command
     * @param initialPrompt the initial prompt
     */
    public void saveSettings(final String agentId, final String customCommand, final String initialPrompt) {
        saveSettings(agentId, customCommand, initialPrompt, settings.proxyAddress());
    }

    /**
     * Persists the editor state including proxy configuration without reconnecting.
     *
     * @param agentId the agent id
     * @param customCommand the custom command
     * @param initialPrompt the initial prompt
     * @param proxyAddress the proxy address
     */
    public void saveSettings(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        connection.saveSettingsAsync(agentId, customCommand, initialPrompt, proxyAddress);
    }

    /** Resolves every catalog profile and reports which executables were found. */
    public void detectAgents() {
        detectionCoordinator.detectAgents();
    }

    /** Populates agent detection in the background when startup has not already probed. */
    public void detectAgentsIfNeeded() {
        detectionCoordinator.detectAgentsIfNeeded();
    }

    /**
     * Runs the advertised ACP authentication method selected by the user.
     *
     * @param methodId the method id
     */
    public void authenticate(final String methodId) {
        if (methodId == null || methodId.isBlank()) return;
        submit(() -> connection.authenticateNow(methodId));
    }

    /** Ends the agent's authenticated state when it advertised the logout capability. */
    public void logout() {
        submit(connection::logoutNow);
    }

    /**
     * Opens the agent's documented interactive login command in a visible terminal. Used for
     * agents that do not advertise a protocol-driven authentication method.
     */
    public void openAgentLogin() {
        submit(connection::openAgentLoginNow);
    }

    /**
     * Handles send prompt.
     *
     * @param text the text
     */
    public void sendPrompt(final String text) {
        sendPrompt(text, List.of());
    }

    /**
     * Handles send prompt.
     *
     * @param text the text
     * @param attachments the attachments
     */
    public void sendPrompt(final String text, final List<AcpAttachment> attachments) {
        final String prompt = text == null ? "" : text.strip();
        final List<AcpAttachment> snapshot = List.copyOf(attachments);
        if (prompt.isEmpty() && snapshot.isEmpty()) return;
        submit(() -> sessionOperations.promptNow(prompt, snapshot));
    }

    /** Handles new session. */
    public void newSession() {
        submit(sessionOperations::newSessionNow);
    }

    /**
     * Handles select session.
     *
     * @param sessionId the session id
     */
    public void selectSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> sessionOperations.selectSessionNow(sessionId));
    }

    /**
     * Deletes both the agent-side session and its local ACP conversation record.
     *
     * @param sessionId the session id
     */
    public void deleteSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> sessionOperations.deleteSessionNow(sessionId));
    }

    /**
     * Renames a saved session without mutating its activity timestamp.
     *
     * @param sessionId the session id
     * @param title the new title
     */
    public void renameSession(final String sessionId, final String title) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> sessionOperations.renameSessionNow(sessionId, title));
    }

    /**
     * Updates the pinned state of a saved session and refreshes sidebar ordering.
     *
     * @param sessionId the session id
     * @param pinned whether the session should be pinned at the top
     */
    public void setSessionPinned(final String sessionId, final boolean pinned) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> sessionOperations.setSessionPinnedNow(sessionId, pinned));
    }

    /**
     * Exports a conversation's persisted transcript as Markdown and delivers it on the UI thread.
     *
     * @param sessionId the target session id (or blank to export the active conversation)
     * @param onReady callback receiving the exported Markdown payload, or {@code null} when empty
     */
    public void exportSessionMarkdown(
            final String sessionId, final java.util.function.Consumer<AcpMarkdownExporter.ExportedMarkdown> onReady) {
        Objects.requireNonNull(onReady, "onReady");
        submit(() -> sessionOperations.exportSessionMarkdownNow(sessionId, onReady));
    }

    /** Handles reload session. */
    public void reloadSession() {
        sessionOperations.reloadSession();
    }

    /** Handles refresh sessions. */
    public void refreshSessions() {
        submit(sessionOperations::refreshSessionsNow);
    }

    /**
     * Handles set config option.
     *
     * @param id the id
     * @param value the value
     */
    public void setConfigOption(final String id, final String value) {
        submit(() -> sessionOperations.setConfigNow(id, value));
    }

    /** Cross-package type {@code PermissionMode}. */
    public enum PermissionMode {
        /** Enum constant representing ask. */
        ASK,
        /** Enum constant representing auto. */
        AUTO;

        /** Cross-package constant or field for default. */
        public static final PermissionMode DEFAULT = AUTO;
    }

    PermissionMode permissionMode() {
        return permissionMode;
    }

    /**
     * Handles set permission mode.
     *
     * @param mode the mode
     */
    public void setPermissionMode(final PermissionMode mode) {
        final PermissionMode next = Objects.requireNonNull(mode, "mode");
        permissionMode = next;
        ui(() -> view.showPermissionMode(next));
    }

    /**
     * Handles target sdk.
     *
     * @return the result
     */
    public AcpTargetSdk targetSdk() {
        return detectionCoordinator.targetSdk();
    }

    List<AcpTargetSdk> targetSdkChoices() {
        return detectionCoordinator.targetSdkChoices();
    }

    /** Reads the active Cubism model's target SDK version and updates the ACP control when it changed. */
    public void syncTargetSdkFromEditor() {
        detectionCoordinator.syncTargetSdkFromEditor();
    }

    /**
     * Handles set target sdk.
     *
     * @param sdk the sdk
     */
    public void setTargetSdk(final AcpTargetSdk sdk) {
        detectionCoordinator.setTargetSdk(sdk);
    }

    /** Handles cancel. */
    public void cancel() {
        submit(sessionOperations::cancelNow);
    }

    void disconnect() {
        submit(() -> {
            connection.disconnectNow();
            ui(view::showDisconnected);
        });
    }

    /** Handles open history. */
    public void openHistory() {
        submit(historyCoordinator::loadHistory);
    }

    /**
     * Deletes a saved Antigravity conversation via {@code agy conversations clean --yes <id>}.
     *
     * @param spec the spec
     * @param conversationId the conversation id
     * @return the result
     * @throws IOException if invoking the CLI cleanup process fails
     */
    public static boolean deleteAntigravityConversation(final AgentLaunchSpec spec, final String conversationId)
            throws IOException {
        return AcpSessionOperations.deleteAntigravityConversation(spec, conversationId);
    }

    static String promptPrefix(final String initial) {
        return AcpSessionOperations.promptPrefix(initial);
    }

    static String promptPrefix(final String initial, final AcpTargetSdk targetSdk) {
        return AcpSessionOperations.promptPrefix(initial, targetSdk);
    }

    static String stripPromptPrefix(final String text) {
        return AcpSessionOperations.stripPromptPrefix(text);
    }

    /**
     * Re-evaluates active turn checkpoints in response to host history or document lifecycle events.
     * Driven strictly by host events with zero polling.
     */
    public void refreshTurnCheckpoints() {
        checkpoints.refreshTurnCheckpoints();
    }

    /**
     * Executes rollback or redo for {@code checkpointId} with optimistic concurrency verification
     * and batched UI-thread {@link dev.turboism.sdk.cubism.history.CubismHistory#moveTo} calls.
     *
     * @param checkpointId the checkpoint identifier to roll back or redo
     */
    public void invokeTurnCheckpoint(final String checkpointId) {
        checkpoints.invokeTurnCheckpoint(checkpointId);
    }

    /** Package-private hook for unit tests verifying bounded retention and session-switch cleanup. */
    int activeCheckpointCountForTest() {
        synchronized (stateLock) {
            return activeCheckpoints.size();
        }
    }

    @Override
    public void userText(final AcpClient source, final String sessionId, final String text) {
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.UserTextEvent(text));
    }

    @Override
    public void userImage(final AcpClient source, final String sessionId, final AcpAttachment image) {
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.UserImageEvent(image));
    }

    @Override
    public void agentImage(final AcpClient source, final String sessionId, final AcpAttachment image) {
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.ImageEvent(image));
    }

    @Override
    public void agentText(final AcpClient source, final String sessionId, final String text) {
        streamDispatch.agentText(source, sessionId, text);
    }

    @Override
    public void agentThought(final AcpClient source, final String sessionId, final String text) {
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.AgentThoughtEvent(text));
    }

    @Override
    public void toolCall(
            final AcpClient source,
            final String sessionId,
            final String toolCallId,
            final String title,
            final String kind,
            final String status) {
        streamDispatch.sourceEvent(
                source, sessionId, new AcpStreamDispatch.ToolCallEvent(toolCallId, title, kind, status));
    }

    @Override
    public void toolCallUpdate(
            final AcpClient source,
            final String sessionId,
            final String toolCallId,
            final String status,
            final String content) {
        streamDispatch.sourceEvent(
                source, sessionId, new AcpStreamDispatch.ToolCallUpdateEvent(toolCallId, status, content));
    }

    @Override
    public void toolInput(final AcpClient source, final String sessionId, final String toolCallId, final String input) {
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.ToolInputEvent(toolCallId, input));
    }

    @Override
    public void configOptions(final AcpClient source, final String sessionId, final List<AcpConfigOption> options) {
        streamDispatch.configOptions(source, sessionId, options);
    }

    @Override
    public void availableCommands(final AcpClient source, final String sessionId, final List<String> commands) {
        streamDispatch.publishCommands(source, sessionId);
    }

    @Override
    public void availableCommandDescriptors(
            final AcpClient source,
            final String sessionId,
            final List<dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor> commands) {
        streamDispatch.publishCommands(source, sessionId);
    }

    @Override
    public void plan(final AcpClient source, final String sessionId, final List<AcpPlanTracker.Item> entries) {
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.PlanEvent(entries));
    }

    @Override
    public void usage(final AcpClient source, final String sessionId, final long outputTokens) {
        if (outputTokens > 0L) {
            streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.UsageEvent(outputTokens));
        }
    }

    @Override
    public void stderr(final AcpClient source, final String text) {
        if (client.get() == source) context.logger().warn("acp-agent: " + text);
    }

    @Override
    public void terminated(final AcpClient source, final String message) {
        streamDispatch.terminated(source);
    }

    @Override
    public PermissionDecision permission(
            final AcpClient source, final String sessionId, final PermissionRequest request) {
        return streamDispatch.permission(source, sessionId, request);
    }

    @Override
    public AcpQuestion.Response question(
            final AcpClient source, final String sessionId, final AcpQuestion.Request request) {
        return streamDispatch.question(source, sessionId, request);
    }

    boolean ui(final Runnable work) {
        return streamDispatch.ui(work);
    }

    List<AcpConfigOption> enrichedConfigOptions(final List<AcpConfigOption> options) {
        final String agentId = activeHarnessId != null ? activeHarnessId : settings.agentId();
        final List<String> customModels = settings.customModels(agentId);
        final List<NativeCustomModelDiscovery.DiscoveredModel> discoveredModels = DEEPSEEK_AGENT_ID.equals(agentId)
                ? NativeCustomModelDiscovery.discoverDeepSeekModels(processEnvironment(), processHome())
                        .models()
                : List.of();
        return CustomModelOptionMerger.mergeOptions(options, customModels, discoveredModels);
    }

    private static Map<String, String> processEnvironment() {
        try {
            return System.getenv();
        } catch (SecurityException denied) {
            return Map.of();
        }
    }

    private static Path processHome() {
        final String home = System.getProperty(USER_HOME_PROPERTY, "");
        if (home.isBlank()) return null;
        try {
            return Path.of(home);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    void activateSession(final AcpSession created) {
        sessionOperations.activateSession(created);
    }

    void selectSessionNow(final String sessionId) {
        sessionOperations.selectSessionNow(sessionId);
    }

    AcpStreamDispatch.LoadTransaction beginLoadTransaction(final AcpClient source, final String sessionId) {
        return streamDispatch.beginLoadTransaction(source, sessionId);
    }

    boolean completeLoadTransaction(
            final AcpStreamDispatch.LoadTransaction load, final AcpSession restored, final Runnable onComplete) {
        return streamDispatch.completeLoadTransaction(load, restored, onComplete);
    }

    void discardLoadTransaction(final AcpStreamDispatch.LoadTransaction load) {
        streamDispatch.discardLoadTransaction(load);
    }

    boolean submit(final Runnable work) {
        if (closed.get()) return false;
        try {
            serial.execute(() -> {
                if (!closed.get()) work.run();
            });
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    @Override
    public void close() {
        connection.closeNow();
    }

    /** Cross-package type {@code ClientStarter}. */
    @FunctionalInterface
    public interface ClientStarter {
        /**
         * Handles start.
         *
         * @param configuration the configuration
         * @param listener the listener
         * @return the result
         * @throws IOException if starting the agent transport fails
         * @throws AcpException if the ACP handshake fails
         */
        AcpClient start(AgentLaunchSpec configuration, AcpListener listener) throws IOException, AcpException;
    }

    /** UI contract kept independent from Swing so controller behavior remains testable. */
    public interface View extends AcpChatView {}
}
