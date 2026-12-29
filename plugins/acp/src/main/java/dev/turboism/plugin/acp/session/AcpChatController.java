package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpException;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpPermissionFormatter;
import dev.turboism.plugin.acp.protocol.AcpProcessTransport;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentLocator;
import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.plugin.acp.support.AgentProtocol;
import dev.turboism.plugin.acp.support.AgentTerminalLauncher;
import dev.turboism.plugin.acp.support.SystemProxyEnvironment;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.PluginContext;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Serial lifecycle controller joining the paired Swing view, the MCP registry, and one external
 * ACP agent process.
 *
 * <p>One serial executor owns local conversations and their provider-specific session bindings.</p>
 */
public final class AcpChatController implements AutoCloseable, AcpListener {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final String HISTORY_FAILURE = "status.history-failed";
    private static final String ANTIGRAVITY_HARNESS_ID = "antigravity";
    private static final String ANTIGRAVITY_AGENT_NAME = "Antigravity ACP Server";
    private static final String SAFE_SESSION_TOKEN = "[a-zA-Z0-9][a-zA-Z0-9_-]{0,127}";
    private static final long CLI_DELETE_TIMEOUT_MILLIS = 15_000L;
    private ConversationHistory history;
    private HistoryTurn recording;
    private static final Duration CLIENT_START_TIMEOUT = Duration.ofSeconds(25);
    /**
     * Backstop only: detection normally finishes in seconds per installed CLI. A first connect
     * without a persisted agent must not wait forever on a wedged harness executable.
     */
    private static final Duration DETECTION_WAIT_TIMEOUT = Duration.ofSeconds(60);

    private static final int MAX_PENDING_UI_UPDATES = 256;
    static final int MAX_ACTIVE_CHECKPOINTS = 32;
    private static final int INITIAL_MOVE_BATCH_SIZE = 2;
    private static final int MAX_MOVE_BATCH_SIZE = 8;
    private static final long MOVE_BATCH_BUDGET_NANOS = Duration.ofMillis(32).toNanos();
    static final int MAX_PENDING_LOAD_EVENTS = 4096;
    static final long MAX_PENDING_LOAD_TEXT_BYTES = 1024L * 1024L;
    static final int MAX_PROMPT_CHARS = 1024 * 1024;
    private static final String USER_REQUEST_MARKER = "\n\nUser request:\n";
    private static final String LEGACY_PROMPT_BOUNDARY =
            "Use the Turboism MCP tools for Cubism automation. Also fetch documents from turboism.dev and live2d "
                    + "cubism official website if you need";
    static final String SYSTEM_BOUNDARY = "Turboism session context:\n";
    private static final String TURN_CONTEXT = SYSTEM_BOUNDARY
            + "You assist with Live2D Cubism modeling through Turboism. Default to the active Cubism project. "
            + "Unless the user specifies otherwise, interpret preferences as modeling preferences. "
            + "Use Turboism MCP and the modeling conversation for evidence. Exclude coding rules from preference summaries. "
            + "If you lack project access or evidence, explain the gap and ask for the missing context.\n\n";
    private static final String PLUGIN_DEVELOPMENT_GUIDE = "turboism://guides/plugin-development";
    private static final String PLUGIN_DOCS_OVERVIEW = "https://turboism.dev/docs/en/build-a-plugin/overview";
    private static final String PLUGIN_DOCS_SDK_API = "https://turboism.dev/docs/en/reference/sdk-api";
    private static final String PLUGIN_TEMPLATE = "https://github.com/turboism/turboism-plugin-template";
    private static final String PYTHON_PLUGIN_TEMPLATE = "https://github.com/turboism/turboism-python-plugin-template";
    private static final String PLUGIN_SUBMIT_URL = "https://turboism.dev/plugins/submit";
    private static final String SESSION_GUIDANCE =
            "For Cubism tasks, use Turboism MCP to inspect the active document and model as needed. "
                    + "For rigging guidance, read turboism://guides/modeling-reference when available. "
                    + "For Turboism plugin development, read " + PLUGIN_DEVELOPMENT_GUIDE
                    + " when available. Follow " + PLUGIN_DOCS_OVERVIEW + " and " + PLUGIN_TEMPLATE
                    + ". Compile only against the public SDK at " + PLUGIN_DOCS_SDK_API + ". "
                    + "Use Python 3.10+, " + PYTHON_PLUGIN_TEMPLATE
                    + ", and turboism-sdk for Python plugins and scripts. "
                    + "Package Java plugins as JARs and Python plugins as ZIPs with plugin.json. "
                    + "Install and enable plugins through Turboism Manage Plugins and confirm the pending or hot-reload state. "
                    + "Submit packages at " + PLUGIN_SUBMIT_URL
                    + " after preflight and ask for user confirmation before uploading. "
                    + "Calibrate motion to neutral proportions and visible attachments. Verify endpoint travel, physics and atlas layout. "
                    + "Use turboism.render.interpolation when available to inspect between-key occlusion and confirm parameter restoration. "
                    + "Keep private reference identifiers out of reusable guidance. "
                    + "When modeling from a PSD, import clipping masks and review ArtMesh blending before meshing. "
                    + "Use MULTIPLY for shadows and ADD for luminous highlights such as lower iris reflections. "
                    + "Preserve intentional artwork and manual settings. "
                    + "Consult https://turboism.dev or https://docs.live2d.com/en/cubism-editor-manual/top/ as needed. "
                    + "If the request has no clear subject in the conversation or attachments, ask what the user means.";
    private static final String TARGET_SDK_HEADER = "Target Cubism SDK constraint";
    private static final String USER_INSTRUCTIONS_HEADER = "\n\nUser-configured initial instructions:\n";
    private static final List<AcpTargetSdk> DEFAULT_TARGET_SDK_CHOICES = List.of(AcpTargetSdk.values());

    private final PluginContext context;
    private final AcpPluginSettings settings;
    private final ClientStarter clientStarter;
    private final Duration clientStartTimeout;
    private final View view;
    private final ExecutorService serial;
    private final ExecutorService detection;
    private final Object stateLock = new Object();
    private final Object uiLock = new Object();
    private final ArrayDeque<UiUpdate> pendingUi = new ArrayDeque<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong receivedOutput = new AtomicLong();
    private final AtomicReference<AcpClient> client = new AtomicReference<>();
    private final AtomicReference<PendingSettings> pendingSettings = new AtomicReference<>();
    private boolean uiDrainScheduled;
    private boolean uiOverflowReported;
    private LoadTransaction loadTransaction;
    private CompletableFuture<?> activeConfigUpdate;
    private long generationCounter;
    private long sessionGeneration;
    private volatile AcpSession session;
    private volatile McpHttpConnection mcpConnection;
    private volatile AgentLaunchSpec launchSpec;
    private volatile String activeHarnessId;
    /** Harness the active conversation leaves behind; cleared once the new session is bound. */
    private String pendingSwitchFrom;
    /** Harness that owns the live session, used to detect a real switch. */
    private volatile String boundAgentLabel;
    /** Reads the Cubism model document the conversation runs in; blank when none is open. */
    private final java.util.function.Supplier<String> activeModel;

