package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpException;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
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
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Serial lifecycle controller joining the paired Swing view, the MCP registry, and one external
 * ACP agent process.
 *
 * <p>One serial executor owns local conversations and their provider-specific session bindings.</p>
 */
public final class AcpChatController implements AutoCloseable, AcpListener {

    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration CLIENT_START_TIMEOUT = Duration.ofSeconds(25);
    static final int MAX_ACTIVE_CHECKPOINTS = 32;
    static final int MAX_PENDING_LOAD_EVENTS = 4096;
    static final long MAX_PENDING_LOAD_TEXT_BYTES = 1024L * 1024L;
    static final int MAX_PROMPT_CHARS = 1024 * 1024;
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
    volatile McpHttpConnection mcpConnection;
    volatile AgentLaunchSpec launchSpec;
    volatile String activeHarnessId;
    /** Harness the active conversation leaves behind; cleared once the new session is bound. */
    String pendingSwitchFrom;
    /** Harness that owns the live session, used to detect a real switch. */
    volatile String boundAgentLabel;
    /** Reads the Cubism model document the conversation runs in; blank when none is open. */
    final Supplier<String> activeModel;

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
        this.activeModel = Objects.requireNonNull(activeModel, "activeModel");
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
        streamDispatch.sourceEvent(source, sessionId, new AcpStreamDispatch.AgentTextEvent(text));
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
    public interface View {
        /**
         * Handles show connecting.
         *
         * @param agentLabel the agent label
         */
        void showConnecting(String agentLabel);

        /**
         * Handles show connected.
         *
         * @param agentInfo the agent info
         * @param options the options
         * @param durableSessionsAvailable the durable sessions available
         * @param mcpAttachment the mcp attachment
         */
        void showConnected(
                AcpClient.AcpAgentInfo agentInfo,
                List<AcpConfigOption> options,
                boolean durableSessionsAvailable,
                AcpClient.McpAttachment mcpAttachment);

        /**
         * The agent refused session creation until one advertised authentication method completes.
         *
         * @param methods the methods
         */
        void showAuthRequired(List<AcpAuthMethod> methods);

        /**
         * Handles show config options.
         *
         * @param options the options
         */
        void showConfigOptions(List<AcpConfigOption> options);

        /**
         * Handles show commands.
         *
         * @param commands the commands
         * @param nativeCodex the native codex
         */
        default void showCommands(List<String> commands, boolean nativeCodex) {}

        /**
         * Handles show config updating.
         *
         * @param optionId the option id
         */
        default void showConfigUpdating(final String optionId) {}

        /**
         * Handles show config failure.
         *
         * @param optionId the option id
         * @param confirmedOptions the confirmed options
         */
        default void showConfigFailure(final String optionId, final List<AcpConfigOption> confirmedOptions) {
            showConfigOptions(confirmedOptions);
            showSessionFailure("status.config-failed");
        }

        /**
         * Handles show sessions.
         *
         * @param sessions the sessions
         * @param activeSessionId the active session id
         * @param durableSessionsAvailable the durable sessions available
         */
        void showSessions(List<AcpSessionSummary> sessions, String activeSessionId, boolean durableSessionsAvailable);

        /**
         * Detection results keyed by agent id; the value is the executable path or empty.
         *
         * @param detectedPaths the detected paths
         */
        default void showDetectedAgents(final Map<String, String> detectedPaths) {}

        /**
         * Handles show detection results.
         *
         * @param results the results
         */
        default void showDetectionResults(final Map<String, AgentAvailability.Detection> results) {}

        /**
         * Returns whether the user has unpersisted selection edits in the UI.
         *
         * @return the result
         */
        default boolean isUserSelectionDirty() {
            return false;
        }

        /**
         * Notifies the view that an agent has been automatically selected by detection.
         *
         * @param agentId the agent id
         */
        default void showAgentSelected(final String agentId) {}

        /** Handles clear transcript. */
        void clearTranscript();

        /**
         * Handles show history.
         *
         * @param rows the rows
         * @param agent the agent
         */
        default void showHistory(List<ConversationHistory.Message> rows, String agent) {}

        /** Handles animate session switch. */
        default void animateSessionSwitch() {}

        /**
         * Handles show session creating.
         *
         * @param creating the creating
         */
        default void showSessionCreating(final boolean creating) {}

        /** Handles show prompting. */
        void showPrompting();

        /**
         * Handles show prompt complete.
         *
         * @param stopReason the stop reason
         */
        void showPromptComplete(String stopReason);

        /**
         * Handles show failure.
         *
         * @param localizationKey the localization key
         */
        void showFailure(String localizationKey);

        /**
         * Handles show session failure.
         *
         * @param localizationKey the localization key
         */
        void showSessionFailure(String localizationKey);

        /**
         * Handles show session failure.
         *
         * @param localizationKey the localization key
         * @param details the details
         */
        default void showSessionFailure(final String localizationKey, final String details) {
            showSessionFailure(localizationKey);
        }

        /** Handles show settings saved. */
        void showSettingsSaved();

        /** Handles show disconnected. */
        default void showDisconnected() {}

        /**
         * Handles append user.
         *
         * @param text the text
         */
        void appendUser(String text);

        /**
         * Handles append agent.
         *
         * @param text the text
         */
        void appendAgent(String text);

        /**
         * Handles append attachment.
         *
         * @param attachment the attachment
         * @param user the user
         */
        default void appendAttachment(final AcpAttachment attachment, final boolean user) {}

        /**
         * Handles append thinking.
         *
         * @param text the text
         */
        default void appendThinking(final String text) {}

        /**
         * Handles append tool.
         *
         * @param toolCallId the tool call id
         * @param title the title
         * @param kind the kind
         * @param status the status
         */
        void appendTool(String toolCallId, String title, String kind, String status);

        /**
         * Handles update tool.
         *
         * @param toolCallId the tool call id
         * @param status the status
         * @param content the content
         */
        void updateTool(String toolCallId, String status, String content);

        /**
         * Handles update tool input.
         *
         * @param toolCallId the tool call id
         * @param input the input
         */
        default void updateToolInput(final String toolCallId, final String input) {}

        /**
         * Handles show plan.
         *
         * @param items the items
         */
        default void showPlan(final List<AcpPlanTracker.Item> items) {}

        /**
         * Handles record usage tokens.
         *
         * @param outputTokens the output tokens
         */
        default void recordUsageTokens(final long outputTokens) {}

        /**
         * Handles on permission wait changed.
         *
         * @param waiting the waiting
         */
        default void onPermissionWaitChanged(final boolean waiting) {}

        /**
         * Handles show permission mode.
         *
         * @param mode the mode
         */
        default void showPermissionMode(final PermissionMode mode) {}

        /**
         * Handles show target sdk.
         *
         * @param sdk the sdk
         */
        default void showTargetSdk(final AcpTargetSdk sdk) {}

        /**
         * Handles show target sdk.
         *
         * @param sdk the sdk
         * @param availableChoices the available choices
         */
        default void showTargetSdk(final AcpTargetSdk sdk, final List<AcpTargetSdk> availableChoices) {
            showTargetSdk(sdk);
        }

        /**
         * Handles request permission.
         *
         * @param request the request
         * @return the result
         */
        PermissionDecision requestPermission(PermissionRequest request);

        /**
         * Handles request question.
         *
         * @param request the request
         * @return the result
         */
        default AcpQuestion.Response requestQuestion(final AcpQuestion.Request request) {
            return AcpQuestion.Response.CANCELLED;
        }

        /**
         * Requests explicit user confirmation before launching an unapproved or externally modified
         * custom agent command. Defaults to {@code false} (fail-closed).
         *
         * @param command the custom agent command line awaiting user confirmation
         * @return {@code true} if the user approves launching the command
         */
        default boolean confirmCustomCommand(final String command) {
            return false;
        }

        /**
         * Attaches a newly captured turn checkpoint summary and action link to the latest turn.
         *
         * @param checkpoint the captured turn checkpoint state
         */
        default void showTurnCheckpoint(final TurnCheckpointState checkpoint) {}

        /**
         * Refreshes the displayed state of all active in-memory turn checkpoints.
         *
         * @param checkpoints the updated active checkpoint states
         */
        default void updateTurnCheckpoints(final List<TurnCheckpointState> checkpoints) {}

        /**
         * Reports a checkpoint rollback/redo outcome or failure to the user.
         *
         * @param localizationKey the i18n message key to display
         * @param error {@code true} if reporting an error, {@code false} for informational feedback
         */
        default void showCheckpointFeedback(final String localizationKey, final boolean error) {}

        /**
         * Requests confirmation before rolling back a turn when newer manual edits will also be
         * undone. Defaults to {@code false} (fail-closed).
         *
         * @param checkpoint the checkpoint awaiting rollback confirmation
         * @return {@code true} if the user confirms rolling back subsequent edits
         */
        default boolean confirmCheckpointRollback(final TurnCheckpointState checkpoint) {
            return false;
        }

        /**
         * Requests asynchronous confirmation before rolling back a turn when newer manual edits
         * will also be undone, avoiding blocking the controller's serial executor.
         *
         * @param checkpoint the checkpoint awaiting rollback confirmation
         * @param onResult callback invoked with the user's confirmation choice
         */
        default void confirmCheckpointRollbackAsync(
                final TurnCheckpointState checkpoint, final Consumer<Boolean> onResult) {
            onResult.accept(confirmCheckpointRollback(checkpoint));
        }
    }
}