    private volatile boolean prompting;
    private boolean initialPromptPending = true;
    private AcpTargetSdk promptedTargetSdk;
    private volatile PermissionMode permissionMode = PermissionMode.DEFAULT;
    private final java.util.Set<String> sessionApprovedTools = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final AtomicReference<dev.turboism.sdk.plugin.Registration> mcpSubscription = new AtomicReference<>();
    private final AtomicReference<java.util.Optional<McpHttpConnection>> lastMcpSnapshot =
            new AtomicReference<>(java.util.Optional.empty());
    private final AtomicBoolean mcpReconnectQueued = new AtomicBoolean();
    private final AtomicBoolean detectionCompleted = new AtomicBoolean();
    private final AtomicBoolean detectionRequested = new AtomicBoolean();
    private final AtomicBoolean detectionRefresh = new AtomicBoolean();
    private final AtomicReference<CompletableFuture<Boolean>> detectionPass = new AtomicReference<>();
    private final Map<String, TurnCheckpoint> activeCheckpoints = new LinkedHashMap<>();
    private final AtomicBoolean navigatingHistory = new AtomicBoolean();
    private final AtomicLong checkpointEpoch = new AtomicLong();
    private final AtomicBoolean checkpointRefreshQueued = new AtomicBoolean();
    private final Object targetSdkLock = new Object();
    private boolean targetSdkEditorBound;
    private AcpTargetSdk editorTargetSdk;
    private List<AcpTargetSdk> targetSdkChoices = DEFAULT_TARGET_SDK_CHOICES;
    private CubismModelAccess cachedSupportedTargetSdkModelAccess;
    private List<AcpTargetSdk> cachedSupportedTargetSdkChoices;
    private AcpTargetSdk lastPublishedTargetSdk;
    private List<AcpTargetSdk> lastPublishedTargetSdkChoices;
    private boolean targetSdkHostUnsupportedLogged;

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
            final java.util.function.Supplier<String> activeModel) {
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
            final java.util.function.Supplier<String> activeModel) {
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
    }

    /** Connects using the persisted or auto-detected agent selection. */
    public void connect() {
        submit(() -> {
            ui(() -> view.showConnecting(agentLabel(settings.agentId())));
            if (!settings.hasPersistedAgentId()) {
                awaitDetectionBeforeConnect();
            }
            connectNow();
        });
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
        final PendingSettings pending = new PendingSettings(agentId, customCommand, initialPrompt, proxyAddress);
        pendingSettings.set(pending);
        submit(() -> {
            try {
                if (!saveSettingsNow(agentId, customCommand, initialPrompt, proxyAddress)) return;
                ui(() -> view.showConnecting(agentLabel(settings.agentId())));
                connectNow();
            } finally {
                pendingSettings.compareAndSet(pending, null);
            }
        });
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
        final PendingSettings pending = new PendingSettings(agentId, customCommand, initialPrompt, proxyAddress);
        pendingSettings.set(pending);
        submit(() -> {
            try {
                if (saveSettingsNow(agentId, customCommand, initialPrompt, proxyAddress)) {
                    ui(view::showSettingsSaved);
                }
            } finally {
                pendingSettings.compareAndSet(pending, null);
            }
        });
    }

    /** Resolves every catalog profile and reports which executables were found. */
    public void detectAgents() {
        if (closed.get()) return;
        // An explicit Refresh re-probes even during a sweep. The pending flags coalesce a burst
        // of clicks into one extra sweep instead of queueing one sweep per click. The refresh flag
        // is published first so a sweep that consumes the request cannot miss it.
        detectionRefresh.set(true);
        detectionRequested.set(true);
        startDetection();
    }

    /** Populates agent detection in the background when startup has not already probed. */
    public void detectAgentsIfNeeded() {
        if (detectionCompleted.get()) return;
        startDetection();
    }

    /**
     * Starts one catalog probe sweep on the detection worker instead of the serial lifecycle
     * lane. Discovery spawns external processes, so running it inline delayed every user action
     * queued behind it. A caller that arrives during a sweep joins that sweep.
     */
    private CompletableFuture<Boolean> startDetection() {
        final CompletableFuture<Boolean> pass = new CompletableFuture<>();
        if (closed.get() || !detectionPass.compareAndSet(null, pass)) {
            final CompletableFuture<Boolean> running = detectionPass.get();
            return running != null ? running : CompletableFuture.completedFuture(false);
        }
        try {
            detection.execute(() -> runDetectionPass(pass));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            detectionPass.compareAndSet(pass, null);
            pass.complete(false);
        }
        return pass;
    }

    /** Runs sweeps until no Refresh is pending, so the reported results reflect the last request. */
    private void runDetectionPass(final CompletableFuture<Boolean> pass) {
        try {
            while (!closed.get() && sweepRequested()) publishDetection(detectionRefresh.getAndSet(false));
        } catch (RuntimeException failure) {
            context.logger().warn("Turboism ACP harness detection failed safely");
        } finally {
            detectionPass.compareAndSet(pass, null);
            pass.complete(true);
            // A Refresh that arrived after the loop check saw this pass active; start the follow-up.
            if (!closed.get() && detectionRequested.get()) startDetection();
        }
    }

    /** The first sweep of a controller runs without a Refresh, so an unset flag still counts. */
    private boolean sweepRequested() {
        return detectionRequested.getAndSet(false) || !detectionCompleted.get();
    }

    /**
     * Probes the catalog and publishes the result. Only a user Refresh drops the probe cache;
     * a background sweep reuses it so opening a window costs no new harness processes.
     */
    private void publishDetection(final boolean refresh) {
        if (refresh) AgentAvailability.invalidate();
        final List<AgentProfile> profiles = AgentCatalog.profiles();
        final Map<String, AgentAvailability.Detection> results = AgentAvailability.discoverAll(
                profiles, detail -> context.logger().info("Harness detection: " + detail));
        final Map<String, String> detected = new LinkedHashMap<>();
        AgentProfile firstAvailable = null;
        for (AgentProfile profile : profiles) {
            final AgentAvailability.Detection result =
                    results.getOrDefault(profile.id(), AgentAvailability.NOT_INSTALLED);
            if (result.available() && result.executable() != null) {
                detected.put(profile.id(), result.executable().toString());
                if (firstAvailable == null) {
                    firstAvailable = profile;
                }
            } else {
                detected.put(profile.id(), "");
            }
        }
        detectionCompleted.set(true);
        if (firstAvailable != null) {
            final String selectedId = firstAvailable.id();
            if (inferAgent(selectedId)) {
                context.logger().info("ACP auto-detection: selected available agent '" + selectedId + "'");
                ui(() -> view.showAgentSelected(selectedId));
            }
        }
        ui(() -> {
            view.showDetectionResults(results);
            view.showDetectedAgents(detected);
        });
    }

    /**
     * Applies the detected agent only while the selection is still automatic.
     *
     * <p>Detection runs off the lifecycle lane, so every guard is re-read here: a persisted id, an
     * in-flight settings write, or a user edit on the window all outrank the probe result.</p>
     */
    private boolean inferAgent(final String agentId) {
        if (closed.get() || settings.hasPersistedAgentId() || pendingSettings.get() != null) return false;
        if (view.isUserSelectionDirty()) return false;
        return settings.applyInferredAgentId(agentId);
    }

    /** Blocks the serial lane only until the first detection resolves the inferred agent. */
    private void awaitDetectionBeforeConnect() {
        if (detectionCompleted.get()) return;
        final CompletableFuture<Boolean> pass = startDetection();
        try {
            pass.get(DETECTION_WAIT_TIMEOUT.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException failure) {
            context.logger().warn("Turboism ACP harness detection did not finish before connecting");
        }
    }

    /**
     * Runs the advertised ACP authentication method selected by the user.
     *
     * @param methodId the method id
     */
    public void authenticate(final String methodId) {
        if (methodId == null || methodId.isBlank()) return;
        submit(() -> authenticateNow(methodId));
    }

    /** Ends the agent's authenticated state when it advertised the logout capability. */
    public void logout() {
        submit(this::logoutNow);
    }

    /**
     * Opens the agent's documented interactive login command in a visible terminal. Used for
     * agents that do not advertise a protocol-driven authentication method.
     */
    public void openAgentLogin() {
        submit(() -> {
            try {
                final AgentLaunchSpec spec = launchSpec != null ? launchSpec : resolveLaunchSpec();
                final AgentProfile profile =
                        AgentCatalog.profile(settings.agentId()).orElse(null);
                final List<String> arguments = profile != null
                        ? profile.loginArgumentsFor(java.nio.file.Path.of(spec.executable()))
                        : List.of();
                if (arguments.isEmpty()) {
                    ui(() -> view.showSessionFailure("status.auth-terminal-unavailable"));
                    return;
                }
                openTerminalAuth(spec.executable(), arguments, spec.environment());
            } catch (IllegalArgumentException | IllegalStateException failure) {
                ui(() -> view.showSessionFailure("status.auth-terminal-failed"));
            }
        });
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
        submit(() -> promptNow(prompt, snapshot));
    }

    /** Handles new session. */
    public void newSession() {
        submit(this::newSessionNow);
    }

    /**
     * Handles select session.
     *
     * @param sessionId the session id
     */
    public void selectSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> selectSessionNow(sessionId));
    }

    /**
     * Deletes both the agent-side session and its local ACP conversation record.
     *
     * @param sessionId the session id
     */
    public void deleteSession(final String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> deleteSessionNow(sessionId));
    }

    /**
     * Renames a saved session without mutating its activity timestamp.
     *
     * @param sessionId the session id
     * @param title the new title
     */
    public void renameSession(final String sessionId, final String title) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> renameSessionNow(sessionId, title));
    }

    /**
     * Updates the pinned state of a saved session and refreshes sidebar ordering.
     *
     * @param sessionId the session id
     * @param pinned whether the session should be pinned at the top
     */
    public void setSessionPinned(final String sessionId, final boolean pinned) {
        if (sessionId == null || sessionId.isBlank()) return;
        submit(() -> setSessionPinnedNow(sessionId, pinned));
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
        submit(() -> exportSessionMarkdownNow(sessionId, onReady));
    }

    /** Handles reload session. */
    public void reloadSession() {
        final AcpClient source;
        final String sessionId;
        final long generation;
        synchronized (stateLock) {
            source = client.get();
            if (source == null || session == null || prompting) return;
            sessionId = session.sessionId();
            generation = sessionGeneration;
        }
        submit(() -> {
            if (activeGeneration(source, sessionId, generation)) selectSessionNow(sessionId, true);
        });
    }

    /** Handles refresh sessions. */
    public void refreshSessions() {
        submit(this::refreshSessionsNow);
    }

    /**
     * Handles set config option.
     *
     * @param id the id
     * @param value the value
     */
    public void setConfigOption(final String id, final String value) {
        submit(() -> setConfigNow(id, value));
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
        synchronized (targetSdkLock) {
            if (targetSdkEditorBound) {
                return editorTargetSdk != null ? editorTargetSdk : AcpTargetSdk.AUTO;
            }
        }
        return settings.targetSdk();
    }

    List<AcpTargetSdk> targetSdkChoices() {
        synchronized (targetSdkLock) {
            return targetSdkChoices;
        }
    }

    /** Reads the active Cubism model's target SDK version and updates the ACP control when it changed. */
    public void syncTargetSdkFromEditor() {
        if (closed.get()) return;
        final CubismModelAccess modelAccess = context.cubism().model();
        if (modelAccess == null || !modelAccess.isAvailable()) {
            clearSupportedTargetSdkChoicesCache();
            publishTargetSdkState(false, null, DEFAULT_TARGET_SDK_CHOICES, false);
            return;
        }
        try {
            final CubismModel active = modelAccess.active();
            final AcpTargetSdk current = active.targetVersion()
                    .map(AcpTargetSdk::fromModelTargetVersion)
                    .orElse(AcpTargetSdk.AUTO);
            final List<AcpTargetSdk> choices = resolveSupportedTargetSdkChoices(modelAccess, active);
            publishTargetSdkState(true, current, choices, false);
        } catch (IllegalStateException noActiveModel) {
            publishTargetSdkState(false, null, DEFAULT_TARGET_SDK_CHOICES, false);
        } catch (UnsupportedOperationException | CubismPermissionException unavailable) {
            clearSupportedTargetSdkChoicesCache();
            if (!targetSdkHostUnsupportedLogged) {
                targetSdkHostUnsupportedLogged = true;
                context.logger()
                        .warn("Turboism ACP target SDK sync is unavailable on this Cubism host: "
                                + unavailable.getClass().getSimpleName()
                                + " ("
                                + unavailable.getMessage()
                                + ")");
            }
            publishTargetSdkState(false, null, DEFAULT_TARGET_SDK_CHOICES, false);
        } catch (RuntimeException transientFailure) {
            // Keep the last confirmed state during transient host transitions; the next event or focus hook retries.
        }
    }

    /**
     * Handles set target sdk.
     *
     * @param sdk the sdk
     */
    public void setTargetSdk(final AcpTargetSdk sdk) {
        final AcpTargetSdk next = Objects.requireNonNull(sdk, "sdk");
        final CubismModelAccess modelAccess = context.cubism().model();
        if (modelAccess != null && modelAccess.isAvailable()) {
            final java.util.Optional<ModelTargetVersion> hostVersion = next.toModelTargetVersion();
            if (hostVersion.isPresent()) {
                try {
                    final CubismModel active = modelAccess.active();
                    active.setTargetVersion(hostVersion.orElseThrow());
                    final List<AcpTargetSdk> choices = resolveSupportedTargetSdkChoices(modelAccess, active);
                    settings.writeTargetSdk(next);
                    publishTargetSdkState(true, next, choices, true);
                    return;
                } catch (IllegalStateException noActiveModel) {
                    settings.writeTargetSdk(next);
                    publishTargetSdkState(false, null, DEFAULT_TARGET_SDK_CHOICES, true);
                    return;
                } catch (IllegalArgumentException | UnsupportedOperationException | CubismPermissionException failure) {
                    context.logger()
                            .warn("Turboism ACP could not apply target SDK to Cubism Editor: "
                                    + failure.getClass().getSimpleName()
                                    + " ("
                                    + failure.getMessage()
                                    + ")");
                    syncTargetSdkFromEditor();
                    final AcpTargetSdk confirmed = targetSdk();
                    final List<AcpTargetSdk> confirmedChoices = targetSdkChoices();
                    ui(() -> view.showTargetSdk(confirmed, confirmedChoices));
                    return;
                }
            }
            if (isTargetSdkEditorBound()) {
                syncTargetSdkFromEditor();
                final AcpTargetSdk confirmed = targetSdk();
                final List<AcpTargetSdk> confirmedChoices = targetSdkChoices();
                ui(() -> view.showTargetSdk(confirmed, confirmedChoices));
                return;
            }
        } else {
            clearSupportedTargetSdkChoicesCache();
        }
        settings.writeTargetSdk(next);
        publishTargetSdkState(false, null, DEFAULT_TARGET_SDK_CHOICES, true);
    }

    private boolean isTargetSdkEditorBound() {
        synchronized (targetSdkLock) {
            return targetSdkEditorBound;
        }
    }

    private List<AcpTargetSdk> resolveSupportedTargetSdkChoices(
            final CubismModelAccess modelAccess, final CubismModel active) {
        synchronized (targetSdkLock) {
            if (cachedSupportedTargetSdkModelAccess == modelAccess && cachedSupportedTargetSdkChoices != null) {
                return cachedSupportedTargetSdkChoices;
            }
        }
        final List<AcpTargetSdk> mapped = AcpTargetSdk.fromSupportedVersions(active.supportedTargetVersions());
        final List<AcpTargetSdk> resolved = mapped.isEmpty() ? DEFAULT_TARGET_SDK_CHOICES : mapped;
        synchronized (targetSdkLock) {
            if (!closed.get()) {
                cachedSupportedTargetSdkModelAccess = modelAccess;
                cachedSupportedTargetSdkChoices = resolved;
            }
        }
        return resolved;
    }

    private void clearSupportedTargetSdkChoicesCache() {
        synchronized (targetSdkLock) {
            cachedSupportedTargetSdkModelAccess = null;
            cachedSupportedTargetSdkChoices = null;
        }
    }

    private void publishTargetSdkState(
            final boolean editorBound,
            final AcpTargetSdk observedEditorSdk,
            final List<AcpTargetSdk> availableChoices,
            final boolean forceViewUpdate) {
        final AcpTargetSdk effective;
        final List<AcpTargetSdk> choices =
                availableChoices == null || availableChoices.isEmpty() ? DEFAULT_TARGET_SDK_CHOICES : availableChoices;
        final boolean shouldNotify;
        synchronized (targetSdkLock) {
            targetSdkEditorBound = editorBound;
            editorTargetSdk = editorBound ? observedEditorSdk : null;
            targetSdkChoices = choices;
            effective = editorBound
                    ? (observedEditorSdk != null ? observedEditorSdk : AcpTargetSdk.AUTO)
                    : settings.targetSdk();
            shouldNotify = forceViewUpdate
                    || lastPublishedTargetSdk != effective
                    || !Objects.equals(lastPublishedTargetSdkChoices, choices);
            if (shouldNotify) {
                lastPublishedTargetSdk = effective;
                lastPublishedTargetSdkChoices = choices;
            }
        }
        if (shouldNotify) {
            ui(() -> view.showTargetSdk(effective, choices));
        }
    }

    /** Handles cancel. */
    public void cancel() {
        submit(this::cancelNow);
    }

    void disconnect() {
        submit(() -> {
            disconnectNow();
            ui(view::showDisconnected);
        });
    }

    private boolean saveSettingsNow(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        try {
            if (settings.writeUserSettings(agentId, customCommand, initialPrompt, proxyAddress)) return true;
            context.logger().warn("Turboism ACP settings could not be persisted");
            ui(() -> view.showFailure("status.settings-save-failed"));
        } catch (IllegalArgumentException failure) {
            context.logger().warn("Turboism ACP settings were invalid");
            ui(() -> view.showFailure("status.settings-invalid"));
        }
        return false;
    }

    /** Builds the launch spec for the currently selected agent. */
    private AgentLaunchSpec resolveLaunchSpec() {
        final String agentId = settings.agentId();
        final Map<String, String> proxyEnvironment =
                SystemProxyEnvironment.environmentForConfiguredProxy(settings.proxyAddress());
        final java.util.ArrayList<String> argv = new java.util.ArrayList<>();
        if (AgentCatalog.CUSTOM_AGENT_ID.equals(agentId)) {
            final String command = settings.customCommand();
            if (command == null || command.isBlank()) {
                throw new IllegalStateException("status.agent-custom-missing");
            }
            final List<String> parsed = AcpPluginSettings.splitCommand(command);
            argv.add(AgentLocator.resolve(parsed.get(0)).toString());
            argv.addAll(parsed.subList(1, parsed.size()));
        } else {
            final AgentProfile profile =
                    AgentCatalog.profile(agentId).orElseThrow(() -> new IllegalStateException("status.agent-unknown"));
            final java.nio.file.Path executable = AgentAvailability.locate(profile)
                    .orElseThrow(() -> new IllegalStateException("status.agent-not-found-generic"));
            final AgentProtocol protocol = AgentProtocol.forExecutable(profile, executable);
            argv.add(executable.toString());
            if (protocol == AgentProtocol.ACP) argv.addAll(profile.argumentsFor(executable));
            return new AgentLaunchSpec(List.copyOf(argv), context.paths().stateDir(), proxyEnvironment, protocol);
        }
        return new AgentLaunchSpec(List.copyOf(argv), context.paths().stateDir(), proxyEnvironment, AgentProtocol.ACP);
    }

    private void connectNow() {
        if (prompting) return;
        context.logger().info("ACP connection: starting");
        disconnectNow();
        try {
            final McpConnectionService mcpConnections =
                    context.services().find(McpConnectionService.class).orElseGet(McpConnectionService::unavailable);
            ensureMcpSubscription(mcpConnections);
            final McpHttpConnection connection = mcpSubscription.get() != null
                    ? lastMcpSnapshot.get().orElse(null)
                    : mcpConnections.current().orElse(null);
            final AgentLaunchSpec spec;
            try {
                spec = resolveLaunchSpec();
            } catch (IllegalArgumentException | IllegalStateException failure) {
                final String failureKey =
                        failure.getMessage() != null && failure.getMessage().startsWith("status.")
                                ? failure.getMessage()
                                : "status.agent-not-found-generic";
                context.logger()
                        .warn("ACP connection: failed to resolve agent executable for '" + settings.agentId() + "': "
                                + failureKey + " (" + failure.getMessage() + ")");
                ui(() -> view.showFailure(failureKey));
                return;
            }
            if (AgentCatalog.CUSTOM_AGENT_ID.equals(settings.agentId())) {
                final String customCommand = settings.customCommand();
                if (customCommand == null || customCommand.isBlank()) {
                    ui(() -> view.showFailure("status.agent-custom-missing"));
                    return;
                }
                if (!settings.isCustomCommandApproved(customCommand)) {
                    if (!view.confirmCustomCommand(customCommand)) {
                        context.logger()
                                .warn(
                                        "ACP connection: blocked unapproved custom agent command pending user confirmation");
                        ui(() -> view.showFailure("status.agent-custom-unconfirmed"));
                        return;
                    }
                    settings.approveCustomCommand(customCommand);
                }
            }
            launchSpec = spec;
            activeHarnessId = settings.agentId();
            final String nextAgent = conversationLabel(activeHarnessId, spec);
            final String previousAgent = history == null ? null : boundAgentLabel;
            if (history == null) loadHistory();
            pendingSwitchFrom = previousAgent == null || previousAgent.equals(nextAgent) ? null : previousAgent;
            if (history != null) {
                history.useAgent(LocalSessionIndex.identity(activeHarnessId, spec), nextAgent);
                try {
                    history.importIndex(sessionIndex().sessions(), settings.sessionId());
                } catch (IOException | RuntimeException failure) {
                    historyFailure(failure);
                }
            }
            context.logger().info("ACP connection: starting agent process");
            final AcpClient connected = startClient(spec);
            context.logger().info("ACP connection: ACP initialized");
            if (closed.get()) {
                connected.close();
                return;
            }
            client.set(connected);
            if (closed.get()) {
                client.compareAndSet(connected, null);
                connected.close();
                return;
            }
            mcpConnection = connection;
            establishSession(connected, connection);
        } catch (IOException failure) {
            connectionFailed(failure, "status.executable-start-failed");
        } catch (AcpException failure) {
            if (failure.authRequired()) {
                authRequired(client.get());
            } else {
                connectionFailed(failure, diagnosticKey(failure));
            }
        } catch (RuntimeException failure) {
            connectionFailed(failure, "status.connection-failed");
        }
    }

    /**
     * Restores the durable session when the agent supports it, otherwise creates a new one.
     */
    private void establishSession(final AcpClient connected, final McpHttpConnection connection) throws AcpException {
        establishSession(
                connected,
                connection,
                history != null && history.id() != null ? history.nativeId() : settings.sessionId());
    }

    private void establishSession(
            final AcpClient connected, final McpHttpConnection connection, final String savedSessionId)
            throws AcpException {
        final AcpClient.AcpCapabilities capabilities = connected.capabilities();
        if (savedSessionId != null && !capabilities.loadSession() && !capabilities.resumeSession()) {
            saveSessionIdSafely(null);
        }
        final String restorable = savedSessionId != null && (capabilities.loadSession() || capabilities.resumeSession())
                ? savedSessionId
                : null;
        if (restorable == null) {
            context.logger().info("ACP connection: creating session");
            final AcpSession created = connected.newSession(context.paths().stateDir(), connection, REQUEST_TIMEOUT);
            activateSession(created);
            context.logger().info("ACP connection: session ready");
            showCreated(connected, created);
            refreshSessionsNow();
            return;
        }
        if (capabilities.loadSession()) {
            context.logger().info("ACP connection: loading saved session");
            final LoadTransaction load = beginLoadTransaction(connected, restorable);
            try {
                final AcpSession restored =
                        connected.loadSession(restorable, context.paths().stateDir(), connection, REQUEST_TIMEOUT);
                if (!completeLoadTransaction(
                        load,
                        restored,
                        () -> view.showConnected(
                                connected.agentInfo(),
                                restored.configOptions(),
                                restored.durableSessionsAvailable(),
                                restored.mcpAttachment()))) {
                    return;
                }
                context.logger().info("ACP connection: session ready");
                refreshSessionsNow();
                return;
            } catch (AcpException | RuntimeException loadFailure) {
                if (loadFailure instanceof AcpException acp && acp.authRequired()) {
                    discardCurrentLoadTransaction(load);
                    throw acp;
                }
                if (!discardCurrentLoadTransaction(load) || !loadGenerationCurrent(load)) return;
                context.logger().warn("Stored ACP session could not be loaded; creating a new session");
            }
        } else {
            final LoadTransaction load = beginLoadTransaction(connected, restorable);
            try {
                context.logger().info("ACP connection: resuming saved session");
                final AcpSession restored =
                        connected.resumeSession(restorable, context.paths().stateDir(), connection, REQUEST_TIMEOUT);
                if (!completeLoadTransaction(load, restored, () -> {
                    view.clearTranscript();
                    view.showConnected(
                            connected.agentInfo(),
                            restored.configOptions(),
                            restored.durableSessionsAvailable(),
                            restored.mcpAttachment());
                })) {
                    return;
                }
                context.logger().info("ACP connection: session ready");
                refreshSessionsNow();
                return;
            } catch (AcpException | RuntimeException resumeFailure) {
                if (resumeFailure instanceof AcpException acp && acp.authRequired()) {
                    discardCurrentLoadTransaction(load);
                    throw acp;
                }
                if (!discardCurrentLoadTransaction(load) || !loadGenerationCurrent(load)) return;
                context.logger().warn("Stored ACP session could not be resumed; creating a new session");
            }
        }
        saveSessionIdSafely(null);
        context.logger().info("ACP connection: creating session");
        final AcpSession created = connected.newSession(context.paths().stateDir(), connection, REQUEST_TIMEOUT);
        activateSession(created);
        context.logger().info("ACP connection: session ready");
        showCreated(connected, created);
        refreshSessionsNow();
    }

    private void authRequired(final AcpClient connected) {
        if (connected == null) {
            ui(() -> view.showFailure("status.auth-required"));
            return;
        }
        context.logger().warn("ACP agent requires authentication");
        final List<AcpAuthMethod> methods = connected.authMethods();
        if (methods.isEmpty()) {
            ui(() -> view.showFailure("status.auth-required-manual"));
            return;
        }
        ui(() -> view.showAuthRequired(methods));
    }

    private void authenticateNow(final String methodId) {
        final AcpClient active = client.get();
        if (active == null) {
            ui(() -> view.showFailure("status.not-connected"));
            return;
        }
        final AcpAuthMethod method = active.authMethods().stream()
                .filter(candidate -> candidate.id().equals(methodId))
                .findFirst()
                .orElse(null);
        if (method == null) {
            ui(() -> view.showSessionFailure("status.auth-failed"));
            return;
        }
        if (method.kind() == AcpAuthMethod.Kind.TERMINAL) {
            final AgentLaunchSpec spec = launchSpec;
            if (spec == null) {
                ui(() -> view.showSessionFailure("status.auth-failed"));
                return;
            }
            // ACP: the terminal command is the configured agent invocation plus the method args.
            final ArrayList<String> terminalCommand = new ArrayList<>(spec.command());
            terminalCommand.addAll(method.args());
            final LinkedHashMap<String, String> environment = new LinkedHashMap<>(spec.environment());
            environment.putAll(method.env());
            openTerminalAuth(terminalCommand.get(0), terminalCommand.subList(1, terminalCommand.size()), environment);
            return;
        }
        try {
            active.authenticate(methodId, REQUEST_TIMEOUT);
            final McpHttpConnection connection = mcpConnection;
            establishSession(active, connection);
        } catch (AcpException failure) {
            if (failure.authRequired()) {
                authRequired(active);
            } else {
                context.logger().error("ACP authentication failed", failure);
                ui(() -> view.showSessionFailure("status.auth-failed"));
            }
        } catch (RuntimeException failure) {
            context.logger().error("ACP authentication failed", failure);
            ui(() -> view.showSessionFailure("status.auth-failed"));
        }
    }

    private void logoutNow() {
        final AcpClient active = client.get();
        if (active == null || !active.capabilities().authLogout()) {
            ui(() -> view.showSessionFailure("status.auth-logout-unsupported"));
            return;
        }
        try {
            active.logout(REQUEST_TIMEOUT);
            saveSessionIdSafely(null);
            disconnectNow();
            ui(view::showDisconnected);
        } catch (AcpException failure) {
            context.logger().error("ACP logout failed", failure);
            ui(() -> view.showSessionFailure("status.auth-failed"));
        }
    }

    private void openTerminalAuth(
            final String executable, final List<String> arguments, final Map<String, String> environment) {
        final ArrayList<String> terminalCommand = new ArrayList<>(List.of(executable));
        terminalCommand.addAll(arguments);
        final Map<String, String> mergedEnvironment = new java.util.LinkedHashMap<>(
                SystemProxyEnvironment.environmentForConfiguredProxy(settings.proxyAddress()));
        if (environment != null) mergedEnvironment.putAll(environment);
        try {
            AgentTerminalLauncher.open(
                    List.copyOf(terminalCommand),
                    mergedEnvironment,
                    context.paths().stateDir());
            ui(() -> view.showSessionFailure("status.auth-terminal-opened"));
        } catch (IOException | RuntimeException failure) {
            context.logger().error("Turboism ACP could not open an agent login terminal", failure);
            ui(() -> view.showSessionFailure("status.auth-terminal-failed"));
        }
    }

    private AcpClient startClient(final AgentLaunchSpec configuration) throws IOException, AcpException {
        final AtomicBoolean abandoned = new AtomicBoolean();
        final java.util.concurrent.FutureTask<AcpClient> launch = new java.util.concurrent.FutureTask<>(() -> {
            final AcpClient started = clientStarter.start(configuration, this);
            if (abandoned.get() || closed.get()) {
                started.close();
                throw new AcpException("ACP startup was cancelled");
            }
            return started;
        });
        final Thread thread = new Thread(launch, "turboism-acp-agent-start");
        thread.setDaemon(true);
        thread.start();
        try {
            return launch.get(clientStartTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException failure) {
            abandoned.set(true);
            launch.cancel(true);
            throw new AcpException("timed out starting the ACP agent", failure);
        } catch (InterruptedException failure) {
            abandoned.set(true);
            launch.cancel(true);
            Thread.currentThread().interrupt();
            throw new AcpException("interrupted while starting the ACP agent", failure);
        } catch (java.util.concurrent.ExecutionException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof AcpException acp) throw acp;
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AcpException("ACP agent startup failed", cause);
        }
    }

    private void connectionFailed(final Throwable failure, final String localizationKey) {
        disconnectNow();
        context.logger().error("Turboism ACP could not connect", failure);
        ui(() -> view.showFailure(localizationKey));
    }

    /** Handles open history. */
    public void openHistory() {
        submit(this::loadHistory);
    }

    private void loadHistory() {
        if (history != null) return;
        try {
            history = new ConversationHistory(context.paths().stateDir(), this::historyFailure);
            if (!history.sessions().isEmpty()) showLocalConversation(false);
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
        }
    }

    private void historyFailure(Exception failure) {
        context.logger().error("ACP could not read or save conversation history", failure);
        ui(() -> view.showSessionFailure(HISTORY_FAILURE));
    }

    private void showLocalConversation(boolean animate) {
        final var rows = history.messages();
        final var sessions = history.sessions();
        final var selected = history.id();
        clearActiveCheckpoints();
        ui(() -> {
            view.clearTranscript();
            view.showHistory(rows, null);
            view.showSessions(sessions, selected, true);
            if (animate) view.animateSessionSwitch();
        });
    }

    private void showCreated(AcpClient connected, AcpSession created) {
        final var rows = bindHistory(created, false, List.of());
        final String label = history == null ? null : history.agent();
        clearActiveCheckpoints();
        ui(() -> {
            if (label != null) view.clearTranscript();
            view.showConnected(
                    connected.agentInfo(),
                    created.configOptions(),
                    created.durableSessionsAvailable(),
                    created.mcpAttachment());
            if (label != null) view.showHistory(rows, label);
        });
    }

    private List<ConversationHistory.Message> bindHistory(
            AcpSession current, boolean restored, List<ReplayEvent> replay) {
        if (history == null) return List.of();
        try {
            history.bind(current, restored, modelName());
            if (restored && history.messages().isEmpty() && !replay.isEmpty()) {
                final var imported = new HistoryTurn(history.agent());
                for (var event : replay) imported.accept(event);
                history.append(imported.finish(), true);
            }
            final String switchedFrom = pendingSwitchFrom;
            pendingSwitchFrom = null;
            if (switchedFrom != null) {
                try {
                    history.recordSwitch(switchedFrom, history.agent());
                } catch (IOException | RuntimeException failure) {
                    // The marker is cosmetic: a failed write must not detach the conversation.
                    historyFailure(failure);
                }
            }
            boundAgentLabel = history.agent();
            return history.messages();
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
            history = null;
            return List.of();
        }
    }

    private void openConversation(String id, boolean reload) {
        final String previous = history.id();
        if (!reload && Objects.equals(previous, id) && id != null) return;
        clearActiveCheckpoints();
        final AcpClient active = client.get();
        final AcpSession before = session;
        boolean previewing = false;
        try {
            history.select(id);
            if (active == null) {
                history.rememberSelection();
                showLocalConversation(true);
                return;
            }
            previewing = !reload
                    && id != null
                    && before != null
                    && !history.messages().isEmpty();
            if (previewing) {
                final String agent = history.agent();
                ui(() -> view.showConnecting(agent));
                showLocalConversation(false);
            }
            establishSession(active, mcpConnection, history.nativeId());
            if (!reload) ui(view::animateSessionSwitch);
        } catch (IOException | AcpException | RuntimeException failure) {
            context.logger().error("ACP conversation switch failed", failure);
            try {
                if (history != null && Objects.equals(before, session)) {
                    history.select(previous);
                    if (previewing) {
                        ui(() -> view.showConnected(
                                active.agentInfo(),
                                before.configOptions(),
                                before.durableSessionsAvailable(),
                                before.mcpAttachment()));
                        showLocalConversation(false);
                    }
                }
            } catch (IOException | RuntimeException restoreFailure) {
                history = null;
                historyFailure(restoreFailure);
            }
            ui(() -> view.showSessionFailure("status.session-load-failed"));
            refreshSessionsNow();
        }
    }

    /** A turn buffers stream fragments so disk writes never block the ACP reader. */
    private static final class HistoryTurn {
        private final String agent;
        private final String namespace = java.util.UUID.randomUUID().toString();
        private final List<ConversationHistory.Message> rows = new ArrayList<>();
        private final StringBuilder reply = new StringBuilder();
        private int checkpointSteps;
        private String checkpointLabels = "";

        HistoryTurn(String agent) {
            this.agent = agent;
        }

        void recordCheckpoint(final int steps, final String labels) {
            if (steps <= 0) return;
            checkpointSteps = steps;
            checkpointLabels = Objects.requireNonNullElse(labels, "");
        }

        void accept(ReplayEvent event) {
            if (event instanceof AgentTextEvent output) {
                reply.append(output.text());
                return;
            }
            if (event instanceof AgentThoughtEvent
                    || event instanceof ToolInputEvent
                    || event instanceof PlanEvent
                    || event instanceof UsageEvent) return;
            flushReply();
            if (event instanceof UserTextEvent user) {
                rows.add(ConversationHistory.Message.text(
                        ConversationHistory.USER, agent, stripPromptPrefix(user.text())));
            } else if (event instanceof ToolCallEvent tool) {
                rows.add(new ConversationHistory.Message(
                        ConversationHistory.TOOL,
                        agent,
                        java.time.Instant.now().toString(),
                        tool.title(),
                        namespace + tool.toolCallId(),
                        tool.kind(),
                        tool.status()));
            } else if (event instanceof ToolCallUpdateEvent result) {
                rows.add(new ConversationHistory.Message(
                        ConversationHistory.UPDATE,
                        agent,
                        java.time.Instant.now().toString(),
                        result.content(),
                        namespace + result.toolCallId(),
                        "",
                        result.status()));
            } else if (event instanceof ImageEvent image) {
                final String name = image.image().name();
                final String key = AcpToolImageLabel.toolId(name);
                rows.add(new ConversationHistory.Message(
                        ConversationHistory.ATTACHMENT,
                        agent,
                        java.time.Instant.now().toString(),
                        name,
                        key.isEmpty() ? "" : namespace + key,
                        "",
                        ""));
            } else if (event instanceof UserImageEvent image) {
                final String previous =
                        rows.isEmpty() ? "" : rows.get(rows.size() - 1).role();
                final boolean grouped = ConversationHistory.USER.equals(previous)
                        || ConversationHistory.ATTACHMENT.equals(previous)
                        || ConversationHistory.USER_ATTACHMENT.equals(previous);
                rows.add(ConversationHistory.Message.text(
                        grouped ? ConversationHistory.ATTACHMENT : ConversationHistory.USER_ATTACHMENT,
                        agent,
                        image.image().name()));
            }
        }

        private void flushReply() {
            if (reply.isEmpty()) return;
            rows.add(ConversationHistory.Message.text(ConversationHistory.ASSISTANT, agent, reply.toString()));
            reply.setLength(0);
        }

        List<ConversationHistory.Message> finish() {
            flushReply();
            if (checkpointSteps > 0) {
                boolean attached = false;
                for (int index = rows.size() - 1; index >= 0; index--) {
                    final ConversationHistory.Message row = rows.get(index);
                    if (ConversationHistory.ASSISTANT.equals(row.role())) {
                        rows.set(index, row.withCheckpointSummary(checkpointSteps, checkpointLabels));
                        attached = true;
                        break;
                    }
                }
                if (!attached) {
                    rows.add(ConversationHistory.Message.checkpoint(agent, checkpointSteps, checkpointLabels));
                }
            }
            return rows;
        }
    }

    private void finishRecording(boolean complete) {
        final HistoryTurn turn;
        synchronized (stateLock) {
            turn = recording;
            recording = null;
        }
        if (history == null || turn == null) return;
        try {
            history.append(turn.finish(), complete);
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
        }
    }

    private void newSessionNow() {
        try {
            final AcpClient active = client.get();
            final McpHttpConnection connection = mcpConnection;
            if (active == null || prompting) return;
            ui(() -> view.showSessionCreating(true));
            if (history != null) {
                openConversation(null, false);
                return;
            }
            try {
                activateSession(active.newSession(context.paths().stateDir(), connection, REQUEST_TIMEOUT));
                final AcpSession created = session;
                clearActiveCheckpoints();
                ui(() -> {
                    view.clearTranscript();
                    view.showConfigOptions(created.configOptions());
                    view.showSessions(
                            List.of(new AcpSessionSummary(
                                    created.sessionId(), java.time.Instant.now().toString())),
                            created.sessionId(),
                            created.durableSessionsAvailable());
                });
                refreshSessionsNow();
            } catch (AcpException failure) {
                if (failure.authRequired()) {
                    authRequired(active);
                    return;
                }
                context.logger().error("ACP session creation failed", failure);
                ui(() -> view.showSessionFailure("status.session-new-failed"));
            }
        } finally {
            ui(() -> view.showSessionCreating(false));
        }
    }

    private void selectSessionNow(final String sessionId) {
        selectSessionNow(sessionId, false);
    }

    private void selectSessionNow(final String sessionId, final boolean reload) {
        if (prompting) return;
        if (history != null) {
            if (!reload && !history.contains(sessionId)) {
                ui(() -> view.showSessionFailure("status.session-load-failed"));
                return;
            }
            openConversation(reload ? history.id() : sessionId, reload);
            return;
        }
        final AcpClient active = client.get();
        final McpHttpConnection connection = mcpConnection;
        final AcpSession current = session;
        if (active == null
                || current == null
                || prompting
                || (!reload && current.sessionId().equals(sessionId))) {
            return;
        }
        if (launchSpec != null) {
            try {
                if (!reload
                        && sessionIndex().sessions().stream()
                                .noneMatch(owned -> owned.sessionId().equals(sessionId))) {
                    ui(() -> view.showSessionFailure("status.session-load-failed"));
                    return;
                }
            } catch (IOException failure) {
                context.logger().error("Could not read local session ownership", failure);
                ui(() -> view.showSessionFailure("status.session-load-failed"));
                return;
            }
        }
        if (current.capabilities().loadSession()) {
            final LoadTransaction load = beginLoadTransaction(active, sessionId);
            try {
                final AcpSession loaded =
                        active.loadSession(sessionId, context.paths().stateDir(), connection, REQUEST_TIMEOUT);
                if (!completeLoadTransaction(load, loaded, () -> {
                    if (!reload || load.hasTranscript()) view.clearTranscript();
                    view.showConfigOptions(loaded.configOptions());
                })) {
                    return;
                }
                refreshSessionsNow();
            } catch (AcpException | RuntimeException failure) {
                if (!discardCurrentLoadTransaction(load)) return;
                context.logger().error("ACP session selection failed", failure);
                ui(() -> view.showSessionFailure("status.session-load-failed"));
            }
            return;
        }
        if (!current.capabilities().resumeSession()) return;
        final LoadTransaction load = beginLoadTransaction(active, sessionId);
        try {
            final AcpSession restored =
                    active.resumeSession(sessionId, context.paths().stateDir(), connection, REQUEST_TIMEOUT);
            if (!completeLoadTransaction(load, restored, () -> {
                if (!reload || load.hasTranscript()) view.clearTranscript();
                view.showConfigOptions(restored.configOptions());
            })) {
                return;
            }
            refreshSessionsNow();
        } catch (AcpException | RuntimeException failure) {
            if (!discardCurrentLoadTransaction(load)) return;
            context.logger().error("ACP session resume failed", failure);
            ui(() -> view.showSessionFailure("status.session-load-failed"));
        }
    }

    private void deleteSessionNow(final String sessionId) {
        if (prompting || sessionId == null || sessionId.isBlank()) return;
        if (history != null) {
            if (!history.contains(sessionId)) return;
            final boolean wasActive = sessionId.equals(history.id());
            final String remoteId = history.nativeId(sessionId);
            deleteRemoteSession(remoteId, wasActive);
            forgetLocalIndexEntry(remoteId);
            try {
                history.delete(sessionId);
            } catch (IOException | RuntimeException failure) {
                historyFailure(failure);
                return;
            }
            if (wasActive) {
                settings.clearSessionId();
                final var remaining = history.sessions();
                if (!remaining.isEmpty()) {
                    final String nextId = remaining.get(0).sessionId();
                    ui(() -> view.showSessions(remaining, nextId, true));
                    openConversation(nextId, false);
                    return;
                }
                session = null;
                clearActiveCheckpoints();
                ui(() -> {
                    view.clearTranscript();
                    view.showSessions(remaining, null, true);
                });
                return;
            }
            refreshSessionsNow();
            return;
        }
        final AcpSession current = session;
        final boolean wasActive = current != null && sessionId.equals(current.sessionId());
        deleteRemoteSession(sessionId, wasActive);
        forgetLocalIndexEntry(sessionId);
        if (wasActive) {
            settings.clearSessionId();
            session = null;
            if (client.get() != null) {
                newSessionNow();
            } else {
                clearActiveCheckpoints();
                ui(view::clearTranscript);
            }
            return;
        }
        refreshSessionsNow();
    }

    private void deleteRemoteSession(final String remoteId, final boolean isActiveSession) {
        if (remoteId == null || remoteId.isBlank()) return;
        final AcpClient active = client.get();
        if (active == null) return;
        try {
            if (active.capabilities().deleteSession()) {
                active.deleteSession(remoteId, REQUEST_TIMEOUT);
                return;
            }
            if (isActiveSession && active.capabilities().closeSession()) {
                active.closeSession(remoteId, REQUEST_TIMEOUT);
            }
            if (isAntigravity(active) && launchSpec != null) {
                deleteAntigravityConversation(launchSpec, remoteId);
            }
        } catch (AcpException | IOException | RuntimeException failure) {
            context.logger().warn("ACP remote session deletion failed for '" + remoteId + "': " + failure.getMessage());
        }
    }

    private boolean isAntigravity(final AcpClient active) {
        return ANTIGRAVITY_HARNESS_ID.equals(activeHarnessId)
                || ANTIGRAVITY_AGENT_NAME.equalsIgnoreCase(active.agentInfo().name());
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
        if (spec == null || conversationId == null || !conversationId.matches(SAFE_SESSION_TOKEN)) return false;
        final List<String> argv = List.of(spec.executable(), "conversations", "clean", "--yes", conversationId);
        final AgentLaunchSpec cleanSpec = new AgentLaunchSpec(argv, spec.workingDirectory(), spec.environment());
        try (AcpProcessTransport process = AcpProcessTransport.start(cleanSpec)) {
            final int exitCode =
                    process.awaitExit(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(CLI_DELETE_TIMEOUT_MILLIS));
            return exitCode == 0;
        } catch (java.util.concurrent.TimeoutException failure) {
            throw new IOException("Timed out while deleting Antigravity conversation", failure);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while deleting Antigravity conversation", failure);
        }
    }

    private void forgetLocalIndexEntry(final String remoteId) {
        if (remoteId == null || remoteId.isBlank() || launchSpec == null) return;
        try {
            sessionIndex().forget(remoteId);
        } catch (IOException | RuntimeException failure) {
            context.logger().warn("Could not remove deleted session from local index: " + failure.getMessage());
        }
    }

    private void renameSessionNow(final String sessionId, final String title) {
        if (prompting || sessionId == null || sessionId.isBlank()) return;
        final String normalized = ConversationHistory.normalizeTitle(title);
        if (normalized.isEmpty()) return;
        if (history != null) {
            if (!history.contains(sessionId)) return;
            try {
                history.rename(sessionId, normalized);
            } catch (IOException | RuntimeException failure) {
                historyFailure(failure);
                return;
            }
            final String remoteId = history.nativeId(sessionId);
            if (remoteId != null && !remoteId.isBlank() && launchSpec != null) {
                try {
                    sessionIndex().rename(remoteId, normalized);
                } catch (IOException | RuntimeException failure) {
                    context.logger().warn("Could not rename local index entry: " + failure.getMessage());
                }
            }
            refreshSessionsNow();
            return;
        }
        if (launchSpec == null) return;
        try {
            if (sessionIndex().rename(sessionId, normalized)) {
                refreshSessionsNow();
            }
        } catch (IOException | RuntimeException failure) {
            context.logger().error("Could not rename session in local index", failure);
            ui(() -> view.showSessionFailure("status.history-failed"));
        }
    }

    private void setSessionPinnedNow(final String sessionId, final boolean pinned) {
        if (prompting || sessionId == null || sessionId.isBlank()) return;
        if (history != null) {
            if (!history.contains(sessionId)) return;
            try {
                history.setPinned(sessionId, pinned);
            } catch (IOException | RuntimeException failure) {
                historyFailure(failure);
                return;
            }
            final String remoteId = history.nativeId(sessionId);
            if (remoteId != null && !remoteId.isBlank() && launchSpec != null) {
                try {
                    sessionIndex().setPinned(remoteId, pinned);
                } catch (IOException | RuntimeException failure) {
                    context.logger().warn("Could not update pinned flag in local index: " + failure.getMessage());
                }
            }
            refreshSessionsNow();
            return;
        }
        if (launchSpec == null) return;
        try {
            if (sessionIndex().setPinned(sessionId, pinned)) {
                refreshSessionsNow();
            }
        } catch (IOException | RuntimeException failure) {
            context.logger().error("Could not update pinned session in local index", failure);
            ui(() -> view.showSessionFailure("status.history-failed"));
        }
    }

    private void exportSessionMarkdownNow(
            final String sessionId, final java.util.function.Consumer<AcpMarkdownExporter.ExportedMarkdown> onReady) {
        if (history == null) {
            ui(() -> onReady.accept(null));
            return;
        }
        final String targetId = sessionId == null || sessionId.isBlank() ? history.id() : sessionId;
        if (targetId == null || targetId.isBlank() || !history.contains(targetId)) {
            ui(() -> onReady.accept(null));
            return;
        }
        try {
            final List<ConversationHistory.Message> rows = history.messages(targetId);
            if (rows.isEmpty()) {
                ui(() -> onReady.accept(null));
                return;
            }
            final AcpSessionSummary summary = history.summary(targetId);
            final List<AcpMarkdownExporter.Entry> entries = rows.stream()
                    .map(row -> new AcpMarkdownExporter.Entry(
                            row.role(),
                            row.agent(),
                            row.time(),
                            row.text(),
                            row.call(),
                            row.kind(),
                            row.status(),
                            row.checkpointSteps(),
                            row.checkpointLabels()))
                    .toList();
            final AcpMarkdownExporter.ExportedMarkdown exported = AcpMarkdownExporter.export(summary, entries);
            ui(() -> onReady.accept(exported));
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
            ui(() -> onReady.accept(null));
        }
    }

    private void refreshSessionsNow() {
        if (history != null && !prompting) {
            final var sessions = history.sessions();
            final var selected = history.id();
            ui(() -> view.showSessions(sessions, selected, true));
            return;
        }
        final AcpClient active = client.get();
        final AcpSession current = session;
        if (active == null || current == null || prompting) return;
        try {
            final List<AcpSessionSummary> owned = current.durableSessionsAvailable()
                    ? sessionIndex().sessions()
                    : List.of(new AcpSessionSummary(current.sessionId(), ""));
            final Map<String, AcpSessionSummary> remote = new LinkedHashMap<>();
            if (current.capabilities().listSessions()) {
                for (var summary : active.listSessions(REQUEST_TIMEOUT)) remote.put(summary.sessionId(), summary);
            }
            final List<AcpSessionSummary> visible = owned.stream()
                    .map(summary -> {
                        final AcpSessionSummary fromRemote = remote.get(summary.sessionId());
                        if (fromRemote == null) return summary;
                        return new AcpSessionSummary(
                                fromRemote.sessionId(),
                                fromRemote.title().isBlank() ? summary.title() : fromRemote.title(),
                                fromRemote.updatedAt().isBlank() ? summary.updatedAt() : fromRemote.updatedAt(),
                                fromRemote.model().isBlank() ? summary.model() : fromRemote.model(),
                                summary.pinned());
                    })
                    .toList();
            ui(() -> view.showSessions(visible, current.sessionId(), current.durableSessionsAvailable()));
        } catch (AcpException | IOException failure) {
            context.logger().error("ACP local session list failed", failure);
            ui(() -> view.showSessionFailure("status.session-list-failed"));
        }
    }

    private LocalSessionIndex sessionIndex() {
        final AgentLaunchSpec spec = launchSpec;
        if (spec == null) throw new IllegalStateException("No harness connection");
        return new LocalSessionIndex(
                context.paths().stateDir(), activeHarnessId != null ? activeHarnessId : settings.agentId(), spec);
    }

    private void rememberSession(final String id, final String title) {
        if (launchSpec == null) return;
        try {
            final var index = sessionIndex();
            final var storedTitle = index.sessions().stream()
                    .filter(entry -> entry.sessionId().equals(id))
                    .map(AcpSessionSummary::title)
                    .findFirst();
            if (storedTitle.isPresent() && title.isBlank()) return;
            index.remember(id, storedTitle.orElse("").isBlank() ? title : "");
        } catch (IOException | RuntimeException failure) {
            context.logger().error("Could not save local session index", failure);
        }
    }

    private void activateSession(final AcpSession created) {
        sessionApprovedTools.clear();
        clearActiveCheckpoints();
        initialPromptPending = true;
        promptedTargetSdk = null;
        if (history == null && created.durableSessionsAvailable()) rememberSession(created.sessionId(), "");
        synchronized (stateLock) {
            session = created;
            sessionGeneration = generationCounter;
            activeConfigUpdate = null;
        }
        publishCommands(client.get(), created.sessionId());
        if (created.durableSessionsAvailable()) {
            saveSessionIdSafely(created.sessionId());
        } else {
            saveSessionIdSafely(null);
        }
    }

    private void saveSessionIdSafely(final String sessionId) {
        if (sessionId == null) settings.clearSessionId();
        else settings.writeSessionId(sessionId);
    }

    private LoadTransaction beginLoadTransaction(final AcpClient source, final String sessionId) {
        synchronized (stateLock) {
            loadTransaction = new LoadTransaction(source, sessionId, generationCounter);
            return loadTransaction;
        }
    }

    // LoadTransaction reference identity guards against completing a superseded load.
    @SuppressWarnings("ReferenceEquality")
    private boolean completeLoadTransaction(
            final LoadTransaction load, final AcpSession restored, final Runnable onComplete) {
        final List<ReplayEvent> replay;
        final AcpSession previous;
        final long generation;
        synchronized (stateLock) {
            if (!currentLoadTransactionLocked(load)) return false;
            loadTransaction = null;
            previous = session;
            session = restored;
            sessionGeneration = generationCounter;
            generation = generationCounter;
            activeConfigUpdate = null;
            replay = load.events();
        }
        sessionApprovedTools.clear();
        clearActiveCheckpoints();
        final var saved = bindHistory(restored, true, replay);
        final String label = history == null ? null : history.agent();
        if (!enqueueUi(
                () -> {
                    if (label != null) view.clearTranscript();
                    onComplete.run();
                    if (activeGeneration(load.source(), load.sessionId(), generation)) {
                        view.showCommands(
                                load.source().commands(load.sessionId()),
                                load.source().nativeCodex());
                    }
                    if (label != null) view.showHistory(saved, label);
                    for (ReplayEvent event : replay) {
                        if (label != null && !(event instanceof PlanEvent || event instanceof UsageEvent)) continue;
                        if (activeGeneration(load.source(), load.sessionId(), generation)) {
                            event.deliver(view);
                        }
                    }
                    if (label == null
                            && previous != null
                            && !previous.sessionId().equals(restored.sessionId())
                            && activeGeneration(load.source(), load.sessionId(), generation)) {
                        view.animateSessionSwitch();
                    }
                },
                false)) {
            synchronized (stateLock) {
                if (session == restored) session = previous;
            }
            return false;
        }
        initialPromptPending = false;
        promptedTargetSdk = targetSdk();
        if (history == null && restored.durableSessionsAvailable()) rememberSession(restored.sessionId(), "");
        saveSessionIdSafely(restored.durableSessionsAvailable() ? restored.sessionId() : null);
        return true;
    }

    private boolean currentLoadTransactionLocked(final LoadTransaction load) {
        return loadTransaction == load
                && client.get() == load.source()
                && !closed.get()
                && generationCounter == load.generation();
    }

    private void discardLoadTransaction(final LoadTransaction load) {
        synchronized (stateLock) {
            if (loadTransaction == load) loadTransaction = null;
        }
    }

    private boolean discardCurrentLoadTransaction(final LoadTransaction load) {
        synchronized (stateLock) {
            if (!currentLoadTransactionLocked(load)) return false;
            loadTransaction = null;
            return true;
        }
    }

    private boolean loadGenerationCurrent(final LoadTransaction load) {
        synchronized (stateLock) {
            return !closed.get() && client.get() == load.source() && generationCounter == load.generation();
        }
    }

    private void discardLoadTransaction(final AcpClient source) {
        synchronized (stateLock) {
            if (loadTransaction != null && loadTransaction.source() == source) {
                loadTransaction = null;
            }
        }
    }

    private void discardLoadTransaction() {
        synchronized (stateLock) {
            loadTransaction = null;
        }
    }

    static String promptPrefix(final String initial) {
        return promptPrefix(initial, AcpTargetSdk.AUTO);
    }

    static String promptPrefix(final String initial, final AcpTargetSdk targetSdk) {
        return TURN_CONTEXT + SESSION_GUIDANCE + "\n\n" + targetSdkGuidance(targetSdk)
                + (initial.isEmpty() ? "" : USER_INSTRUCTIONS_HEADER + initial)
                + USER_REQUEST_MARKER;
    }

    private static String targetSdkGuidance(final AcpTargetSdk targetSdk) {
        return TARGET_SDK_HEADER + " (" + targetSdk.label() + "): " + targetSdk.promptGuidance();
    }

    static String stripPromptPrefix(final String text) {
        if (text == null || (!text.startsWith(SYSTEM_BOUNDARY) && !text.startsWith(LEGACY_PROMPT_BOUNDARY))) {
            return Objects.requireNonNullElse(text, "");
        }
        final int marker = text.indexOf(USER_REQUEST_MARKER);
        return marker >= 0 ? text.substring(marker + USER_REQUEST_MARKER.length()) : text;
    }

    private void promptNow(final String text, final List<AcpAttachment> attachments) {
        final AcpClient active = client.get();
        if (active == null || prompting) return;
        if (session == null) {
            if (history != null) {
                openConversation(null, false);
            } else {
                newSessionNow();
            }
        }
        final AcpSession current = session;
        if (current == null) return;
        syncTargetSdkFromEditor();
        final AcpTargetSdk targetSdk = targetSdk();
        String prefix = TURN_CONTEXT + USER_REQUEST_MARKER;
        if (initialPromptPending) {
            prefix = promptPrefix(settings.initialPrompt().orElse("").strip(), targetSdk);
        } else if (promptedTargetSdk != targetSdk) {
            prefix = TURN_CONTEXT + targetSdkGuidance(targetSdk) + USER_REQUEST_MARKER;
        }
        String handoff = "";
        if (history != null) {
            handoff = history.handoff();
            if (!handoff.isEmpty()) {
                prefix = prefix.substring(0, prefix.length() - USER_REQUEST_MARKER.length())
                        + handoff
                        + USER_REQUEST_MARKER;
            }
        }
        final boolean command = AcpSlashCommandSupport.matches(text, active.commands(current.sessionId()));
        if (command) prefix = "";
        if (text.length() > MAX_PROMPT_CHARS - prefix.length()) {
            context.logger().warn("ACP text limit exceeded; prompt was not sent");
            ui(() -> view.showSessionFailure("status.prompt-failed"));
            return;
        }
        final long outputBefore = receivedOutput.get();
        final HistorySnapshot baseline = captureHistorySnapshotSafely();
        final CompletableFuture<String> prompt;
        if (history != null) {
            synchronized (stateLock) {
                recording = new HistoryTurn(history.agent());
            }
        }
        try {
            prompt = active.prompt(
                    current.sessionId(), prefix + text, attachments, permissionMode == PermissionMode.AUTO);
        } catch (RuntimeException failure) {
            finishRecording(false);
            context.logger().error("ACP prompt failed before dispatch", failure);
            ui(() -> view.showSessionFailure("status.prompt-failed", AcpClient.failureDetails(failure)));
            return;
        }
        if (history != null) {
            final var submitted = new ArrayList<ConversationHistory.Message>();
            if (!text.isBlank())
                submitted.add(ConversationHistory.Message.text(ConversationHistory.USER, history.agent(), text));
            for (var item : attachments) {
                final String role =
                        submitted.isEmpty() ? ConversationHistory.USER_ATTACHMENT : ConversationHistory.ATTACHMENT;
                submitted.add(ConversationHistory.Message.text(role, history.agent(), item.name()));
            }
            try {
                history.append(submitted, false);
            } catch (IOException | RuntimeException failure) {
                historyFailure(failure);
            }
            if (!handoff.isEmpty() && !command) {
                try {
                    history.markHandedOff();
                } catch (IOException | RuntimeException failure) {
                    historyFailure(failure);
                }
            }
        } else
            rememberSession(
                    current.sessionId(),
                    text.strip()
                            .replaceAll("\\s+", " ")
                            .substring(
                                    0,
                                    Math.min(
                                            80,
                                            text.strip().replaceAll("\\s+", " ").length())));
        prompting = true;
        publishTurnCheckpointStates(historyProvider(), baseline);
        ui(() -> {
            view.appendUser(text);
            for (AcpAttachment attachment : attachments) view.appendAttachment(attachment, true);
            view.showPrompting();
        });
        prompt.whenComplete((stopReason, failure) -> submit(() -> {
            if (client.get() != active) return;
            final CubismHistory cubismHistory = historyProvider();
            final HistorySnapshot after = captureHistorySnapshotSafely();
            final TurnCheckpoint checkpoint =
                    TurnCheckpoint.capture(cubismHistory, baseline, after).orElse(null);
            final List<TurnCheckpointState> evictedStates;
            if (checkpoint != null) {
                synchronized (stateLock) {
                    if (recording != null) {
                        recording.recordCheckpoint(
                                checkpoint.stepCount(), checkpoint.labelsSummary(TurnCheckpoint.MAX_SUMMARY_LABELS));
                    }
                    evictedStates =
                            checkpoint.hasStableEntryIds() ? registerActiveCheckpointLocked(checkpoint) : List.of();
                }
            } else {
                evictedStates = List.of();
            }
            finishRecording(failure == null);
            prompting = false;
            final TurnCheckpointState checkpointState =
                    checkpoint == null ? null : checkpoint.evaluate(cubismHistory, after, false);
            if (failure != null) {
                context.logger().error("ACP prompt failed", unwrap(failure));
                ui(() -> {
                    view.showSessionFailure("status.prompt-failed", AcpClient.failureDetails(unwrap(failure)));
                    if (checkpointState != null) {
                        view.showTurnCheckpoint(checkpointState);
                    }
                    if (!evictedStates.isEmpty()) {
                        view.updateTurnCheckpoints(evictedStates);
                    }
                });
                publishTurnCheckpointStates(cubismHistory, after);
                return;
            }
            if (!command) {
                initialPromptPending = false;
                promptedTargetSdk = targetSdk;
            }
            if (!command && "end_turn".equals(stopReason) && receivedOutput.get() == outputBefore) {
                context.logger().warn("ACP agent returned end_turn without text, thought, image, or tool output");
                ui(() -> {
                    view.showSessionFailure("status.prompt-empty-response");
                    if (checkpointState != null) {
                        view.showTurnCheckpoint(checkpointState);
                    }
                    if (!evictedStates.isEmpty()) {
                        view.updateTurnCheckpoints(evictedStates);
                    }
                });
            } else {
                ui(() -> {
                    view.showPromptComplete(stopReason);
                    if (checkpointState != null) {
                        view.showTurnCheckpoint(checkpointState);
                    }
                    if (!evictedStates.isEmpty()) {
                        view.updateTurnCheckpoints(evictedStates);
                    }
                });
                refreshSessionsNow();
            }
            publishTurnCheckpointStates(cubismHistory, after);
        }));
    }

    private void cancelNow() {
        final AcpClient active = client.get();
        final AcpSession current = session;
        if (active != null && current != null && prompting) {
            active.cancel(current.sessionId());
        }
    }

    // Runs asynchronously so mid-turn config changes never block cancel or prompt completion.
    @SuppressWarnings("ReferenceEquality")
    private void setConfigNow(final String id, final String value) {
        final AcpClient active = client.get();
        final AcpSession current;
        final long expectedGeneration;
        synchronized (stateLock) {
            current = session;
            expectedGeneration = sessionGeneration;
            if (active == null || current == null || loadTransaction != null || activeConfigUpdate != null) return;
        }
        ui(() -> view.showConfigUpdating(id));
        final AcpClient.PendingConfigUpdate update;
        try {
            update = active.setConfigOption(current.sessionId(), id, value);
        } catch (RuntimeException failure) {
            context.logger().error("ACP configuration update failed before dispatch", failure);
            ui(() -> view.showConfigFailure(id, current.configOptions()));
            return;
        }
        synchronized (stateLock) {
            if (client.get() != active || session == null || sessionGeneration != expectedGeneration) {
                active.abandon(update.request());
                return;
            }
            activeConfigUpdate = update.request();
        }
        update.result()
                .orTimeout(REQUEST_TIMEOUT.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)
                .whenComplete((options, failure) -> submit(() -> {
                    final AcpSession latest;
                    synchronized (stateLock) {
                        if (activeConfigUpdate == update.request()) activeConfigUpdate = null;
                        latest = session;
                        if (client.get() != active
                                || latest == null
                                || sessionGeneration != expectedGeneration
                                || !latest.sessionId().equals(current.sessionId())) {
                            return;
                        }
                        if (failure == null) {
                            session = latest.withConfigOptions(options);
                        }
                    }
                    if (failure == null) {
                        ui(() -> view.showConfigOptions(options));
                        return;
                    }
                    final Throwable cause = unwrap(failure);
                    if (cause instanceof java.util.concurrent.TimeoutException) {
                        active.abandon(update.request());
                        context.logger().error("ACP configuration update timed out", cause);
                    } else {
                        context.logger().error("ACP configuration update failed", cause);
                    }
                    ui(() -> view.showConfigFailure(id, latest.configOptions()));
                }));
    }

    @Override
    public void userText(final AcpClient source, final String sessionId, final String text) {
        sourceEvent(source, sessionId, new UserTextEvent(text));
    }

    @Override
    public void userImage(final AcpClient source, final String sessionId, final AcpAttachment image) {
        sourceEvent(source, sessionId, new UserImageEvent(image));
    }

    @Override
    public void agentImage(final AcpClient source, final String sessionId, final AcpAttachment image) {
        sourceEvent(source, sessionId, new ImageEvent(image));
    }

    @Override
    public void agentText(final AcpClient source, final String sessionId, final String text) {
        sourceEvent(source, sessionId, new AgentTextEvent(text));
    }

    @Override
    public void agentThought(final AcpClient source, final String sessionId, final String text) {
        sourceEvent(source, sessionId, new AgentThoughtEvent(text));
    }

    @Override
    public void toolCall(
            final AcpClient source,
            final String sessionId,
            final String toolCallId,
            final String title,
            final String kind,
            final String status) {
        sourceEvent(source, sessionId, new ToolCallEvent(toolCallId, title, kind, status));
    }

    @Override
    public void toolCallUpdate(
            final AcpClient source,
            final String sessionId,
            final String toolCallId,
            final String status,
            final String content) {
        sourceEvent(source, sessionId, new ToolCallUpdateEvent(toolCallId, status, content));
    }

    @Override
    public void toolInput(final AcpClient source, final String sessionId, final String toolCallId, final String input) {
        sourceEvent(source, sessionId, new ToolInputEvent(toolCallId, input));
    }

    @Override
    public void configOptions(final AcpClient source, final String sessionId, final List<AcpConfigOption> options) {
        synchronized (stateLock) {
            final AcpSession current = session;
            if (client.get() != source
                    || current == null
                    || !current.sessionId().equals(sessionId)
                    || loadTransaction != null) {
                return;
            }
            session = current.withConfigOptions(options);
        }
        ui(() -> view.showConfigOptions(options));
    }

    @Override
    public void availableCommands(final AcpClient source, final String sessionId, final List<String> commands) {
        publishCommands(source, sessionId);
    }

    private void publishCommands(final AcpClient source, final String sessionId) {
        if (source == null || !activeSession(source, sessionId)) return;
        ui(() -> {
            if (activeSession(source, sessionId)) view.showCommands(source.commands(sessionId), source.nativeCodex());
        });
    }

    @Override
    public void plan(final AcpClient source, final String sessionId, final List<AcpPlanTracker.Item> entries) {
        sourceEvent(source, sessionId, new PlanEvent(entries));
    }

    @Override
    public void usage(final AcpClient source, final String sessionId, final long outputTokens) {
        if (outputTokens > 0L) {
            sourceEvent(source, sessionId, new UsageEvent(outputTokens));
        }
    }

    @Override
    public void stderr(final AcpClient source, final String text) {
        if (client.get() == source) context.logger().warn("acp-agent: " + text);
    }

    @Override
    public void terminated(final AcpClient source, final String message) {
        discardLoadTransaction(source);
        submit(() -> {
            if (!client.compareAndSet(source, null)) return;
            finishRecording(false);
            discardLoadTransaction(source);
            sessionApprovedTools.clear();
            synchronized (stateLock) {
                session = null;
                activeConfigUpdate = null;
            }
            mcpConnection = null;
            prompting = false;
            ui(() -> view.showFailure("status.process-terminated"));
        });
    }

    @Override
    public PermissionDecision permission(
            final AcpClient source, final String sessionId, final PermissionRequest request) {
        final long generation;
        synchronized (stateLock) {
            if (loadTransaction != null || !activeSession(source, sessionId)) {
                return PermissionDecision.CANCELLED;
            }
            generation = sessionGeneration;
        }
        if (permissionMode == PermissionMode.AUTO) {
            return activeGeneration(source, sessionId, generation)
                    ? PermissionDecision.ALLOW_ALWAYS
                    : PermissionDecision.CANCELLED;
        }
        final String approvalKey = AcpPermissionFormatter.approvalKey(request);
        if (sessionApprovedTools.contains(approvalKey)) {
            return activeGeneration(source, sessionId, generation)
                    ? PermissionDecision.ALLOW_ALWAYS
                    : PermissionDecision.CANCELLED;
        }
        ui(() -> view.onPermissionWaitChanged(true));
        final PermissionDecision decision;
        try {
            decision = view.requestPermission(request);
        } finally {
            ui(() -> view.onPermissionWaitChanged(false));
        }
        if (!activeGeneration(source, sessionId, generation)) {
            return PermissionDecision.CANCELLED;
        }
        if (decision == PermissionDecision.ALLOW_ALWAYS) {
            sessionApprovedTools.add(approvalKey);
        }
        return decision;
    }

    @Override
    public AcpQuestion.Response question(
            final AcpClient source, final String sessionId, final AcpQuestion.Request request) {
        final long generation;
        synchronized (stateLock) {
            if (loadTransaction != null || !activeSession(source, sessionId)) {
                return AcpQuestion.Response.CANCELLED;
            }
            generation = sessionGeneration;
        }
        ui(() -> view.onPermissionWaitChanged(true));
        final AcpQuestion.Response response;
        try {
            response = view.requestQuestion(request);
        } finally {
            ui(() -> view.onPermissionWaitChanged(false));
        }
        if (!activeGeneration(source, sessionId, generation) || response == null) {
            return AcpQuestion.Response.CANCELLED;
        }
        return response;
    }

    private void sourceEvent(final AcpClient source, final String sessionId, final ReplayEvent event) {
        final long generation;
        synchronized (stateLock) {
            if (loadTransaction != null) {
                loadTransaction.add(source, sessionId, event);
                return;
            }
            if (!activeSession(source, sessionId)) return;
            if (recording != null && !(event instanceof UserTextEvent || event instanceof UserImageEvent))
                recording.accept(event);
            if (hasOutput(event)) receivedOutput.incrementAndGet();
            generation = sessionGeneration;
            enqueueStreamEvent(source, sessionId, generation, event);
        }
    }

    private static boolean hasOutput(final ReplayEvent event) {
        if (event instanceof AgentTextEvent text) return !text.text().isBlank();
        if (event instanceof AgentThoughtEvent thought) return !thought.text().isBlank();
        if (event instanceof PlanEvent || event instanceof UsageEvent) return false;
        return true;
    }

    private Runnable guardedDelivery(
            final AcpClient source, final String sessionId, final long generation, final ReplayEvent event) {
        return () -> {
            if (!activeGeneration(source, sessionId, generation)) return;
            event.deliver(view);
        };
    }

    private boolean activeSession(final AcpClient source, final String sessionId) {
        final AcpSession current = session;
        return client.get() == source && current != null && current.sessionId().equals(sessionId);
    }

    private boolean activeGeneration(final AcpClient source, final String sessionId, final long generation) {
        synchronized (stateLock) {
            return !closed.get()
                    && client.get() == source
                    && session != null
                    && session.sessionId().equals(sessionId)
                    && sessionGeneration == generation;
        }
    }

    private sealed interface ReplayEvent
            permits UserTextEvent,
                    UserImageEvent,
                    ImageEvent,
                    AgentTextEvent,
                    AgentThoughtEvent,
                    ToolCallEvent,
                    ToolCallUpdateEvent,
                    ToolInputEvent,
                    PlanEvent,
                    UsageEvent {
        long textBytes();

        void deliver(View target);
    }

    private record UserTextEvent(String text) implements ReplayEvent {
        private UserTextEvent {
            text = Objects.requireNonNull(text, "text");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(text);
        }

        @Override
        public void deliver(final View target) {
            final String visible = stripPromptPrefix(text);
            if (!visible.isBlank()) target.appendUser(visible);
        }
    }

    private record UserImageEvent(AcpAttachment image) implements ReplayEvent {
        @Override
        public long textBytes() {
            return image.data().length();
        }

        @Override
        public void deliver(final View target) {
            target.appendAttachment(image, true);
        }
    }

    private record PlanEvent(List<AcpPlanTracker.Item> entries) implements ReplayEvent {
        private PlanEvent {
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }

        @Override
        public long textBytes() {
            long sum = 0L;
            for (AcpPlanTracker.Item item : entries) {
                sum += utf8Bytes(item.content()) + utf8Bytes(item.activeLabel()) + 16L;
            }
            return sum;
        }

        @Override
        public void deliver(final View target) {
            target.showPlan(entries);
        }
    }

    private record UsageEvent(long outputTokens) implements ReplayEvent {
        @Override
        public long textBytes() {
            return 8L;
        }

        @Override
        public void deliver(final View target) {
            target.recordUsageTokens(outputTokens);
        }
    }

    private record ToolInputEvent(String toolCallId, String input) implements ReplayEvent {
        private ToolInputEvent {
            Objects.requireNonNull(toolCallId, "toolCallId");
            Objects.requireNonNull(input, "input");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(toolCallId) + utf8Bytes(input);
        }

        @Override
        public void deliver(final View target) {
            target.updateToolInput(toolCallId, input);
        }
    }

    private record ImageEvent(AcpAttachment image) implements ReplayEvent {
        @Override
        public long textBytes() {
            return image.data().length();
        }

        @Override
        public void deliver(final View target) {
            target.appendAttachment(image, false);
        }
    }

    private record AgentTextEvent(String text) implements ReplayEvent {
        private AgentTextEvent {
            text = Objects.requireNonNull(text, "text");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(text);
        }

        @Override
        public void deliver(final View target) {
            target.appendAgent(text);
        }
    }

    private record AgentThoughtEvent(String text) implements ReplayEvent {
        private AgentThoughtEvent {
            text = Objects.requireNonNull(text, "text");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(text);
        }

        @Override
        public void deliver(final View target) {
            target.appendThinking(text);
        }
    }

    private record ToolCallEvent(String toolCallId, String title, String kind, String status) implements ReplayEvent {
        private ToolCallEvent {
            toolCallId = Objects.requireNonNull(toolCallId, "toolCallId");
            title = Objects.requireNonNull(title, "title");
            kind = Objects.requireNonNull(kind, "kind");
            status = Objects.requireNonNull(status, "status");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(toolCallId) + utf8Bytes(title) + utf8Bytes(kind) + utf8Bytes(status);
        }

        @Override
        public void deliver(final View target) {
            target.appendTool(toolCallId, title, kind, status);
        }
    }

    private record ToolCallUpdateEvent(String toolCallId, String status, String content) implements ReplayEvent {
        private ToolCallUpdateEvent {
            toolCallId = Objects.requireNonNull(toolCallId, "toolCallId");
            status = Objects.requireNonNull(status, "status");
            content = Objects.requireNonNull(content, "content");
        }

        @Override
        public long textBytes() {
            return utf8Bytes(toolCallId) + utf8Bytes(status) + utf8Bytes(content);
        }

        @Override
        public void deliver(final View target) {
            target.updateTool(toolCallId, status, content);
        }
    }

    private final class LoadTransaction {
        private final AcpClient source;
        private final String sessionId;
        private final long generation;
        private final ArrayDeque<ReplayEvent> events = new ArrayDeque<>();
        private long textBytes;
        private boolean overflowReported;

        private LoadTransaction(final AcpClient source, final String sessionId, final long generation) {
            this.source = Objects.requireNonNull(source, "source");
            this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
            this.generation = generation;
        }

        private AcpClient source() {
            return source;
        }

        private String sessionId() {
            return sessionId;
        }

        private long generation() {
            return generation;
        }

        private List<ReplayEvent> events() {
            return List.copyOf(events);
        }

        private boolean hasTranscript() {
            return events.stream().anyMatch(AcpChatController::hasOutput);
        }

        private void add(final AcpClient eventSource, final String eventSessionId, final ReplayEvent event) {
            if (eventSource != source
                    || !sessionId.equals(eventSessionId)
                    || generation != generationCounter
                    || overflowReported) {
                return;
            }
            if (event instanceof UserTextEvent incoming && events.peekLast() instanceof UserTextEvent previous) {
                final long deltaBytes = utf8Bytes(incoming.text());
                if (deltaBytes > MAX_PENDING_LOAD_TEXT_BYTES - textBytes) {
                    overflowReported = true;
                    context.logger().warn("Turboism ACP dropped excess session-load replay events");
                    return;
                }
                events.removeLast();
                events.addLast(new UserTextEvent(previous.text() + incoming.text()));
                textBytes += deltaBytes;
                return;
            }
            final long eventBytes = event.textBytes();
            if (events.size() >= MAX_PENDING_LOAD_EVENTS || eventBytes > MAX_PENDING_LOAD_TEXT_BYTES - textBytes) {
                overflowReported = true;
                context.logger().warn("Turboism ACP dropped excess session-load replay events");
                return;
            }
            events.addLast(event);
            textBytes += eventBytes;
        }
    }

    private static long utf8Bytes(final String value) {
        return value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }

    private boolean ui(final Runnable work) {
        return enqueueUi(work, false, null);
    }

    private void enqueueStreamEvent(
            final AcpClient source, final String sessionId, final long generation, final ReplayEvent event) {
        final StreamCoalesceKey stream = new StreamCoalesceKey(source, sessionId, generation, event);
        enqueueUi(guardedDelivery(source, sessionId, generation, event), true, stream);
    }

    private boolean enqueueUi(final Runnable work, final boolean droppable) {
        return enqueueUi(work, droppable, null);
    }

    private boolean enqueueUi(final Runnable work, final boolean droppable, final StreamCoalesceKey stream) {
        if (closed.get()) return false;
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            work.run();
            return true;
        }
        boolean schedule = false;
        synchronized (uiLock) {
            if (closed.get()) return false;
            if (pendingUi.size() >= MAX_PENDING_UI_UPDATES) {
                final UiUpdate dropped = pendingUi.stream()
                        .filter(UiUpdate::droppable)
                        .findFirst()
                        .orElse(null);
                if (dropped == null) {
                    if (droppable) reportUiOverflow();
                    return false;
                }
                pendingUi.remove(dropped);
                reportUiOverflow();
            }
            pendingUi.addLast(new UiUpdate(work, droppable, stream));
            if (!uiDrainScheduled) {
                uiDrainScheduled = true;
                schedule = true;
            }
        }
        if (schedule) javax.swing.SwingUtilities.invokeLater(this::drainUi);
        return true;
    }

    private void reportUiOverflow() {
        if (!uiOverflowReported) {
            uiOverflowReported = true;
            context.logger().warn("Turboism ACP dropped excess UI updates");
        }
    }

    /**
     * Drains queued UI tasks on the EDT, coalescing consecutive same-session stream chunks into a
     * single view call so rapid token bursts trigger one Swing layout pass instead of many.
     */
    // Runnable identity checks coalesce and bound queued UI drain tasks.
    @SuppressWarnings("ReferenceEquality")
    private void drainUi() {
        while (true) {
            final Runnable workToRun;
            synchronized (uiLock) {
                if (closed.get()) {
                    pendingUi.clear();
                    uiDrainScheduled = false;
                    return;
                }
                final UiUpdate first = pendingUi.pollFirst();
                if (first == null) {
                    uiDrainScheduled = false;
                    uiOverflowReported = false;
                    return;
                }
                if (first.stream() != null) {
                    StreamCoalesceKey current = first.stream();
                    while (!pendingUi.isEmpty()) {
                        final UiUpdate next = pendingUi.peekFirst();
                        if (next == null || next.stream() == null) break;
                        final ReplayEvent merged = mergeStreamEvents(current, next.stream());
                        if (merged == null) break;
                        pendingUi.pollFirst();
                        current = new StreamCoalesceKey(
                                current.source(), current.sessionId(), current.generation(), merged);
                    }
                    workToRun = current == first.stream()
                            ? first.work()
                            : guardedDelivery(
                                    current.source(), current.sessionId(), current.generation(), current.event());
                } else {
                    workToRun = first.work();
                }
            }
            try {
                workToRun.run();
            } catch (RuntimeException failure) {
                context.logger().warn("Turboism ACP UI update failed safely");
            }
        }
    }

    // StreamCoalesceKey source identity ensures only chunks from the same stream merge.
    @SuppressWarnings("ReferenceEquality")
    private static ReplayEvent mergeStreamEvents(final StreamCoalesceKey prev, final StreamCoalesceKey incoming) {
        if (prev.source() != incoming.source()
                || prev.generation() != incoming.generation()
                || !prev.sessionId().equals(incoming.sessionId())) {
            return null;
        }
        if (prev.event() instanceof AgentTextEvent a && incoming.event() instanceof AgentTextEvent b) {
            return new AgentTextEvent(a.text() + b.text());
        }
        if (prev.event() instanceof AgentThoughtEvent a && incoming.event() instanceof AgentThoughtEvent b) {
            return new AgentThoughtEvent(a.text() + b.text());
        }
        if (prev.event() instanceof PlanEvent && incoming.event() instanceof PlanEvent b) {
            return b;
        }
        if (prev.event() instanceof UsageEvent a && incoming.event() instanceof UsageEvent b) {
            return new UsageEvent(a.outputTokens() + b.outputTokens());
        }
        return null;
    }

    private record PendingSettings(String agentId, String customCommand, String initialPrompt, String proxyAddress) {
        private PendingSettings {
            agentId = Objects.requireNonNullElse(agentId, "");
            customCommand = Objects.requireNonNullElse(customCommand, "");
            initialPrompt = Objects.requireNonNullElse(initialPrompt, "");
            proxyAddress = Objects.requireNonNullElse(proxyAddress, "");
        }
    }

    private record StreamCoalesceKey(AcpClient source, String sessionId, long generation, ReplayEvent event) {}

    private record UiUpdate(Runnable work, boolean droppable, StreamCoalesceKey stream) {
        private UiUpdate {
            work = Objects.requireNonNull(work, "work");
        }
    }

    private boolean submit(final Runnable work) {
        if (closed.get()) return false;
        try {
            serial.execute(() -> {
                if (!closed.get()) work.run();
            });
            return true;
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            return false;
        }
    }

    /**
     * Subscribes once to MCP connection changes so an established session cannot silently keep a
     * stale endpoint after the MCP server restarts. The subscription lives until {@link #close()}.
     */
    private void ensureMcpSubscription(final McpConnectionService service) {
        if (closed.get() || mcpSubscription.get() != null || !service.isAvailable()) return;
        final dev.turboism.sdk.plugin.Registration registration;
        try {
            registration = service.subscribe(this::onMcpConnectionChanged);
        } catch (RuntimeException failure) {
            context.logger().warn("ACP could not subscribe to MCP connection changes");
            return;
        }
        mcpSubscription.compareAndSet(null, registration);
    }

    /**
     * Records the newest endpoint snapshot for future session binds and hops the publisher-thread
     * notification onto the serial executor for drift detection.
     */
    private void onMcpConnectionChanged(final java.util.Optional<McpHttpConnection> snapshot) {
        lastMcpSnapshot.set(snapshot);
        try {
            serial.execute(() -> applyMcpConnectionChange(snapshot.orElse(null)));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The controller is shutting down; the notification is obsolete.
        }
    }

    /**
     * Updates the endpoint used by future session binds and reconnects when the live session's
     * bound endpoint drifted, since ACP cannot rebind mcpServers on an existing session. Runs on
     * the serial executor; durable sessions are restored by the reconnect's normal
     * load/resume path.
     */
    private void applyMcpConnectionChange(final McpHttpConnection latest) {
        if (closed.get()) return;
        final AcpSession current = session;
        final boolean liveMcpSession = client.get() != null && current != null && mcpAttached(current);
        final java.net.URI boundEndpoint = mcpConnection == null ? null : mcpConnection.endpoint();
        final java.net.URI latestEndpoint = latest == null ? null : latest.endpoint();
        if (!liveMcpSession || Objects.equals(boundEndpoint, latestEndpoint)) {
            mcpConnection = latest;
            return;
        }
        ui(() -> view.showSessionFailure("status.mcp-endpoint-changed"));
        // Coalesce restart bursts (publish→revoke→publish) into one reconnect to the final endpoint.
        if (mcpReconnectQueued.compareAndSet(false, true)) {
            try {
                serial.execute(this::reconnectForMcpDrift);
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                mcpReconnectQueued.set(false);
            }
        }
    }

    /**
     * Whether the live session carries any MCP attachment — stdio or HTTP — so an endpoint
     * change must rebuild it. Sessions without an attachment are untouched by drift.
     */
    private static boolean mcpAttached(final AcpSession current) {
        return current.mcpAttachment() != AcpClient.McpAttachment.NONE;
    }

    private void reconnectForMcpDrift() {
        mcpReconnectQueued.set(false);
        if (closed.get()) return;
        final AcpSession current = session;
        if (client.get() == null || current == null || !mcpAttached(current)) return;
        final java.net.URI boundEndpoint = mcpConnection == null ? null : mcpConnection.endpoint();
        final java.net.URI latestEndpoint =
                lastMcpSnapshot.get().map(McpHttpConnection::endpoint).orElse(null);
        if (Objects.equals(boundEndpoint, latestEndpoint)) return;
        connectNow();
    }

    private void disconnectNow() {
        finishRecording(false);
        clearActiveCheckpoints();
        discardLoadTransaction();
        sessionApprovedTools.clear();
        final AcpClient active = client.getAndSet(null);
        final AcpSession current;
        synchronized (stateLock) {
            current = session;
            session = null;
            activeConfigUpdate = null;
        }
        mcpConnection = null;
        prompting = false;
        synchronized (stateLock) {
            generationCounter++;
        }
        if (active != null) {
            if (current != null && current.capabilities().closeSession()) {
                try {
                    active.closeSession(current.sessionId(), Duration.ofSeconds(3));
                } catch (AcpException failure) {
                    context.logger().warn("ACP session did not close cleanly");
                }
            }
            active.close();
        }
    }

    @Override
    public void close() {
        if (closed.get()) return;
        final PendingSettings pending = pendingSettings.getAndSet(null);
        if (pending != null) {
            saveSettingsNow(
                    pending.agentId(), pending.customCommand(), pending.initialPrompt(), pending.proxyAddress());
        }
        if (!closed.compareAndSet(false, true)) return;
        stopDetection();
        clearSupportedTargetSdkChoicesCache();
        final dev.turboism.sdk.plugin.Registration subscription = mcpSubscription.getAndSet(null);
        if (subscription != null) {
            subscription.close();
        }
        discardLoadTransaction();
        synchronized (uiLock) {
            pendingUi.clear();
        }
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            serial.shutdownNow();
            startAsyncCleanup();
            return;
        }
        try {
            serial.execute(this::disconnectNow);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            startAsyncCleanup();
        }
        serial.shutdown();
        try {
            if (!serial.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                serial.shutdownNow();
                disconnectNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            serial.shutdownNow();
            disconnectNow();
        }
    }

    private void startAsyncCleanup() {
        final Thread cleanup = new Thread(this::disconnectNow, "turboism-acp-controller-close");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    /** Releases the detection worker and unblocks any connect that still waits on a sweep. */
    private void stopDetection() {
        final CompletableFuture<Boolean> running = detectionPass.getAndSet(null);
        detectionRequested.set(false);
        detectionRefresh.set(false);
        detection.shutdownNow();
        if (running != null) running.complete(false);
    }

    private static String agentLabel(final String agentId) {
        return AgentCatalog.profile(agentId).map(AgentProfile::displayName).orElse(agentId);
    }

    /** Active model document for conversation metadata; never throws into the session flow. */
    private String modelName() {
        try {
            return Objects.requireNonNullElse(activeModel.get(), "").strip();
        } catch (RuntimeException failure) {
            context.logger().warn("ACP could not read the active model for conversation metadata");
            return "";
        }
    }

    /** Author label for conversation records: catalog name, or the custom command's executable. */
    private static String conversationLabel(final String agentId, final AgentLaunchSpec spec) {
        if (AgentCatalog.profile(agentId).isPresent()) return agentLabel(agentId);
        final String executable = spec.executable();
        final int separator = Math.max(executable.lastIndexOf('/'), executable.lastIndexOf('\\'));
        final String name = separator < 0 ? executable : executable.substring(separator + 1);
        return name.isBlank() ? agentId : name;
    }

    private static String diagnosticKey(final AcpException failure) {
        if (failure.authRequired()) return "status.auth-required";
        final String message =
                Objects.requireNonNullElse(failure.getMessage(), "").toLowerCase(Locale.ROOT);
        if (message.contains("java_tool_options")) return "status.acp-java-launcher-noise";
        if (message.contains("non-json text") || message.contains("launcher text")) {
            return "status.acp-stdout-noise";
        }
        if (message.contains("mcp server is not available")) return "status.mcp-unavailable";
        if (message.contains("unsupported acp protocol")) return "status.acp-version-unsupported";
        if (message.contains("credential") || message.contains("subscription") || message.contains("login")) {
            return "status.auth-required";
        }
        return "status.acp-failed";
    }

    private static Throwable unwrap(final Throwable failure) {
        return failure instanceof CompletionException || failure instanceof java.util.concurrent.ExecutionException
                ? Objects.requireNonNullElse(failure.getCause(), failure)
                : failure;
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
                final TurnCheckpointState checkpoint, final java.util.function.Consumer<Boolean> onResult) {
            onResult.accept(confirmCheckpointRollback(checkpoint));
        }
    }

    /**
     * Re-evaluates active turn checkpoints in response to host history or document lifecycle events.
     * Driven strictly by host events with zero polling.
     */
    public void refreshTurnCheckpoints() {
        if (closed.get() || navigatingHistory.get()) return;
        final boolean hasCheckpoints;
        synchronized (stateLock) {
            hasCheckpoints = !activeCheckpoints.isEmpty();
        }
        if (!hasCheckpoints) return;
        if (!checkpointRefreshQueued.compareAndSet(false, true)) return;
        if (!submit(() -> {
            checkpointRefreshQueued.set(false);
            if (closed.get() || navigatingHistory.get()) return;
            final CubismHistory cubismHistory = historyProvider();
            final HistorySnapshot current = captureHistorySnapshotSafely();
            publishTurnCheckpointStates(cubismHistory, current);
        })) {
            checkpointRefreshQueued.set(false);
        }
    }

    /**
     * Executes rollback or redo for {@code checkpointId} with optimistic concurrency verification
     * and batched UI-thread {@link CubismHistory#moveTo} calls.
     *
     * @param checkpointId the checkpoint identifier to roll back or redo
     */
    public void invokeTurnCheckpoint(final String checkpointId) {
        if (closed.get() || prompting || checkpointId == null || checkpointId.isBlank()) return;
        submit(() -> invokeTurnCheckpointNow(checkpointId));
    }

    private void invokeTurnCheckpointNow(final String checkpointId) {
        if (closed.get() || prompting) return;
        final TurnCheckpoint checkpoint;
        synchronized (stateLock) {
            checkpoint = activeCheckpoints.get(checkpointId);
        }
        if (checkpoint == null) return;
        if (!navigatingHistory.compareAndSet(false, true)) return;
        final long epoch = checkpointEpoch.get();
        try {
            final CubismHistory cubismHistory = historyProvider();
            final HistorySnapshot current = captureHistorySnapshotSafely();
            final TurnCheckpointState state = checkpoint.evaluate(cubismHistory, current, false);
            if (state.status() == TurnCheckpointState.Status.INVALIDATED) {
                finishCheckpointNavigation(
                        epoch, cubismHistory, invalidationFeedbackKey(state.invalidationReason()), true);
                return;
            }
            if (state.status() == TurnCheckpointState.Status.SUBSEQUENT_EDITS) {
                publishTurnCheckpointStates(cubismHistory, current);
                if (!ui(() -> {
                    final AtomicBoolean settled = new AtomicBoolean();
                    try {
                        view.confirmCheckpointRollbackAsync(state, confirmed -> {
                            if (!settled.compareAndSet(false, true)) return;
                            continueCheckpointRollbackAfterConfirmation(
                                    checkpointId, checkpoint, epoch, Boolean.TRUE.equals(confirmed));
                        });
                    } catch (RuntimeException failure) {
                        if (settled.compareAndSet(false, true)) {
                            context.logger()
                                    .warn("ACP turn checkpoint confirmation failed safely: " + failure.getMessage());
                            finishCheckpointNavigation(epoch, historyProvider(), "checkpoint.error.unavailable", true);
                        }
                    }
                })) {
                    releaseNavigation(epoch);
                }
                return;
            }
            startCheckpointMove(epoch, cubismHistory, checkpoint, current, state);
        } catch (RuntimeException failure) {
            context.logger().warn("ACP turn checkpoint navigation failed safely: " + failure.getMessage());
            finishCheckpointNavigation(epoch, historyProvider(), "checkpoint.error.unavailable", true);
        }
    }

    private void continueCheckpointRollbackAfterConfirmation(
            final String checkpointId, final TurnCheckpoint checkpoint, final long epoch, final boolean confirmed) {
        if (!submit(() -> {
            if (closed.get() || checkpointEpoch.get() != epoch) {
                return;
            }
            final CubismHistory cubismHistory = historyProvider();
            if (!confirmed || prompting || !isActiveCheckpoint(checkpointId, checkpoint)) {
                releaseNavigation(epoch);
                publishTurnCheckpointStates(cubismHistory, captureHistorySnapshotSafely());
                return;
            }
            try {
                final HistorySnapshot current = captureHistorySnapshotSafely();
                final TurnCheckpointState state = checkpoint.evaluate(cubismHistory, current, false);
                if (state.status() == TurnCheckpointState.Status.INVALIDATED) {
                    finishCheckpointNavigation(
                            epoch, cubismHistory, invalidationFeedbackKey(state.invalidationReason()), true);
                    return;
                }
                startCheckpointMove(epoch, cubismHistory, checkpoint, current, state);
            } catch (RuntimeException failure) {
                context.logger().warn("ACP turn checkpoint navigation failed safely: " + failure.getMessage());
                finishCheckpointNavigation(epoch, historyProvider(), "checkpoint.error.unavailable", true);
            }
        })) {
            releaseNavigation(epoch);
        }
    }

    private void startCheckpointMove(
            final long epoch,
            final CubismHistory cubismHistory,
            final TurnCheckpoint checkpoint,
            final HistorySnapshot current,
            final TurnCheckpointState state) {
        final boolean rollingBack = state.status() != TurnCheckpointState.Status.ROLLED_BACK;
        final int targetPosition = rollingBack ? checkpoint.startPosition() : checkpoint.endPosition();
        publishTurnCheckpointStates(cubismHistory, current);
        scheduleMoveBatch(
                epoch, cubismHistory, checkpoint, current, targetPosition, INITIAL_MOVE_BATCH_SIZE, rollingBack);
    }

    private void scheduleMoveBatch(
            final long epoch,
            final CubismHistory cubismHistory,
            final TurnCheckpoint checkpoint,
            final HistorySnapshot expected,
            final int targetPosition,
            final int batchSize,
            final boolean rollingBack) {
        try {
            context.uiScheduler()
                    .runOnUiThread(() -> runMoveBatchOnUiThread(
                            epoch, cubismHistory, checkpoint, expected, targetPosition, batchSize, rollingBack));
        } catch (RuntimeException failure) {
            context.logger().warn("ACP turn checkpoint UI scheduling failed safely: " + failure.getMessage());
            finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.unavailable", true);
        }
    }

    private void runMoveBatchOnUiThread(
            final long epoch,
            final CubismHistory cubismHistory,
            final TurnCheckpoint checkpoint,
            final HistorySnapshot expected,
            final int targetPosition,
            final int batchSize,
            final boolean rollingBack) {
        if (closed.get() || checkpointEpoch.get() != epoch) {
            return;
        }
        if (prompting) {
            finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.busy", true);
            return;
        }
        try {
            final HistorySnapshot current =
                    cubismHistory == null ? HistorySnapshot.unavailable() : cubismHistory.snapshot();
            if (!checkpoint.matchesBatchExpectation(cubismHistory, expected, current)) {
                finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.stale", true);
                return;
            }
            if (current.position() == targetPosition) {
                finishCheckpointNavigation(
                        epoch,
                        cubismHistory,
                        rollingBack ? "checkpoint.status.rolled-back" : "checkpoint.status.redone",
                        false);
                return;
            }
            final int remaining = targetPosition - current.position();
            final int count = Math.min(batchSize, Math.abs(remaining));
            final int next = current.position() + Integer.signum(remaining) * count;
            final long started = System.nanoTime();
            final HistoryMoveResult result = cubismHistory.moveTo(current, next);
            if (result.outcome() != HistoryMoveResult.Outcome.MOVED
                    || result.snapshot().position() != next) {
                context.logger()
                        .warn("ACP turn checkpoint navigation stopped: "
                                + result.outcome()
                                + " ("
                                + result.diagnosticId().orElse("unknown")
                                + ")");
                finishCheckpointNavigation(epoch, cubismHistory, moveOutcomeFeedbackKey(result.outcome()), true);
                return;
            }
            final HistorySnapshot moved = result.snapshot();
            if (moved.position() == targetPosition) {
                finishCheckpointNavigation(
                        epoch,
                        cubismHistory,
                        rollingBack ? "checkpoint.status.rolled-back" : "checkpoint.status.redone",
                        false);
                return;
            }
            final long elapsed = Math.max(1L, System.nanoTime() - started);
            final int nextBatchSize =
                    (int) Math.max(1L, Math.min(MAX_MOVE_BATCH_SIZE, MOVE_BATCH_BUDGET_NANOS * count / elapsed));
            scheduleMoveBatch(epoch, cubismHistory, checkpoint, moved, targetPosition, nextBatchSize, rollingBack);
        } catch (RuntimeException failure) {
            context.logger().warn("ACP turn checkpoint move failed safely: " + failure.getMessage());
            finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.unavailable", true);
        }
    }

    private void finishCheckpointNavigation(
            final long epoch, final CubismHistory cubismHistory, final String feedbackKey, final boolean error) {
        releaseNavigation(epoch);
        if (closed.get() || checkpointEpoch.get() != epoch) return;
        submit(() -> {
            if (checkpointEpoch.get() != epoch) return;
            final HistorySnapshot latest = captureHistorySnapshotSafely();
            publishTurnCheckpointStates(cubismHistory, latest);
            if (feedbackKey != null && !feedbackKey.isBlank()) {
                ui(() -> view.showCheckpointFeedback(feedbackKey, error));
            }
        });
    }

    private void releaseNavigation(final long epoch) {
        if (checkpointEpoch.get() == epoch) {
            navigatingHistory.set(false);
        }
    }

    private boolean isActiveCheckpoint(final String checkpointId, final TurnCheckpoint expected) {
        synchronized (stateLock) {
            return Objects.equals(activeCheckpoints.get(checkpointId), expected);
        }
    }

    private List<TurnCheckpointState> registerActiveCheckpointLocked(final TurnCheckpoint checkpoint) {
        activeCheckpoints.put(checkpoint.id(), checkpoint);
        if (activeCheckpoints.size() <= MAX_ACTIVE_CHECKPOINTS) {
            return List.of();
        }
        final List<TurnCheckpointState> evicted = new ArrayList<>();
        final var iterator = activeCheckpoints.values().iterator();
        while (activeCheckpoints.size() > MAX_ACTIVE_CHECKPOINTS && iterator.hasNext()) {
            final TurnCheckpoint oldest = iterator.next();
            iterator.remove();
            evicted.add(oldest.invalidated(TurnCheckpointState.InvalidationReason.HISTORY_CHANGED, false));
        }
        return List.copyOf(evicted);
    }

    private void publishTurnCheckpointStates(final CubismHistory cubismHistory, final HistorySnapshot current) {
        final List<TurnCheckpoint> snapshotList;
        synchronized (stateLock) {
            if (activeCheckpoints.isEmpty()) return;
            snapshotList = List.copyOf(activeCheckpoints.values());
        }
        final boolean busy = prompting || navigatingHistory.get();
        final List<TurnCheckpointState> states = new ArrayList<>(snapshotList.size());
        final List<String> permanentlyInvalidated = new ArrayList<>();
        for (TurnCheckpoint checkpoint : snapshotList) {
            final TurnCheckpointState state = checkpoint.evaluate(cubismHistory, current, busy);
            states.add(state);
            if (isTerminalInvalidation(state)) {
                permanentlyInvalidated.add(checkpoint.id());
            }
        }
        if (!permanentlyInvalidated.isEmpty()) {
            synchronized (stateLock) {
                for (String id : permanentlyInvalidated) {
                    activeCheckpoints.remove(id);
                }
            }
        }
        ui(() -> view.updateTurnCheckpoints(List.copyOf(states)));
    }

    private static boolean isTerminalInvalidation(final TurnCheckpointState state) {
        return state.status() == TurnCheckpointState.Status.INVALIDATED
                && (state.invalidationReason() == TurnCheckpointState.InvalidationReason.HISTORY_CHANGED
                        || state.invalidationReason() == TurnCheckpointState.InvalidationReason.DIVERGED);
    }

    private void clearActiveCheckpoints() {
        checkpointEpoch.incrementAndGet();
        navigatingHistory.set(false);
        synchronized (stateLock) {
            activeCheckpoints.clear();
        }
    }

    /** Package-private hook for unit tests verifying bounded retention and session-switch cleanup. */
    int activeCheckpointCountForTest() {
        synchronized (stateLock) {
            return activeCheckpoints.size();
        }
    }

    private CubismHistory historyProvider() {
        try {
            final var cubism = context.cubism();
            return cubism == null ? null : cubism.history();
        } catch (RuntimeException failure) {
            context.logger().warn("ACP could not access Cubism history safely");
            return null;
        }
    }

    private HistorySnapshot captureHistorySnapshotSafely() {
        final CubismHistory cubismHistory = historyProvider();
        if (cubismHistory == null) {
            return HistorySnapshot.unavailable();
        }
        try {
            final HistorySnapshot snapshot = cubismHistory.snapshot();
            return snapshot == null ? HistorySnapshot.unavailable() : snapshot;
        } catch (RuntimeException failure) {
            context.logger().warn("ACP could not read Cubism history snapshot safely");
            return HistorySnapshot.unavailable();
        }
    }

    private static String invalidationFeedbackKey(final TurnCheckpointState.InvalidationReason reason) {
        return switch (reason) {
            case DOCUMENT_CHANGED -> "checkpoint.error.document-changed";
            case UNAVAILABLE -> "checkpoint.error.unavailable";
            case HISTORY_CHANGED, DIVERGED, CURSOR_BEFORE_TURN, NONE -> "checkpoint.error.stale";
        };
    }

    private static String moveOutcomeFeedbackKey(final HistoryMoveResult.Outcome outcome) {
        return switch (outcome) {
            case REJECTED_STALE -> "checkpoint.error.stale";
            case PARTIAL_MOVE -> "checkpoint.error.partial-move";
            case UNAVAILABLE -> "checkpoint.error.unavailable";
            case INVALID_POSITION, FAILED_UNKNOWN_POSITION, NO_CHANGE, MOVED -> "checkpoint.error.move-failed";
        };
    }
}
