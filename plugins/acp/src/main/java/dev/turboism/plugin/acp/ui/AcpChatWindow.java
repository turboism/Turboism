package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpQuickCommand;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpPermissionFormatter;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.protocol.NativeCodexProvider;
import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.session.TurnCheckpointState;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpJsonTextSupport;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpProjectAccess;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.plugin.acp.support.AcpToolLabels;
import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.AttributedCharacterIterator;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * Paired plugin-owned Swing windows for agent conversation and unified settings.
 *
 * <p>The Agent window owns a typed, bounded live transcript, quick connection controls, and the
 * session surface the connected ACP agent advertises. Durable controls stay disabled when the agent
 * advertises only an ephemeral active session. The unified Settings window consolidates agent
 * selection, detection, custom command, authentication, connection actions, and initial
 * instructions. Both windows share one controller and hide rather than terminate it when closed;
 * plugin lifecycle teardown owns the ACP process.</p>
 */
public final class AcpChatWindow implements AcpChatController.View {

    private static final int MAX_TRANSCRIPT_CHARS = 1024 * 1024;
    private static final int MAX_TRANSCRIPT_ENTRIES = 4096;
    private static final int MAX_TOOL_METADATA_CHARS = 4096;
    private static final int MAX_RENDERED_TOOL_DETAIL_CHARS = 8192;
    private static final int MAX_TOOL_IMAGE_BYTES = 4 * AcpAttachment.MAX_BYTES;
    private static final int MAX_TOOL_IMAGES = 24;
    private static final String PREVIEW_UNAVAILABLE = "attachment.preview-unavailable";
    private static final int MAX_INLINE_MARKDOWN_IMAGES = 8;
    private static final int STICKY_SCROLL_THRESHOLD_PX = 36;
    private static final int SMOOTH_SCROLL_MIN_DELTA_PX = 4;
    private static final int MAX_OPTION_BUTTON_WIDTH = 176;
    private static final int MAX_PILL_TEXT_CHARS = 32;
    private static final int POPOVER_MAX_SCROLL_HEIGHT = 220;
    private static final int POPOVER_WIDTH = 300;
    private static final int PERMISSION_DETAIL_SCROLL_HEIGHT = 150;
    private static final int CUSTOM_COMMAND_SCROLL_WIDTH = 440;
    private static final int CUSTOM_COMMAND_SCROLL_HEIGHT = 140;
    private static final int SETTINGS_WINDOW_MIN_WIDTH = 560;
    private static final int SETTINGS_WINDOW_MIN_HEIGHT = 440;
    private static final int SETTINGS_WINDOW_PREF_WIDTH = 640;
    private static final int SETTINGS_WINDOW_PREF_HEIGHT = 520;
    private static final int SETTINGS_OUTER_PADDING_TOP = 16;
    private static final int SETTINGS_OUTER_PADDING_SIDE = 18;
    private static final int SETTINGS_OUTER_PADDING_BOTTOM = 14;
    private static final int SETTINGS_SECTION_GAP = 14;
    private static final int SETTINGS_HEADER_GAP = 6;
    private static final int STATUS_DOT_WIDTH = 12;
    private static final int ACTIVITY_SPINNER_STEPS = 6;
    private static final int ACTIVITY_REPAINT_PAD_PX = 4;
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final String TOOL_STATUS_PENDING = "pending";
    private static final String TOOL_STATUS_IN_PROGRESS = "in_progress";
    private static final Pattern GRAPHEME = Pattern.compile("\\X");
    private static final Pattern MARKDOWN_IMAGE_LINE =
            Pattern.compile("^!\\[[^\\]]*\\]\\(([^\\r\\n]+)\\)$", Pattern.MULTILINE);
    private static final String SEND_ACTION = "turboism-acp.send-prompt";
    private static final String NORMAL_TURN_END = "end_turn";
    private static final String CANCELLED_TURN = "cancelled";
    private static final String INTERRUPTING_STATUS = "status.task-interrupting";
    private static final String WAIT_LABEL = "button.send-wait";
    private static final String IMMEDIATE_LABEL = "button.send-now";
    private static final String IMMEDIATE_HINT = "button.send-now-hint";
    private static final String QUEUED_STATUS = "status.task-queued";
    private static final String DRAFT_SEPARATOR = "\n\n";
    private static final String DISCLOSURE = "turboism-acp.disclosure";
    private static final String CHECKPOINT_ACTION = "turboism-acp.checkpoint-action";
    private static final String IMAGE_SOURCE = "turboism-acp.image-source";
    private static final String DETECTED_GLYPH = "✓";
    private static final int DETECTED_GLYPH_INSET = 6;
    private static final String UNKNOWN_TOOL_KIND = "tool";
    private static final float TOOL_CARD_TEXT_INDENT = 30F;
    private static final float TOOL_CARD_DETAIL_INDENT = 30F;
    private static final float TOOL_CARD_STATUS_RIGHT_PAD = 8F;
    /** Vertical breathing room between adjacent tool cards (mock gap 5px plus pad extensions). */
    private static final float TOOL_CARD_GAP = 10.5F;

    private static final int TOOL_NAME_FONT_SIZE = 12;
    private static final int TOOL_DETAIL_FONT_SIZE = 11;
    private static final int TOOL_PREVIEW_MAX_CHARS = 120;
    private static final String TOOL_STATUS_COMPLETED = "completed";
    private static final String TOOL_STATUS_FAILED = "failed";
    private static final Dimension PERMISSION_DIALOG_MINIMUM = new Dimension(460, 200);
    private static final Dimension CUSTOM_COMMAND_DIALOG_MINIMUM = new Dimension(460, 220);
    private static final float TIMESTAMP_MIN_FONT_SIZE = 11.0F;
    private static final float TIMESTAMP_FONT_DELTA = 1.5F;
    private static final String MESSAGE_TIMESTAMP_PATTERN = "yyyy/M/d HH:mm";
    private static final String NAME_OPEN_GUIDE = "turboism-acp.open-guide";
    private static final String NAME_SETTINGS_GUIDE = "turboism-acp.settings-guide";
    private static final String BUTTON_GUIDE_KEY = "button.guide";
    private static final String GUIDE_WINDOW_TITLE_KEY = "guide.window.title";
    private static final String SESSION_CREATING_STATUS_KEY = "status.session-creating";
    private static final String NEW_SESSION_TITLE_KEY = "button.new-session";
    private static final AgentItem CUSTOM_ITEM = new AgentItem(AgentCatalog.CUSTOM_AGENT_ID, null);

    private final PluginLocalization localization;
    private final JFrame agentFrame;
    private final AcpTitleBar titleBar;
    private static final int SESSION_CELL_HEIGHT = 58;
    private static final int SESSION_TEXT_PADDING = 11;
    private static final int CONVERSATION_ARC = 40;
    private static final int CONVERSATION_INSET = 9;
    private static final String PROMPT_HINT = "composer.message-hint";
    private final JPanel conversation = paperPanel(new BorderLayout());

    static JPanel paperPanel(final BorderLayout layout) {
        return new PaperPanel(layout);
    }

    private static final class PaperPanel extends JPanel {
        private PaperPanel(final BorderLayout layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(
                        java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(AcpChatTheme.paper());
                g.fillRoundRect(0, 0, getWidth(), getHeight(), CONVERSATION_ARC, CONVERSATION_ARC);
            } finally {
                g.dispose();
            }
        }
    }

    private static final int SESSION_PADDING = 8;
    private static final int SESSION_WIDTH = 232;
    private static final int SESSION_TITLE_PADDING = 14;
    private static final int MESSAGE_FONT_SIZE = 13;
    private final JFrame settingsFrame;
    private JDialog activePermissionDialog;
    private JDialog activeCustomCommandDialog;
    private TurboismProgressDialog sessionCreateProgress;
    private boolean creatingSession;
    private AcpGuideWindow guideWindow;
    private Window guideOwner;
    private final JComboBox<AgentItem> agentSelector = new JComboBox<>();
    private final JTextField customCommand = new JTextField(30);
    private final JTextField proxyAddress = new JTextField(30);
    private final JButton connect = new JButton();
    private final JButton quickConnect = new JButton();
    private final JLabel quickConnecting = new JLabel();
    private final JLabel settingsConnecting = new JLabel();
    private final JButton detectAgents = new JButton();
    private final JButton agentLogin = new JButton();
    private final JButton agentLogout = new JButton();
    private final JLabel agentDetection = new JLabel();
    private final JLabel agentHint = new JLabel();
    private final JLabel proxyHint = new JLabel();
    private final AcpStatusDotLabel settingsConnectionDot = new AcpStatusDotLabel();
    private final JLabel settingsStatus = new JLabel();
    private final JTextArea initialPrompt = new AcpComposerPanel.PromptArea();
    private final JButton settingsGuide = new JButton();
    private final JButton saveSettings = new JButton();
    private final JButton authenticate = new JButton();
    private final DefaultListModel<SessionItem> sessions = new DefaultListModel<>();
    private final MessageRail messageRail = new MessageRail();
    private final AcpAnimatedSessionList sessionList = new AcpAnimatedSessionList(sessions);
    private final JButton newSession = new JButton();
    private final JButton reloadSession = new JButton();
    private JPanel sessionHeaderPanel;
    private JLabel sessionTitleLabel;
    private static final String RELOAD_LABEL = "button.reload-session";
    private static final String ACCESS_READ = "access.read";
    private static final String ACCESS_WRITE = "access.write";
    private static final String ACCESS_HINT = "access.hint";
    private static final String ACCESS_SAVE_FAILED = "status.settings-save-failed";
    private static final int PERMISSION_ROLE = 2;
    private static final String AGENT_MODE = "mode";
    private static final String ACCEPT_EDITS = "accept-edits";
    private static final int TAB_GAP = 22;
    private static final int TAB_BOTTOM_GAP = 6;
    private static final String WORKING_STATE = "working";
    private static final String TASK_PREFIX = "status.task-";
    private final JPanel approvalOptions = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
    private final ProjectAccessSwitch projectAccess;
    private long scrollGeneration;
    private boolean readingHistory;
    private boolean attachmentStartsTurn;
    private final JButton openGuide = new JButton();
    private final JButton openSettings = new JButton();
    private final Map<String, SessionItem> sessionDisplay = new LinkedHashMap<>();
    private final AcpAnimatedTranscriptPane transcript = new AcpAnimatedTranscriptPane();
    private final JScrollPane transcriptScroll = new JScrollPane(
            transcript, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    private final JTextArea prompt = new AcpComposerPanel.PromptArea();
    private final AcpSlashCommands slashCommands = new AcpSlashCommands(prompt);
    private static final String PERSISTENT_LABEL = "composer.persistent";
    private static final String PERSISTENT_COMMAND = "/persistent";
    private static final String NEW_COMMAND = "/new";
    private static final String COMMAND_PREFIX = "/";
    private static final String EMPTY_COMMAND = "";
    private static final Map<String, String> CODEX_OPTIONS = Map.of(
            "model",
            "/model",
            "permissions",
            "/permissions",
            "effort",
            "/effort",
            NativeCodexProvider.PERSISTENT_OPTION,
            PERSISTENT_COMMAND);
    private final Map<String, JButton> localCommands = new LinkedHashMap<>();
    private List<String> agentCommands = List.of();
    private boolean nativeCodex;
    private final JButton send = new JButton();
    private final JButton waitToSend = new JButton();
    private final JButton sendNow = new JButton();
    private final JButton attach = new AcpComposerPanel.OptionButton("");
    private final AcpAttachmentStripPanel attachmentStrip = new AcpAttachmentStripPanel();
    private final List<AcpAttachment> pendingAttachments = new ArrayList<>();
    private int attachmentLoads;
    private final Map<AcpAttachment, javax.swing.ImageIcon> attachmentPreviews = new LinkedHashMap<>();
    private final java.util.Set<AcpAttachment> loadingPreviews = new java.util.HashSet<>();
    private java.nio.file.Path attachmentBaseDirectory;
    private final JButton cancel = new JButton();
    private final SubmitSlotPanel submitSlot = new SubmitSlotPanel();
    private AcpComposerPanel composerCard;
    private final JButton composerAgent = new AcpComposerPanel.OptionButton("");
    private JButton quickCommands;
    private final JButton composerPermissionMode = new AcpComposerPanel.OptionButton("");
    private final JButton composerTargetSdk = new AcpComposerPanel.OptionButton("");
    private final JPanel composerOptions = new JPanel(new AcpComposerPanel.WrapLayout());
    private final Map<String, JButton> composerOptionButtons = new LinkedHashMap<>();
    private final AcpThemeControls.CollapsibleStripPanel composerTrack =
            new AcpThemeControls.CollapsibleStripPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    private final JButton todoPill = new AcpComposerPanel.OptionButton("");
    private final JButton tpsPill = new AcpComposerPanel.OptionButton("");
    private final AcpStatusDotLabel connectionDot = new AcpStatusDotLabel();
    private final JLabel agentStatus = new JLabel();
    private final java.util.function.LongSupplier taskClock;
    private int runningToolCount;
    private int activitySpinnerStep;
    private final AcpMotion.Track scrollTrack = new AcpMotion.Track(0.0);
    private final TaskbarAttention taskbarAttention = new TaskbarAttention();
    private final AcpPlanTracker planTracker = new AcpPlanTracker();
    private final AcpTurnMeter turnMeter;
    private final java.beans.PropertyChangeListener uiDefaultsListener;
    private long taskStartedNanos;
    private long taskElapsedSeconds;
    private String taskState = "";
    private String taskError = "";
    private StatusTone currentStatusTone = StatusTone.ERROR;
    private final List<TranscriptEntry> transcriptEntries = new ArrayList<>();
    private final Map<String, TranscriptEntry> tools = new LinkedHashMap<>();
    private final AtomicBoolean acceptingEvents = new AtomicBoolean(true);
    private Map<String, String> detectedPaths = Map.of();
    private Map<String, AgentAvailability.Detection> detectionResults = Map.of();
    private List<AcpAuthMethod> authMethods = List.of();
    private List<AcpConfigOption> currentConfigOptions = List.of();
    private AcpChatController.PermissionMode permissionMode = AcpChatController.PermissionMode.DEFAULT;
    private boolean extendedControlsBound;
    private boolean scrollToBottomScheduled;
    private boolean applyingOptions;
    private boolean configUpdating;
    private boolean applyingSessions;
    private boolean applyingAgents;
    private volatile boolean userSelectionDirty;
    private volatile boolean themeReady;
    private boolean connected;
    private boolean connecting;
    private boolean durableSessionsAvailable;
    private boolean localHistory;
    private boolean replayingHistory;
    private String replyAgent;
    private static final String AGENT_SEPARATOR = " · ";
    private static final String ATTACHMENT_REFERENCE = "session.attachment";
    private boolean prompting;
    private String submittedPrompt;
    private final ArrayDeque<String> followUps = new ArrayDeque<>();
    private boolean dispatchingFollowUp;

    private enum StopIntent {
        NONE,
        STOP,
        REPLACE
    }

    private StopIntent stopIntent = StopIntent.NONE;
    private TranscriptEntry recalledPrompt;
    private String promptDraft;
    private String lastLifecycleMessage = "";
    private int transcriptChars;
    private Runnable onConnect = () -> {};
    private Consumer<String> onPrompt = ignored -> {};
    private Runnable onCancel = () -> {};
    private BiConsumer<String, String> onConfig = (id, value) -> {};
    private Runnable onNewSession = () -> {};
    private Consumer<String> onSelectSession = ignored -> {};
    private Consumer<String> onDeleteSession = ignored -> {};
    private Runnable onRefreshSessions = () -> {};
    private Runnable onDetectAgents = () -> {};
    private Consumer<String> onAuthenticate = ignored -> {};
    private Runnable onAgentLogin = () -> {};
    private Runnable onAgentLogout = () -> {};
    private Runnable onSaveSettings = () -> {};
    private Consumer<AcpChatController.PermissionMode> onSelectPermissionMode = ignored -> {};
    private Consumer<AcpTargetSdk> onSelectTargetSdk = ignored -> {};
    private Runnable onRefreshTargetSdk = () -> {};
    private Consumer<String> onTurnCheckpointAction = ignored -> {};
    private Runnable onGuideDismissed = () -> {};
    private AcpTargetSdk targetSdk = AcpTargetSdk.AUTO;
    private List<AcpTargetSdk> targetSdkChoices = List.of(AcpTargetSdk.values());
    private boolean targetSdkControlBound;

    /**
     * Creates a new {@code AcpChatWindow} instance.
     *
     * @param localization the localization
     * @param selectedAgentId the selected agent id
     * @param savedCustomCommand the saved custom command
     * @param savedInitialPrompt the saved initial prompt
     */
    public AcpChatWindow(
            final PluginLocalization localization,
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt) {
        this(localization, selectedAgentId, savedCustomCommand, savedInitialPrompt, "", System::nanoTime);
    }

    /**
     * Creates a new {@code AcpChatWindow} instance.
     *
     * @param localization the localization
     * @param selectedAgentId the selected agent id
     * @param savedCustomCommand the saved custom command
     * @param savedInitialPrompt the saved initial prompt
     * @param savedProxyAddress the saved proxy address
     */
    public AcpChatWindow(
            final PluginLocalization localization,
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt,
            final String savedProxyAddress) {
        this(
                localization,
                selectedAgentId,
                savedCustomCommand,
                savedInitialPrompt,
                savedProxyAddress,
                System::nanoTime);
    }

    /**
     * Creates a new {@code AcpChatWindow} instance.
     *
     * @param localization the localization
     * @param selectedAgentId the selected agent id
     * @param savedCustomCommand the saved custom command
     * @param savedInitialPrompt the saved initial prompt
     * @param taskClock the task clock
     */
    public AcpChatWindow(
            final PluginLocalization localization,
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt,
            final java.util.function.LongSupplier taskClock) {
        this(localization, selectedAgentId, savedCustomCommand, savedInitialPrompt, "", taskClock);
    }

    /**
     * Creates a new {@code AcpChatWindow} instance.
     *
     * @param localization the localization
     * @param selectedAgentId the selected agent id
     * @param savedCustomCommand the saved custom command
     * @param savedInitialPrompt the saved initial prompt
     * @param savedProxyAddress the saved proxy address
     * @param taskClock the task clock
     */
    public AcpChatWindow(
            final PluginLocalization localization,
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt,
            final String savedProxyAddress,
            final java.util.function.LongSupplier taskClock) {
        this(
                localization,
                selectedAgentId,
                savedCustomCommand,
                savedInitialPrompt,
                savedProxyAddress,
                ensureSwingUis(taskClock),
                true);
    }

    private AcpChatWindow(
            final PluginLocalization localization,
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt,
            final String savedProxyAddress,
            final java.util.function.LongSupplier taskClock,
            final boolean ignored) {
        this.taskClock = Objects.requireNonNull(taskClock, "taskClock");
        this.turnMeter = new AcpTurnMeter(this.taskClock);
        this.localization = Objects.requireNonNull(localization, "localization");
        projectAccess = new ProjectAccessSwitch(localization.text(ACCESS_READ), localization.text(ACCESS_WRITE));
        projectAccess.setToolTipText(localization.text(ACCESS_HINT));
        projectAccess.setName("turboism-acp.project-access");
        agentFrame = frame("window.agent-title");
        settingsFrame = frame("window.settings-title");
        configureComponents(selectedAgentId, savedCustomCommand, savedInitialPrompt, savedProxyAddress);
        titleBar = new AcpTitleBar(localization, reloadSession, openSettings);
        configureFrames();
        bindComponentEvents();
        showFailure("status.disconnected");
        rebuildComposerOptions(List.of());
        refreshTheme();
        uiDefaultsListener = event -> {
            if ("lookAndFeel".equals(event.getPropertyName())) {
                installFallbackSwingUis(UIManager.getDefaults());
                if (themeReady && acceptingEvents.get()) {
                    SwingUtilities.invokeLater(this::refreshTheme);
                }
            }
        };
        UIManager.addPropertyChangeListener(uiDefaultsListener);
        themeReady = true;
    }

    private static java.util.function.LongSupplier ensureSwingUis(final java.util.function.LongSupplier taskClock) {
        installFallbackSwingUis(UIManager.getDefaults());
        return Objects.requireNonNull(taskClock, "taskClock");
    }

    /**
     * Handles bind.
     *
     * @param connectAction the connect action
     * @param promptAction the prompt action
     * @param cancelAction the cancel action
     * @param configAction the config action
     * @param newSessionAction the new session action
     * @param selectSessionAction the select session action
     * @param refreshSessionsAction the refresh sessions action
     * @param detectAgentsAction the detect agents action
     * @param authenticateAction the authenticate action
     * @param agentLoginAction the agent login action
     * @param agentLogoutAction the agent logout action
     * @param saveSettingsAction the save settings action
     */
    public void bind(
            final Runnable connectAction,
            final Consumer<String> promptAction,
            final Runnable cancelAction,
            final BiConsumer<String, String> configAction,
            final Runnable newSessionAction,
            final Consumer<String> selectSessionAction,
            final Runnable refreshSessionsAction,
            final Runnable detectAgentsAction,
            final Consumer<String> authenticateAction,
            final Runnable agentLoginAction,
            final Runnable agentLogoutAction,
            final Runnable saveSettingsAction) {
        onConnect = Objects.requireNonNull(connectAction, "connectAction");
        onPrompt = Objects.requireNonNull(promptAction, "promptAction");
        onCancel = Objects.requireNonNull(cancelAction, "cancelAction");
        onConfig = Objects.requireNonNull(configAction, "configAction");
        onNewSession = Objects.requireNonNull(newSessionAction, "newSessionAction");
        onSelectSession = Objects.requireNonNull(selectSessionAction, "selectSessionAction");
        onRefreshSessions = Objects.requireNonNull(refreshSessionsAction, "refreshSessionsAction");
        onDetectAgents = Objects.requireNonNull(detectAgentsAction, "detectAgentsAction");
        onAuthenticate = Objects.requireNonNull(authenticateAction, "authenticateAction");
        onAgentLogin = Objects.requireNonNull(agentLoginAction, "agentLoginAction");
        onAgentLogout = Objects.requireNonNull(agentLogoutAction, "agentLogoutAction");
        onSaveSettings = Objects.requireNonNull(saveSettingsAction, "saveSettingsAction");
    }

    /**
     * Handles bind extended controls.
     *
     * @param selectPermissionModeAction the select permission mode action
     */
    public void bindExtendedControls(final Consumer<AcpChatController.PermissionMode> selectPermissionModeAction) {
        onSelectPermissionMode = Objects.requireNonNull(selectPermissionModeAction, "selectPermissionModeAction");
        extendedControlsBound = true;
        updatePermissionModeSelector();
        rebuildComposerOptions(currentConfigOptions);
    }

    /**
     * Handles bind session deletion.
     *
     * @param deleteSessionAction the delete session action
     */
    public void bindSessionDeletion(final Consumer<String> deleteSessionAction) {
        onDeleteSession = Objects.requireNonNull(deleteSessionAction, "deleteSessionAction");
    }

    /**
     * Handles bind project access.
     *
     * @param access the access
     * @param reload the reload
     */
    public void bindProjectAccess(final AcpProjectAccess access, final Runnable reload) {
        projectAccess.setSelected(access.writable());
        projectAccess.addActionListener(event -> {
            try {
                access.save(projectAccess.isSelected());
            } catch (java.io.IOException | SecurityException failure) {
                projectAccess.setSelected(access.writable());
                appendSystem(localization.text(ACCESS_SAVE_FAILED));
            }
        });
        reloadSession.addActionListener(event -> reload.run());
    }

    /**
     * Handles bind target sdk control.
     *
     * @param selectTargetSdkAction the select target sdk action
     */
    public void bindTargetSdkControl(final Consumer<AcpTargetSdk> selectTargetSdkAction) {
        bindTargetSdkControl(selectTargetSdkAction, () -> {});
    }

    /**
     * Handles bind target sdk control.
     *
     * @param selectTargetSdkAction the select target sdk action
     * @param refreshTargetSdkAction the refresh target sdk action
     */
    public void bindTargetSdkControl(
            final Consumer<AcpTargetSdk> selectTargetSdkAction, final Runnable refreshTargetSdkAction) {
        onSelectTargetSdk = Objects.requireNonNull(selectTargetSdkAction, "selectTargetSdkAction");
        onRefreshTargetSdk = Objects.requireNonNull(refreshTargetSdkAction, "refreshTargetSdkAction");
        targetSdkControlBound = true;
        updateTargetSdkSelector();
        rebuildComposerOptions(currentConfigOptions);
    }

    /**
     * Handles bind guide dismissed.
     *
     * @param dismissedAction the dismissed action
     */
    public void bindGuideDismissed(final Runnable dismissedAction) {
        onGuideDismissed = Objects.requireNonNull(dismissedAction, "dismissedAction");
    }

    /**
     * Binds the callback invoked when the user triggers a turn checkpoint rollback or redo action.
     *
     * @param checkpointAction callback accepting the checkpoint identifier
     */
    public void bindTurnCheckpointAction(final Consumer<String> checkpointAction) {
        onTurnCheckpointAction = Objects.requireNonNull(checkpointAction, "checkpointAction");
    }

    /** Opens or focuses the ACP onboarding guide relative to the visible ACP frame. */
    public void showGuide() {
        final Window anchor =
                agentFrame.isVisible() ? agentFrame : (settingsFrame.isVisible() ? settingsFrame : agentFrame);
        showGuide(anchor);
    }

    /**
     * Handles show guide.
     *
     * @param anchor the anchor
     */
    public void showGuide(final Window anchor) {
        if (!acceptingEvents.get()) return;
        if (guideWindow != null && guideWindow.isShowing()) {
            guideWindow.focus();
            return;
        }
        if (guideWindow != null && guideOwner != anchor) {
            guideWindow.dispose();
            guideWindow = null;
        }
        if (guideWindow == null) {
            guideOwner = anchor;
            guideWindow = new AcpGuideWindow(anchor, localization, onGuideDismissed);
        }
        guideWindow.show();
    }

    /** Test seam: exposes the lazily created onboarding guide window. */
    AcpGuideWindow guideWindowForTesting() {
        return guideWindow;
    }

    /**
     * Handles agent selector.
     *
     * @return the result
     */
    public JComboBox<AgentItem> agentSelector() {
        return agentSelector;
    }

    /**
     * Handles agent id.
     *
     * @return the result
     */
    public String agentId() {
        final Object selected = agentSelector.getSelectedItem();
        return selected instanceof AgentItem item ? item.id() : AcpPluginSettings.defaultAgentId();
    }

    /**
     * Handles custom command.
     *
     * @return the result
     */
    public String customCommand() {
        return customCommand.getText().strip();
    }

    /**
     * Handles initial prompt.
     *
     * @return the result
     */
    public String initialPrompt() {
        return initialPrompt.getText();
    }

    /**
     * Handles proxy address.
     *
     * @return the result
     */
    public String proxyAddress() {
        return proxyAddress.getText().strip();
    }

    JFrame agentFrameForTest() {
        return agentFrame;
    }

    JFrame settingsFrameForTest() {
        return settingsFrame;
    }

    /**
     * Handles claim auto connect.
     *
     * @return the result
     */
    public boolean claimAutoConnect() {
        if (connected || connecting) return false;
        connecting = true;
        setConnectionButtonsEnabled(false);
        return true;
    }

    /**
     * Handles show active project.
     *
     * @param projectName the project name
     */
    public void showActiveProject(final String projectName) {
        if (!acceptingEvents.get()) return;
        titleBar.setActiveProject(projectName);
    }

    /** Handles show agent and front. */
    public void showAgentAndFront() {
        if (targetSdkControlBound) onRefreshTargetSdk.run();
        showAndFront(agentFrame, prompt);
    }

    /** Handles show settings and front. */
    public void showSettingsAndFront() {
        showAndFront(settingsFrame, null);
    }

    /** Handles dispose. */
    public void dispose() {
        if (!acceptingEvents.compareAndSet(true, false)) return;
        UIManager.removePropertyChangeListener(uiDefaultsListener);
        runningToolCount = 0;
        activitySpinnerStep = 0;
        taskbarAttention.stop();
        submitSlot.stopAnimations();
        connectionDot.setPulsing(false);
        settingsConnectionDot.setPulsing(false);
        sessionList.stopAnimations();
        transcript.stopAnimations();
        messageRail.resetHover();
        attachmentStrip.stopAnimations();
        composerTrack.stopAnimations();
        scrollTrack.stop();
        if (composerCard != null) composerCard.stopAnimations();
        if (guideWindow != null) {
            guideWindow.dispose();
            guideWindow = null;
            guideOwner = null;
        }
        agentFrame.dispose();
        settingsFrame.dispose();
        closeSessionCreateProgress();
        if (activePermissionDialog != null) activePermissionDialog.dispose();
        if (activeCustomCommandDialog != null) activeCustomCommandDialog.dispose();
    }

    @Override
    public void showConnecting(final String agentLabel) {
        if (!acceptingEvents.get()) return;
        showCommands(List.of(), false);
        connected = false;
        connecting = true;
        prompting = false;
        configUpdating = false;
        authenticate.setVisible(false);
        showLifecycleStatus("status.connecting", StatusTone.WORKING);
        updateConnectionButtons("button.connecting", false);
        setConversationControls(false, false);
    }

    @Override
    public void showConnected(
            final AcpClient.AcpAgentInfo agentInfo,
            final List<AcpConfigOption> options,
            final boolean durableSessions,
            final AcpClient.McpAttachment mcpAttachment) {
        if (!acceptingEvents.get()) return;
        connected = true;
        connecting = false;
        durableSessionsAvailable = durableSessions;
        prompting = false;
        configUpdating = false;
        authenticate.setVisible(false);
        showConfigOptions(options);
        final String statusText = localization.text("status.connected");
        currentStatusTone = StatusTone.CONNECTED;
        setStatusText(statusText, statusColor(StatusTone.CONNECTED));
        updateConnectionButtons("button.reconnect", true);
        agentLogout.setEnabled(true);
        setConversationControls(true, false);
        final String display = agentInfo.displayName();
        final String connectedMessage =
                display.isBlank() ? statusText : localization.format("transcript.agent-info", display);
        if (recordLifecycleMessage(lastLifecycleMessage, connectedMessage)) {
            lastLifecycleMessage = connectedMessage;
            appendSystem(connectedMessage);
        }
        switch (mcpAttachment) {
            case STDIO -> {}
            case HTTP_READ_ONLY -> appendSystem(localization.text("transcript.mcp-read-only"));
            case NONE -> appendSystem(localization.text("transcript.mcp-unavailable"));
        }
        prompt.requestFocusInWindow();
    }

    @Override
    public void showAuthRequired(final List<AcpAuthMethod> methods) {
        if (!acceptingEvents.get()) return;
        connected = false;
        connecting = false;
        prompting = false;
        configUpdating = false;
        authMethods = List.copyOf(Objects.requireNonNullElse(methods, List.of()));
        authenticate.setText(localization.text("button.sign-in"));
        authenticate.setVisible(!authMethods.isEmpty());
        showLifecycleStatus("status.auth-required", StatusTone.WORKING);
        updateConnectionButtons("button.reconnect", true);
        agentLogout.setEnabled(false);
        setConversationControls(false, false);
        appendSystem(localization.text("transcript.auth-required"));
    }

    @Override
    public void showConfigOptions(final List<AcpConfigOption> options) {
        if (!acceptingEvents.get()) return;
        currentConfigOptions = List.copyOf(Objects.requireNonNullElse(options, List.of()));
        configUpdating = false;
        applyingOptions = true;
        try {
            rebuildComposerOptions(currentConfigOptions);
        } finally {
            applyingOptions = false;
        }
    }

    @Override
    public void showConfigUpdating(final String optionId) {
        if (!acceptingEvents.get()) return;
        configUpdating = true;
        composerOptionButtons.values().forEach(button -> button.setEnabled(false));
    }

    @Override
    public void showConfigFailure(final String optionId, final List<AcpConfigOption> confirmedOptions) {
        if (!acceptingEvents.get()) return;
        configUpdating = false;
        applyingOptions = false;
        showConfigOptions(confirmedOptions);
        if (prompting) {
            appendError(localization.text("status.config-failed"));
            setConversationControls(connected, true);
        } else {
            showSessionFailure("status.config-failed");
        }
    }

    @Override
    public void showSessions(
            final List<AcpSessionSummary> available, final String activeSessionId, final boolean durableSessions) {
        if (!acceptingEvents.get()) return;
        durableSessionsAvailable = durableSessions;
        final Map<String, AcpSessionSummary> unique = new LinkedHashMap<>();
        for (AcpSessionSummary summary : available) unique.putIfAbsent(summary.sessionId(), summary);
        if (activeSessionId != null && !unique.containsKey(activeSessionId)) {
            unique.put(activeSessionId, new AcpSessionSummary(activeSessionId, "unknown"));
        }
        applyingSessions = true;
        try {
            int row = 0;
            SessionItem selected = null;
            for (AcpSessionSummary summary : unique.values()) {
                final SessionItem previous = sessionDisplay.get(summary.sessionId());
                final String fallback = localization.format("session.label", row + 1);
                final String relative = relativeSessionTime(summary.updatedAt());
                final String date = relative.isBlank() && previous != null ? previous.dateTime() : relative;
                final String absolute = sessionDateTime(summary.updatedAt(), ZoneId.systemDefault());
                final SessionItem item = new SessionItem(
                        summary.sessionId(),
                        summary.title().isBlank() ? fallback : summary.title(),
                        date,
                        summary.model(),
                        absolute);
                sessionDisplay.put(item.sessionId(), item);
                if (row == sessions.size()) sessions.addElement(item);
                else if (!item.equals(sessions.get(row))) sessions.set(row, item);
                row++;
                if (item.sessionId().equals(activeSessionId)) selected = item;
            }
            if (row < sessions.size()) sessions.removeRange(row, sessions.size() - 1);
            sessionDisplay.keySet().retainAll(unique.keySet());
            if (!Objects.equals(selected, sessionList.getSelectedValue())) sessionList.setSelectedValue(selected, true);
        } finally {
            applyingSessions = false;
        }
        setConversationControls(connected, prompting || dispatchingFollowUp);
    }

    @Override
    public void showDetectionResults(final Map<String, AgentAvailability.Detection> results) {
        if (acceptingEvents.get()) detectionResults = Map.copyOf(results);
    }

    @Override
    public void showDetectedAgents(final Map<String, String> detected) {
        if (!acceptingEvents.get()) return;
        detectedPaths = Map.copyOf(Objects.requireNonNullElse(detected, Map.of()));
        final String previous = agentId();
        applyingAgents = true;
        try {
            agentSelector.removeAllItems();
            for (AgentProfile profile : AgentCatalog.profiles()) {
                if (!detectedPaths.getOrDefault(profile.id(), "").isBlank()
                        || (detectionResults.containsKey(profile.id())
                                && detectionResults.get(profile.id()).executable() != null))
                    agentSelector.addItem(new AgentItem(profile.id(), null));
            }
            agentSelector.addItem(CUSTOM_ITEM);
            selectAgentItem(previous);
        } finally {
            applyingAgents = false;
        }
        agentSelector.repaint();
        updateAgentDetail();
        final String completed = localization.text("status.detection-complete");
        settingsStatus.setText(completed);
        settingsStatus.setToolTipText(completed);
    }

    @Override
    public boolean isUserSelectionDirty() {
        return userSelectionDirty;
    }

    @Override
    public void showAgentSelected(final String agentId) {
        if (!acceptingEvents.get() || userSelectionDirty) return;
        selectAgentItem(agentId);
        updateAgentDetail();
    }

    @Override
    public void showHistory(List<ConversationHistory.Message> rows, String agent) {
        if (!acceptingEvents.get()) return;
        localHistory = true;
        replyAgent = agent;
        if (rows.isEmpty()) return;
        replayingHistory = true;
        try {
            for (var row : rows) {
                switch (row.role()) {
                    case ConversationHistory.TOOL -> appendTool(row.call(), row.text(), row.kind(), row.status());
                    case ConversationHistory.UPDATE -> updateTool(row.call(), row.status(), row.text());
                    case ConversationHistory.SWITCH -> {
                        final var entry = new TranscriptEntry(
                                Sender.SYSTEM,
                                "",
                                "",
                                "",
                                new StringBuilder(
                                        localization.format("transcript.harness-switched", row.text(), row.agent())),
                                sessionDateTime(row.time(), ZoneId.systemDefault()));
                        transcriptEntries.add(entry);
                        transcriptChars += entry.weight();
                    }
                    case ConversationHistory.CHECKPOINT -> {
                        if (row.checkpointSteps() > 0) {
                            final var entry = new TranscriptEntry(
                                    Sender.SYSTEM,
                                    "",
                                    "",
                                    "",
                                    new StringBuilder(),
                                    sessionDateTime(row.time(), ZoneId.systemDefault()));
                            entry.checkpoint =
                                    TurnCheckpointState.historical(row.checkpointSteps(), row.checkpointLabels());
                            transcriptEntries.add(entry);
                            transcriptChars += entry.weight();
                        }
                    }
                    default -> {
                        if (ConversationHistory.ATTACHMENT.equals(row.role())
                                && AcpToolImageLabel.isToolImageLabel(row.text())) {
                            final String key = AcpToolImageLabel.toolId(row.text());
                            final var source = tools.get(row.call());
                            if (source != null) source.missingPreview = true;
                            else if (!key.isEmpty()) {
                                tools.values().stream()
                                        .filter(tool -> tool.id.endsWith(key))
                                        .reduce((first, last) -> last)
                                        .ifPresent(tool -> tool.missingPreview = true);
                            }
                            continue;
                        }
                        final boolean firstAttachment = ConversationHistory.USER_ATTACHMENT.equals(row.role());
                        final boolean attachment = firstAttachment || ConversationHistory.ATTACHMENT.equals(row.role());
                        final Sender sender = firstAttachment
                                ? Sender.USER
                                : attachment
                                        ? Sender.SYSTEM
                                        : ConversationHistory.USER.equals(row.role()) ? Sender.USER : Sender.AGENT;
                        final String body =
                                attachment ? localization.format(ATTACHMENT_REFERENCE, row.text()) : row.text();
                        final String timestamp = sessionDateTime(row.time(), ZoneId.systemDefault());
                        final var entry = new TranscriptEntry(
                                sender,
                                "",
                                "",
                                "",
                                new StringBuilder(body),
                                sender == Sender.AGENT ? row.agent() + AGENT_SEPARATOR + timestamp : timestamp);
                        entry.attachment = firstAttachment;
                        if (row.checkpointSteps() > 0) {
                            entry.checkpoint =
                                    TurnCheckpointState.historical(row.checkpointSteps(), row.checkpointLabels());
                        }
                        transcriptEntries.add(entry);
                        transcriptChars += entry.weight();
                    }
                }
            }
        } finally {
            replayingHistory = false;
        }
        trimTranscript();
        renderTranscript();
        scheduleScrollToBottom(true, true);
    }

    @Override
    public void animateSessionSwitch() {
        if (acceptingEvents.get()) transcript.triggerPaneFade();
    }

    @Override
    public void showSessionCreating(final boolean creating) {
        if (!acceptingEvents.get()) return;
        creatingSession = creating;
        if (creating) {
            newSession.setEnabled(false);
            if (sessionCreateProgress == null && agentFrame.isShowing()) {
                sessionCreateProgress = new TurboismProgressDialog(
                        localization.text(NEW_SESSION_TITLE_KEY), localization.text(SESSION_CREATING_STATUS_KEY));
                sessionCreateProgress.show(agentFrame);
            }
            return;
        }
        closeSessionCreateProgress();
        newSession.setEnabled(connected && !prompting);
    }

    private void closeSessionCreateProgress() {
        final TurboismProgressDialog active = sessionCreateProgress;
        sessionCreateProgress = null;
        if (active != null) active.close();
    }

    @Override
    public void clearTranscript() {
        if (!acceptingEvents.get()) return;
        restoreFollowUps();
        if (recalledPrompt != null) {
            if (prompt.getText().contentEquals(recalledPrompt.content)) prompt.setText(promptDraft);
            resetPromptHistory();
        }
        cancelAutoScroll();
        runningToolCount = 0;
        activitySpinnerStep = 0;
        readingHistory = false;
        transcriptEntries.clear();
        attachmentStartsTurn = false;
        messageRail.resetHover();
        tools.clear();
        transcriptChars = 0;
        transcript.setText("");
        transcriptScroll.repaint();
        planTracker.clear();
        turnMeter.reset();
        refreshTodoPill();
        refreshTpsPill();
    }

    @Override
    public void showPrompting() {
        if (!acceptingEvents.get()) return;
        if (dispatchingFollowUp) {
            followUps.removeFirst();
            dispatchingFollowUp = false;
        }
        stopIntent = StopIntent.NONE;
        if (!prompting) {
            taskStartedNanos = taskClock.getAsLong();
            taskElapsedSeconds = 0;
            turnMeter.startTurn();
        }
        prompting = true;
        taskState = WORKING_STATE;
        taskError = "";
        taskbarAttention.stop();
        if (submittedPrompt != null && prompt.getText().strip().equals(submittedPrompt)) {
            prompt.setText("");
        }
        if (submittedPrompt != null) {
            resetPromptHistory();
            pendingAttachments.clear();
            attachmentPreviews.clear();
            refreshAttachmentStrip();
        }
        submittedPrompt = null;
        refreshTaskStatus();
        setConversationControls(true, true);
    }

    @Override
    public void showPromptComplete(final String stopReason) {
        if (!acceptingEvents.get()) return;
        final long elapsedMillis = taskState.equals(WORKING_STATE) ? elapsedTaskMillis() : -1L;
        prompting = false;
        finishTask("complete", "");
        stampLatestAgentTimestamp(elapsedMillis);
        final boolean resume =
                switch (stopIntent) {
                    case NONE -> NORMAL_TURN_END.equals(stopReason);
                    case STOP -> false;
                    case REPLACE -> CANCELLED_TURN.equals(stopReason) || NORMAL_TURN_END.equals(stopReason);
                };
        stopIntent = StopIntent.NONE;
        if (connected && resume && !followUps.isEmpty()) {
            dispatchingFollowUp = true;
            setConversationControls(true, true);
            onPrompt.accept(followUps.getFirst());
            return;
        }
        setConversationControls(connected, false);
        prompt.requestFocusInWindow();
        taskbarAttention.request(agentFrame);
    }

    @Override
    public void showFailure(final String localizationKey) {
        if (!acceptingEvents.get()) return;
        final boolean wasWorking = taskState.equals(WORKING_STATE);
        connected = false;
        connecting = false;
        durableSessionsAvailable = false;
        prompting = false;
        configUpdating = false;
        authMethods = List.of();
        authenticate.setVisible(false);
        final long elapsed = elapsedTaskSeconds();
        final String text = localization.text(localizationKey);
        currentStatusTone = StatusTone.ERROR;
        setStatusText(text, statusColor(StatusTone.ERROR));
        if (recordLifecycleMessage(lastLifecycleMessage, text)) {
            lastLifecycleMessage = text;
            if ("status.disconnected".equals(localizationKey)) {
                appendSystem(text);
            } else {
                appendError(text);
            }
        }
        if (wasWorking) {
            taskElapsedSeconds = elapsed;
            finishTask("failed", "");
        }
        updateConnectionButtons("button.connect", true);
        agentLogout.setEnabled(false);
        setConversationControls(false, false);
    }

    @Override
    public void showSessionFailure(final String localizationKey) {
        if (!acceptingEvents.get()) return;
        showSessionFailure(localizationKey, "");
    }

    @Override
    public void showSessionFailure(final String localizationKey, final String details) {
        if (!acceptingEvents.get()) return;
        prompting = false;
        final String summary = localization.text(localizationKey);
        final String errorText = details == null || details.isBlank() ? summary : summary + "\n" + details;
        appendError(errorText);
        if (!taskState.equals(WORKING_STATE)) taskElapsedSeconds = 0;
        finishTask("failed", "");
        setConnectionButtonsEnabled(true);
        setConversationControls(connected, false);
    }

    @Override
    public void showDisconnected() {
        if (!acceptingEvents.get()) return;
        connected = false;
        connecting = false;
        prompting = false;
        configUpdating = false;
        showLifecycleStatus("status.disconnected", StatusTone.WORKING);
        updateConnectionButtons("button.connect", true);
        agentLogout.setEnabled(false);
        setConversationControls(false, false);
    }

    @Override
    public void showSettingsSaved() {
        if (!acceptingEvents.get()) return;
        final String savedText = localization.text("status.settings-saved");
        settingsStatus.setText(savedText);
        settingsStatus.setToolTipText(savedText);
    }

    @Override
    public void appendUser(final String text) {
        readingHistory = false;
        attachmentStartsTurn = text == null || text.isEmpty();
        appendEntry(Sender.USER, null, null, null, text, false);
        scheduleScrollToBottom(true, true);
    }

    @Override
    public void appendAgent(final String text) {
        if (!acceptingEvents.get() || text == null || text.isEmpty()) return;
        turnMeter.recordOutputChars(text.length());
        refreshTaskStatus();
        appendEntry(Sender.AGENT, null, null, null, text, true);
        if (transcriptEntries.isEmpty()) return;
        loadMarkdownImages(transcriptEntries.get(transcriptEntries.size() - 1));
    }

    @Override
    public void appendThinking(final String text) {
        if (text != null && !text.isEmpty()) {
            turnMeter.recordOutputChars(text.length());
            refreshTaskStatus();
        }
        appendEntry(Sender.THINKING, null, null, null, text, true);
    }

    @Override
    public void appendTool(final String toolCallId, final String title, final String kind, final String status) {
        if (!acceptingEvents.get()) return;
        final String id = Objects.requireNonNullElse(toolCallId, "");
        final boolean stickToBottom = isNearBottom();
        final TranscriptEntry started = tools.get(id);
        if (started != null) {
            // Every call owns exactly one transcript row, so a later announcement refreshes it.
            transcriptChars -= started.weight();
            started.title = preferToolTitle(started.title, boundedToolMetadata(title), started.id);
            started.kind = preferToolKind(started.kind, boundedToolMetadata(kind));
            if (status != null && !status.isBlank()) updateToolStatus(started, status);
            if (isToolRunningStatus(started.toolStatus)) advanceActivitySpinnerPhase();
            transcriptChars += started.weight();
            refreshToolEntry(started, stickToBottom);
            refreshTaskStatus();
            return;
        }
        final TranscriptEntry entry = new TranscriptEntry(
                Sender.TOOL, id, boundedToolMetadata(title), boundedToolMetadata(kind), new StringBuilder());
        updateToolStatus(entry, status);
        if (isToolRunningStatus(entry.toolStatus)) advanceActivitySpinnerPhase();
        transcriptEntries.add(entry);
        transcriptChars += entry.weight();
        if (!id.isBlank()) tools.put(id, entry);
        refreshToolEntry(entry, stickToBottom);
        refreshTaskStatus();
    }

    @Override
    public void updateTool(final String toolCallId, final String status, final String content) {
        if (!acceptingEvents.get()) return;
        final String exactToolCallId = Objects.requireNonNullElse(toolCallId, "");
        TranscriptEntry entry = tools.get(exactToolCallId);
        boolean created = false;
        if (entry == null) {
            appendTool(exactToolCallId, exactToolCallId, UNKNOWN_TOOL_KIND, status);
            entry = transcriptEntries.get(transcriptEntries.size() - 1);
            created = true;
        }
        final boolean stickToBottom = isNearBottom();
        transcriptChars -= entry.weight();
        if (!created && status != null && !status.isBlank()) updateToolStatus(entry, status);
        // ACP tool updates are partial: status-only updates must retain the existing output.
        if (content != null && !content.isEmpty()) {
            entry.content.setLength(0);
            entry.content.append(boundedDetailPreview(content));
        }
        if (!created && isToolRunningStatus(entry.toolStatus)) advanceActivitySpinnerPhase();
        transcriptChars += entry.weight();
        refreshToolEntry(entry, stickToBottom);
        refreshTaskStatus();
    }

    @Override
    public void updateToolInput(final String toolCallId, final String input) {
        if (!acceptingEvents.get()) return;
        final TranscriptEntry entry = tools.get(toolCallId);
        if (entry == null) return;
        final boolean stickToBottom = isNearBottom();
        transcriptChars -= entry.weight();
        entry.input = boundedDetailPreview(input);
        if (isToolRunningStatus(entry.toolStatus)) advanceActivitySpinnerPhase();
        transcriptChars += entry.weight();
        if (!entry.input.isEmpty()) {
            turnMeter.recordOutputChars(input.length());
            refreshTaskStatus();
            if (planTracker.observeToolInput(entry.title, input)) {
                refreshTodoPill();
            }
        }
        refreshToolEntry(entry, stickToBottom);
    }

    private void refreshToolEntry(final TranscriptEntry entry, final boolean stickToBottom) {
        if (replayingHistory) return;
        final int entryIndex = transcriptEntries.lastIndexOf(entry);
        if (trimTranscript() || entryIndex < 0) {
            renderTranscript();
        } else {
            updateActivityGroupAt(entryIndex);
        }
        scheduleScrollToBottom(stickToBottom);
    }

    /** Keeps the row label of an announced call while replacing an identifier-only placeholder. */
    private static String preferToolTitle(final String current, final String incoming, final String id) {
        if (incoming.isBlank()) return current;
        if (current.isBlank() || current.equals(id)) return incoming;
        return current;
    }

    /** Keeps the first ACP kind because the summary counts commands by it and never revises counts. */
    private static String preferToolKind(final String current, final String incoming) {
        if (current.isBlank() || current.equals(UNKNOWN_TOOL_KIND)) return incoming;
        return current;
    }

    @Override
    public void showPlan(final List<AcpPlanTracker.Item> items) {
        if (!acceptingEvents.get()) return;
        if (planTracker.applyPlanEntries(Objects.requireNonNullElse(items, List.of()))) {
            refreshTodoPill();
        }
    }

    @Override
    public void recordUsageTokens(final long outputTokens) {
        if (!acceptingEvents.get() || outputTokens <= 0L) return;
        turnMeter.recordUsageOutputTokens(outputTokens);
        refreshTaskStatus();
    }

    @Override
    public void onPermissionWaitChanged(final boolean waiting) {
        if (!acceptingEvents.get()) return;
        if (waiting) turnMeter.beginUserWait();
        else turnMeter.endUserWait();
        refreshTaskStatus();
    }

    @Override
    public void showPermissionMode(final AcpChatController.PermissionMode mode) {
        if (!acceptingEvents.get() || mode == null) return;
        permissionMode = mode;
        updatePermissionModeSelector();
        rebuildComposerOptions(currentConfigOptions);
    }

    @Override
    public void showTargetSdk(final AcpTargetSdk sdk) {
        showTargetSdk(sdk, targetSdkChoices);
    }

    @Override
    public void showTargetSdk(final AcpTargetSdk sdk, final List<AcpTargetSdk> availableChoices) {
        if (!acceptingEvents.get() || sdk == null) return;
        final List<AcpTargetSdk> nextChoices = availableChoices == null || availableChoices.isEmpty()
                ? List.of(AcpTargetSdk.values())
                : List.copyOf(availableChoices);
        if (sdk == targetSdk && Objects.equals(nextChoices, targetSdkChoices)) {
            return;
        }
        targetSdk = sdk;
        targetSdkChoices = nextChoices;
        updateTargetSdkSelector();
        rebuildComposerOptions(currentConfigOptions);
    }

    @Override
    public AcpListener.PermissionDecision requestPermission(final AcpListener.PermissionRequest request) {
        if (!acceptingEvents.get() || request.cancellation().isCancelled())
            return AcpListener.PermissionDecision.CANCELLED;
        if (SwingUtilities.isEventDispatchThread()) return permissionDialog(request);
        final AtomicReference<AcpListener.PermissionDecision> decision =
                new AtomicReference<>(AcpListener.PermissionDecision.CANCELLED);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                decision.set(permissionDialog(request));
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                request.cancellation().cancel();
                return AcpListener.PermissionDecision.CANCELLED;
            }
        } catch (InterruptedException interrupted) {
            request.cancellation().cancel();
            Thread.currentThread().interrupt();
            return AcpListener.PermissionDecision.CANCELLED;
        }
        return request.cancellation().isCancelled() ? AcpListener.PermissionDecision.CANCELLED : decision.get();
    }

    @Override
    public AcpQuestion.Response requestQuestion(final AcpQuestion.Request request) {
        if (!acceptingEvents.get() || request == null || request.cancellation().isCancelled()) {
            return AcpQuestion.Response.CANCELLED;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            showAgentAndFront();
            taskbarAttention.request(agentFrame);
            return AcpQuestionDialog.show(agentFrame, localization, request);
        }
        final AtomicReference<AcpQuestion.Response> response = new AtomicReference<>(AcpQuestion.Response.CANCELLED);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (acceptingEvents.get() && !request.cancellation().isCancelled()) {
                    showAgentAndFront();
                    taskbarAttention.request(agentFrame);
                    response.set(AcpQuestionDialog.show(agentFrame, localization, request));
                }
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                request.cancellation().cancel();
                return AcpQuestion.Response.CANCELLED;
            }
        } catch (InterruptedException interrupted) {
            request.cancellation().cancel();
            Thread.currentThread().interrupt();
            return AcpQuestion.Response.CANCELLED;
        }
        return request.cancellation().isCancelled() ? AcpQuestion.Response.CANCELLED : response.get();
    }

    @Override
    public boolean confirmCustomCommand(final String command) {
        if (!acceptingEvents.get() || command == null || command.isBlank()) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            return confirmCustomCommandDialog(command);
        }
        final AtomicBoolean approved = new AtomicBoolean(false);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (acceptingEvents.get()) {
                    approved.set(confirmCustomCommandDialog(command));
                }
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                return false;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        return approved.get();
    }

    JFrame resolveCustomCommandDialogOwner() {
        return resolveCustomCommandDialogOwner(
                settingsFrame.isVisible(), settingsFrame.isActive(), agentFrame.isVisible());
    }

    JFrame resolveCustomCommandDialogOwner(
            final boolean settingsVisible, final boolean settingsActive, final boolean agentVisible) {
        return settingsVisible && (settingsActive || !agentVisible) ? settingsFrame : agentFrame;
    }

    private boolean confirmCustomCommandDialog(final String command) {
        final JFrame owner = resolveCustomCommandDialogOwner();
        if (owner == settingsFrame) {
            showAndFront(settingsFrame, null);
        } else {
            showAgentAndFront();
        }
        taskbarAttention.request(owner);
        final AtomicBoolean approved = new AtomicBoolean(false);
        final JDialog dialog = createCustomCommandDialog(owner, command, approved);
        if (dialog == null) return false;
        activeCustomCommandDialog = dialog;
        try {
            dialog.setVisible(true);
            return approved.get();
        } finally {
            activeCustomCommandDialog = null;
            dialog.dispose();
        }
    }

    JDialog createCustomCommandDialog(final JFrame owner, final String command, final AtomicBoolean approved) {
        final String title = localization.text("confirm.custom-command.title");
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) return null;
        dialog.setName("turboism-acp.confirm-custom-command");
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setMinimumSize(new Dimension(CUSTOM_COMMAND_DIALOG_MINIMUM));

        final String displayCommand = sanitizeCustomCommandForDialog(command);
        final JPanel body = new JPanel();
        body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(16, 18, 10, 18));

        final JLabel introLabel = new JLabel(localization.text("confirm.custom-command.intro"));
        introLabel.setName("turboism-acp.confirm-custom-command.intro");
        introLabel.putClientProperty("html.disable", true);
        introLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(introLabel);

        body.add(javax.swing.Box.createVerticalStrut(10));

        final JTextArea commandArea = new JTextArea(displayCommand);
        commandArea.setName("turboism-acp.confirm-custom-command.command");
        commandArea.setEditable(false);
        commandArea.setLineWrap(true);
        commandArea.setWrapStyleWord(false);
        commandArea.setFont(new Font(
                Font.MONOSPACED, Font.PLAIN, Math.max(11, commandArea.getFont().getSize() - 1)));
        commandArea.setMargin(new Insets(8, 8, 8, 8));
        commandArea.setCaretPosition(0);

        final JScrollPane commandScroll = new JScrollPane(
                commandArea, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        commandScroll.setName("turboism-acp.confirm-custom-command.scroll");
        commandScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        commandScroll.setBorder(AcpThemeControls.dynamicLineBorder());
        AcpThemeControls.configureScrollPane(commandScroll, true);
        commandScroll.setPreferredSize(new Dimension(CUSTOM_COMMAND_SCROLL_WIDTH, CUSTOM_COMMAND_SCROLL_HEIGHT));
        body.add(commandScroll);

        body.add(javax.swing.Box.createVerticalStrut(10));

        final JLabel questionLabel = new JLabel(localization.text("confirm.custom-command.question"));
        questionLabel.setName("turboism-acp.confirm-custom-command.question");
        questionLabel.putClientProperty("html.disable", true);
        questionLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(questionLabel);

        final JButton cancelButton = new JButton(localization.text("confirm.custom-command.cancel"));
        cancelButton.setName("turboism-acp.confirm-custom-command.cancel");
        AcpThemeControls.styleButton(cancelButton, AcpThemeControls.ButtonVariant.SECONDARY);
        cancelButton.addActionListener(ignored -> dialog.dispose());

        final JButton confirmButton = new JButton(localization.text("confirm.custom-command.confirm"));
        confirmButton.setName("turboism-acp.confirm-custom-command.confirm");
        AcpThemeControls.styleButton(confirmButton, AcpThemeControls.ButtonVariant.PRIMARY);
        confirmButton.addActionListener(ignored -> {
            approved.set(true);
            dialog.dispose();
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        buttons.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
        buttons.add(cancelButton);
        buttons.add(confirmButton);

        final JPanel content = new JPanel(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (themeReady) SwingUtilities.invokeLater(() -> applyThemeTree(this));
            }
        };
        content.add(body, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        applyThemeTree(content);

        dialog.getRootPane()
                .registerKeyboardAction(
                        ignored -> dialog.dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(cancelButton);
        dialog.pack();
        ensureMinimumSize(dialog, new Dimension(CUSTOM_COMMAND_DIALOG_MINIMUM));
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    static String sanitizeCustomCommandForDialog(final String command) {
        final StringBuilder sanitized = new StringBuilder(command.length());
        for (int i = 0; i < command.length(); i++) {
            final char ch = command.charAt(i);
            if (ch == '\r') {
                sanitized.append("\\r");
            } else if (ch == '\n') {
                sanitized.append("\\n");
            } else if (ch == '\t') {
                sanitized.append("\\t");
            } else if (Character.isISOControl(ch)) {
                sanitized.append(String.format("\\u%04x", (int) ch));
            } else {
                sanitized.append(ch);
            }
        }
        return sanitized.toString();
    }

    @Override
    public void showTurnCheckpoint(final TurnCheckpointState checkpoint) {
        if (!acceptingEvents.get() || checkpoint == null) return;
        for (int index = transcriptEntries.size() - 1; index >= 0; index--) {
            final TranscriptEntry entry = transcriptEntries.get(index);
            if (entry.sender == Sender.USER) break;
            if (entry.sender == Sender.AGENT && !entry.attachment) {
                entry.checkpoint = checkpoint;
                replaceRenderedEntry(entry, entry.renderedLength);
                return;
            }
        }
        final TranscriptEntry entry = new TranscriptEntry(Sender.SYSTEM, "", "", "", new StringBuilder());
        entry.checkpoint = checkpoint;
        transcriptEntries.add(entry);
        transcriptChars += entry.weight();
        final StyledDocument document = transcript.getStyledDocument();
        try {
            renderEntry(document, entry, document.getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        }
    }

    @Override
    public void updateTurnCheckpoints(final List<TurnCheckpointState> checkpoints) {
        if (!acceptingEvents.get() || checkpoints == null || checkpoints.isEmpty()) return;
        final Map<String, TurnCheckpointState> byId = new LinkedHashMap<>();
        for (TurnCheckpointState state : checkpoints) {
            if (state != null && !state.id().isEmpty()) {
                byId.put(state.id(), state);
            }
        }
        if (byId.isEmpty()) return;
        final javax.swing.JScrollBar vBar = transcriptScroll.getVerticalScrollBar();
        final int scrollValue = vBar != null ? vBar.getValue() : 0;
        for (TranscriptEntry entry : transcriptEntries) {
            if (entry.checkpoint == null || entry.checkpoint.id().isEmpty()) continue;
            final TurnCheckpointState updated = byId.get(entry.checkpoint.id());
            if (updated != null && !updated.equals(entry.checkpoint)) {
                entry.checkpoint = updated;
                replaceRenderedEntry(entry, entry.renderedLength);
            }
        }
        if (vBar != null) {
            vBar.setValue(Math.min(scrollValue, vBar.getMaximum()));
        }
    }

    @Override
    public void showCheckpointFeedback(final String localizationKey, final boolean error) {
        if (!acceptingEvents.get() || localizationKey == null || localizationKey.isBlank()) return;
        final String message = localization.text(localizationKey);
        agentStatus.setText(message);
        agentStatus.setToolTipText(message);
        if (error) {
            appendSystem(message);
        }
    }

    @Override
    public void confirmCheckpointRollbackAsync(final TurnCheckpointState checkpoint, final Consumer<Boolean> onResult) {
        if (onResult == null) {
            return;
        }
        if (!acceptingEvents.get() || checkpoint == null) {
            onResult.accept(false);
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            onResult.accept(confirmCheckpointRollbackDialog(checkpoint));
            return;
        }
        SwingUtilities.invokeLater(
                () -> onResult.accept(acceptingEvents.get() && confirmCheckpointRollbackDialog(checkpoint)));
    }

    @Override
    public boolean confirmCheckpointRollback(final TurnCheckpointState checkpoint) {
        if (!acceptingEvents.get() || checkpoint == null) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            return confirmCheckpointRollbackDialog(checkpoint);
        }
        final AtomicBoolean approved = new AtomicBoolean(false);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (acceptingEvents.get()) {
                    approved.set(confirmCheckpointRollbackDialog(checkpoint));
                }
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                return false;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        return approved.get();
    }

    private boolean confirmCheckpointRollbackDialog(final TurnCheckpointState checkpoint) {
        showAgentAndFront();
        taskbarAttention.request(agentFrame);
        final String title = localization.text("confirm.checkpoint-rollback.title");
        final String message = localization.format(
                "confirm.checkpoint-rollback.message", checkpoint.stepCount(), checkpoint.subsequentSteps());
        final String confirmLabel = localization.text("confirm.checkpoint-rollback.confirm");
        final String cancelLabel = localization.text("confirm.checkpoint-rollback.cancel");
        final Object[] options = {confirmLabel, cancelLabel};
        final int choice = JOptionPane.showOptionDialog(
                agentFrame,
                message,
                title,
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                cancelLabel);
        return choice == 0;
    }

    private void configureComponents(
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt,
            final String savedProxyAddress) {
        agentSelector.setName("turboism-acp.agent-selector");
        customCommand.setName("turboism-acp.custom-command");
        proxyAddress.setName("turboism-acp.proxy-address");
        connect.setName("turboism-acp.connect");
        quickConnect.setName("turboism-acp.quick-connect");
        detectAgents.setName("turboism-acp.detect-agents");
        agentLogin.setName("turboism-acp.agent-login");
        agentLogout.setName("turboism-acp.agent-logout");
        agentDetection.setName("turboism-acp.agent-detection");
        agentHint.setName("turboism-acp.agent-hint");
        authenticate.setName("turboism-acp.authenticate");
        initialPrompt.setName("turboism-acp.initial-prompt");
        settingsGuide.setName(NAME_SETTINGS_GUIDE);
        saveSettings.setName("turboism-acp.save-settings");
        settingsStatus.setName("turboism-acp.settings-status");
        sessionList.setName("turboism-acp.sessions");
        newSession.setName("turboism-acp.new-session");
        openGuide.setName(NAME_OPEN_GUIDE);
        openSettings.setName("turboism-acp.open-settings");
        transcript.setName("turboism-acp.transcript");
        prompt.setName("turboism-acp.prompt");
        send.setName("turboism-acp.send");
        cancel.setName("turboism-acp.cancel");
        agentStatus.setName("turboism-acp.status");
        attach.setName("turboism-acp.attach");
        attach.setIcon(AcpIcons.icon(AcpIcons.Kind.ATTACH));
        configureCompactButton(attach);
        attach.setToolTipText(localization.text("button.attach"));
        attach.getAccessibleContext().setAccessibleName(localization.text("button.attach"));
        attachmentStrip.setOpaque(false);
        attachmentStrip.setVisible(false);
        attachmentStrip.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(final java.awt.event.ComponentEvent event) {
                attachmentStrip.revalidate();
            }
        });

        for (AgentProfile profile : AgentCatalog.profiles()) {
            agentSelector.addItem(new AgentItem(profile.id(), null));
        }
        agentSelector.addItem(CUSTOM_ITEM);
        agentSelector.setRenderer(new DefaultListCellRenderer() {
            private boolean detected;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                detected = false;
                if (value instanceof AgentItem item) {
                    setText(agentName(item));
                    setIcon(AcpAgentIcons.icon(item.id()));
                    // The closed combo shows the status label instead, so only list rows carry the mark.
                    detected = index >= 0 && isDetectedAgent(item);
                }
                return this;
            }

            @Override
            protected void paintComponent(final java.awt.Graphics graphics) {
                super.paintComponent(graphics);
                if (!detected) return;
                final java.awt.Graphics2D g = (java.awt.Graphics2D) graphics.create();
                try {
                    g.setRenderingHint(
                            java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                            java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g.setFont(getFont());
                    g.setColor(AcpChatTheme.success());
                    final java.awt.FontMetrics metrics = g.getFontMetrics();
                    final int x =
                            getWidth() - getInsets().right - DETECTED_GLYPH_INSET - metrics.stringWidth(DETECTED_GLYPH);
                    final int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                    g.drawString(DETECTED_GLYPH, x, y);
                } finally {
                    g.dispose();
                }
            }
        });
        selectAgentItem(Objects.requireNonNullElse(selectedAgentId, ""));

        connect.setText(localization.text("button.connect"));
        quickConnect.setText(localization.text("button.connect"));
        for (final JLabel status : List.of(quickConnecting, settingsConnecting)) {
            status.setText(localization.text("button.connecting"));
            AcpThemeControls.styleMutedLabel(status);
            status.setVisible(false);
        }
        detectAgents.setText(localization.text("button.detect-agents"));
        agentLogin.setText(localization.text("button.agent-login"));
        agentLogout.setText(localization.text("button.agent-logout"));
        authenticate.setText(localization.text("button.sign-in"));
        authenticate.setVisible(false);
        for (JButton button : List.of(send, cancel)) {
            button.setText("");
            button.setBorder(BorderFactory.createEmptyBorder());
            button.setContentAreaFilled(false);
            button.setPreferredSize(new Dimension(36, 36));
        }
        send.setIcon(AcpComposerPanel.submitIcon(false));
        configureCompactButton(waitToSend);
        configureCompactButton(sendNow);
        waitToSend.setText(localization.text(WAIT_LABEL));
        sendNow.setText(localization.text(IMMEDIATE_LABEL));
        sendNow.setToolTipText(localization.text(IMMEDIATE_HINT));
        waitToSend.setVisible(false);
        sendNow.setVisible(false);
        cancel.setIcon(AcpComposerPanel.submitIcon(true));
        send.setToolTipText(localization.text("button.send"));
        cancel.setToolTipText(localization.text("button.stop"));
        send.getAccessibleContext().setAccessibleName(localization.text("button.send"));
        cancel.getAccessibleContext().setAccessibleName(localization.text("button.stop"));
        composerAgent.setName("turboism-acp.composer-agent");
        composerAgent.putClientProperty(AcpComposerPanel.CARET_PROPERTY, Boolean.TRUE);
        configureCompactButton(composerAgent);
        composerPermissionMode.setName("turboism-acp.composer-permission-mode");
        composerPermissionMode.putClientProperty(AcpComposerPanel.CARET_PROPERTY, Boolean.TRUE);
        configureCompactButton(composerPermissionMode);
        composerTargetSdk.setName("turboism-acp.composer-target-sdk");
        composerTargetSdk.putClientProperty(AcpComposerPanel.CARET_PROPERTY, Boolean.TRUE);
        configureCompactButton(composerTargetSdk);
        todoPill.setName("turboism-acp.todo-pill");
        todoPill.setIcon(AcpIcons.compactIcon(AcpIcons.Kind.PLAN));
        configureCompactButton(todoPill);
        todoPill.setVisible(false);
        tpsPill.setName("turboism-acp.tps-pill");
        tpsPill.setIcon(AcpIcons.compactIcon(AcpIcons.Kind.FAST));
        configureCompactButton(tpsPill);
        tpsPill.setVisible(false);
        composerTrack.setOpaque(false);
        composerTrack.setVisible(false);
        composerTrack.add(todoPill);
        composerTrack.add(tpsPill);
        composerOptions.setOpaque(false);
        composerOptions.setMinimumSize(new Dimension(0, 32));
        composerOptions.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(final java.awt.event.ComponentEvent event) {
                composerOptions.revalidate();
            }
        });
        newSession.setText("");
        newSession.setIcon(AcpIcons.toolbarIcon(AcpIcons.Kind.ATTACH));
        newSession.setToolTipText(localization.text("button.new-session"));
        newSession.getAccessibleContext().setAccessibleName(localization.text("button.new-session"));
        newSession.setPreferredSize(new Dimension(AcpTitleBar.CONTROL, AcpTitleBar.CONTROL));
        reloadSession.setName("turboism-acp.reload-session");
        reloadSession.setToolTipText(localization.text(RELOAD_LABEL));
        reloadSession.getAccessibleContext().setAccessibleName(localization.text(RELOAD_LABEL));
        reloadSession.setIcon(AcpIcons.reload());
        reloadSession.setEnabled(false);
        openGuide.setText(localization.text(BUTTON_GUIDE_KEY));
        openGuide.setForeground(AcpChatTheme.muted());
        openGuide.setToolTipText(localization.text(GUIDE_WINDOW_TITLE_KEY));
        openGuide.getAccessibleContext().setAccessibleName(localization.text(GUIDE_WINDOW_TITLE_KEY));
        openSettings.setText("");
        openSettings.setIcon(AcpIcons.icon(AcpIcons.Kind.SETTINGS));
        openSettings.setForeground(AcpChatTheme.muted());
        openSettings.setToolTipText(localization.text("button.settings"));
        openSettings.getAccessibleContext().setAccessibleName(localization.text("button.settings"));
        settingsGuide.setText(localization.text(BUTTON_GUIDE_KEY));
        settingsGuide.setToolTipText(localization.text(GUIDE_WINDOW_TITLE_KEY));
        settingsGuide.getAccessibleContext().setAccessibleName(localization.text(GUIDE_WINDOW_TITLE_KEY));
        saveSettings.setText(localization.text("button.save-settings"));
        AcpThemeControls.styleButton(connect, AcpThemeControls.ButtonVariant.PRIMARY);
        for (JButton secondary :
                List.of(settingsGuide, saveSettings, detectAgents, agentLogin, agentLogout, authenticate)) {
            AcpThemeControls.styleButton(secondary, AcpThemeControls.ButtonVariant.SECONDARY);
        }
        for (JButton ghost : List.of(newSession, reloadSession, quickConnect, openGuide, openSettings)) {
            AcpThemeControls.styleButton(ghost, AcpThemeControls.ButtonVariant.GHOST);
        }
        AcpThemeControls.styleMutedLabel(agentDetection);
        AcpThemeControls.styleMutedLabel(agentHint);
        AcpThemeControls.styleMutedLabel(proxyHint);
        AcpThemeControls.styleMutedLabel(settingsStatus);
        AcpThemeControls.styleTextField(customCommand);
        AcpThemeControls.styleTextField(proxyAddress);
        AcpThemeControls.styleComboBox(agentSelector);
        customCommand.setText(Objects.requireNonNullElse(savedCustomCommand, ""));
        proxyAddress.setText(Objects.requireNonNullElse(savedProxyAddress, ""));
        proxyAddress.putClientProperty("JTextField.placeholderText", "http://127.0.0.1:7897");
        proxyHint.setText(localization.text("label.proxy-detail"));
        initialPrompt.setText(savedInitialPrompt);
        initialPrompt.putClientProperty(
                AcpComposerPanel.PLACEHOLDER_PROPERTY, localization.text("settings.initial-prompt-placeholder"));
        send.setEnabled(false);
        cancel.setEnabled(false);
        newSession.setEnabled(false);
        sessionList.setEnabled(false);
        sessionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        sessionList.setCellRenderer(new SessionRenderer());
        sessionList.setFixedCellHeight(SESSION_CELL_HEIGHT);
        sessionList.setFixedCellWidth(0);
        sessionList.setBorder(BorderFactory.createEmptyBorder(0, SESSION_PADDING, 0, SESSION_PADDING));
        agentLogout.setEnabled(false);
        transcript.setEditorKit(new AcpTranscriptEditorKit(this::activitySpinnerPhase));
        transcript.setEditable(false);
        if (transcript.getCaret() instanceof javax.swing.text.DefaultCaret caret) {
            caret.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        final Font messageFont = UIManager.getFont("Label.font");
        transcript.setFont(messageFont.deriveFont(Font.PLAIN, Math.max(MESSAGE_FONT_SIZE, messageFont.getSize2D())));
        transcript.setBackground(color("TextArea.background", Color.WHITE));
        transcript.setForeground(color("TextArea.foreground", Color.BLACK));
        transcript.setMargin(new Insets(16, 24, 16, 24));
        prompt.setFont(transcript.getFont());
        prompt.putClientProperty(AcpComposerPanel.PLACEHOLDER_PROPERTY, localization.text(PROMPT_HINT));
        prompt.setMargin(new Insets(10, 12, 10, 12));
        prompt.setRows(3);
        prompt.setEditable(true);
        prompt.setFocusable(true);
        prompt.setEnabled(true);
        prompt.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        agentStatus.setForeground(secondaryForeground());
        prompt.setLineWrap(true);
        prompt.setWrapStyleWord(true);
        initialPrompt.setLineWrap(true);
        initialPrompt.setWrapStyleWord(true);
        updateAgentDetail();
        updatePermissionModeSelector();
        final AtomicBoolean composing = configurePromptKeys(prompt, this::submitOrComplete);
        slashCommands.bind(composing, localization, composerTrack);
        bindPromptHistory(KeyEvent.VK_UP, DefaultEditorKit.upAction, composing);
        bindPromptHistory(KeyEvent.VK_DOWN, DefaultEditorKit.downAction, composing);
        configureDisclosures();
        configureAttachments();
    }

    private void configureFrames() {
        agentFrame.setUndecorated(true);
        agentFrame.getRootPane().setWindowDecorationStyle(javax.swing.JRootPane.NONE);
        agentFrame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        agentFrame.setMinimumSize(new Dimension(900, 640));
        agentFrame.setPreferredSize(new Dimension(1040, 720));
        final JPanel content = agentContent();
        final AcpWindowShadow shell = AcpWindowShadow.install(agentFrame, content);
        agentFrame.setContentPane(shell);
        titleBar.install(agentFrame, content, shell, sessionHeaderPanel, sessionTitleLabel);
        agentFrame.pack();
        agentFrame.setLocationByPlatform(true);
        settingsFrame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        settingsFrame.setMinimumSize(new Dimension(SETTINGS_WINDOW_MIN_WIDTH, SETTINGS_WINDOW_MIN_HEIGHT));
        settingsFrame.setPreferredSize(new Dimension(SETTINGS_WINDOW_PREF_WIDTH, SETTINGS_WINDOW_PREF_HEIGHT));
        settingsFrame.setContentPane(settingsContent());
        settingsFrame.pack();
        settingsFrame.setLocationByPlatform(true);
    }

    private void bindComponentEvents() {
        connect.addActionListener(ignored -> onConnect.run());
        quickConnect.addActionListener(ignored -> triggerConnect());
        settingsGuide.addActionListener(ignored -> showGuide(settingsFrame));
        saveSettings.addActionListener(ignored -> onSaveSettings.run());
        detectAgents.addActionListener(ignored -> {
            detectAgents.setEnabled(false);
            final String detecting = localization.text("status.detecting");
            settingsStatus.setText(detecting);
            settingsStatus.setToolTipText(detecting);
            onDetectAgents.run();
            detectAgents.setEnabled(true);
        });
        agentLogin.addActionListener(ignored -> onAgentLogin.run());
        agentLogout.addActionListener(ignored -> onAgentLogout.run());
        authenticate.addActionListener(ignored -> offerAuthMethods());
        agentSelector.addActionListener(ignored -> {
            if (applyingAgents) return;
            userSelectionDirty = true;
            updateAgentDetail();
        });
        composerAgent.addActionListener(ignored -> {
            final JPopupMenu menu = AcpThemeControls.attachedPopup(composerAgent);
            if (menu != null) AcpThemeControls.showPopup(composerAgent, menu);
        });
        composerPermissionMode.addActionListener(ignored -> {
            final JPopupMenu menu = AcpThemeControls.attachedPopup(composerPermissionMode);
            if (menu != null) AcpThemeControls.showPopup(composerPermissionMode, menu);
        });
        composerTargetSdk.addActionListener(ignored -> {
            if (targetSdkControlBound) onRefreshTargetSdk.run();
            final JPopupMenu menu = AcpThemeControls.attachedPopup(composerTargetSdk);
            if (menu != null) AcpThemeControls.showPopup(composerTargetSdk, menu);
        });
        agentFrame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowActivated(final java.awt.event.WindowEvent event) {
                if (acceptingEvents.get() && targetSdkControlBound) {
                    onRefreshTargetSdk.run();
                }
            }
        });
        todoPill.addActionListener(ignored -> AcpThemeControls.showPopup(todoPill, buildTodoPopover()));
        tpsPill.addActionListener(ignored -> AcpThemeControls.showPopup(tpsPill, buildTpsPopover()));
        prompt.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                updateSendEnabled();
                slashCommands.refresh();
            }

            @Override
            public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                updateSendEnabled();
                slashCommands.refresh();
            }

            @Override
            public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                updateSendEnabled();
            }
        });
        customCommand.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                userSelectionDirty = true;
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                userSelectionDirty = true;
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                userSelectionDirty = true;
            }
        });
        send.addActionListener(ignored -> submitPrompt());
        waitToSend.addActionListener(ignored -> submitPrompt(false));
        sendNow.addActionListener(ignored -> submitPrompt(true));
        cancel.addActionListener(ignored -> {
            stopIntent = StopIntent.STOP;
            updateSendEnabled();
            onCancel.run();
        });
        newSession.addActionListener(ignored -> {
            showSessionCreating(true);
            onNewSession.run();
        });
        openGuide.addActionListener(ignored -> showGuide(agentFrame));
        openSettings.addActionListener(ignored -> showSettingsAndFront());
        sessionList.addListSelectionListener(ignored -> {
            if (ignored.getValueIsAdjusting() || applyingSessions) return;
            if (sessionList.consumeSuppressedSelection()) return;
            final SessionItem selected = sessionList.getSelectedValue();
            if (selected != null) {
                onSelectSession.accept(selected.sessionId());
            }
        });
        sessionList.configureDeleteInteractions(
                localization.text("session.delete-short"),
                () -> sessionList.isEnabled() && !prompting,
                this::requestDeleteSession,
                this::showSessionContextMenu,
                previousIndex -> {
                    applyingSessions = true;
                    try {
                        if (previousIndex >= 0 && previousIndex < sessions.size()) {
                            sessionList.setSelectedIndex(previousIndex);
                        } else {
                            sessionList.clearSelection();
                        }
                    } finally {
                        applyingSessions = false;
                    }
                });
    }

    private void requestDeleteSession(final String sessionId) {
        if (!acceptingEvents.get() || prompting || sessionId == null || sessionId.isBlank()) return;
        onDeleteSession.accept(sessionId);
    }

    private void showSessionContextMenu(final java.awt.event.MouseEvent event, final SessionItem item) {
        if (!acceptingEvents.get() || item == null) return;
        final JPopupMenu menu = new JPopupMenu();
        menu.setName("turboism-acp.session-context-menu");
        final javax.swing.JMenuItem deleteItem = new javax.swing.JMenuItem(localization.text("session.delete"));
        deleteItem.setName("turboism-acp.session-delete-item");
        deleteItem.setEnabled(sessionList.isEnabled() && !prompting);
        deleteItem.addActionListener(ignored -> sessionList.animateDeleteSession(item.sessionId()));
        menu.add(deleteItem);
        menu.show(event.getComponent(), event.getX(), event.getY());
    }

    private void offerAuthMethods() {
        if (authMethods.isEmpty()) return;
        if (authMethods.size() == 1) {
            onAuthenticate.accept(authMethods.get(0).id());
            return;
        }
        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        for (AcpAuthMethod method : authMethods) {
            menu.addChoice(method.displayName(), false, null, () -> onAuthenticate.accept(method.id()));
        }
        AcpThemeControls.showPopup(authenticate, menu.finish());
    }

    private void selectAgentItem(final String agentId) {
        applyingAgents = true;
        try {
            for (int index = 0; index < agentSelector.getItemCount(); index++) {
                if (agentSelector.getItemAt(index).id().equals(agentId)) {
                    agentSelector.setSelectedIndex(index);
                    return;
                }
            }
            agentSelector.setSelectedIndex(0);
        } finally {
            applyingAgents = false;
        }
    }

    /** Resolves the display name shared by the agent menu, the combo rows, and the composer button. */
    private String agentName(final AgentItem item) {
        if (AgentCatalog.CUSTOM_AGENT_ID.equals(item.id())) {
            return localization.text("agent.custom");
        }
        final AgentProfile profile = AgentCatalog.profile(item.id()).orElse(null);
        return profile == null
                ? item.id()
                : profile.displayName().replace(" (ACP)", "").replace(" (agy-acp)", "");
    }

    /** Reports an executable on PATH; the detection glyph is painted instead of typed into the name. */
    private boolean isDetectedAgent(final AgentItem item) {
        return !detectedPaths.getOrDefault(item.id(), "").isBlank();
    }

    private void updateAgentDetail() {
        final String selected = agentId();
        composerAgent.setIcon(AcpAgentIcons.icon(selected));
        composerAgent.setText(agentName((AgentItem) agentSelector.getSelectedItem()));
        composerAgent.setToolTipText(localization.text("label.agent"));
        composerAgent
                .getAccessibleContext()
                .setAccessibleName(localization.text("label.agent") + ": " + composerAgent.getText());
        final AcpThemeControls.ThemedPopupMenu agentMenu =
                new AcpThemeControls.ThemedPopupMenu(localization.text("composer.filter-options"));
        for (int index = 0; index < agentSelector.getItemCount(); index++) {
            final AgentItem item = agentSelector.getItemAt(index);
            if (detectedPaths.getOrDefault(item.id(), "").isBlank()) continue;
            // Every entry here is detected, and the menu paints its own selection check.
            agentMenu.addChoice(agentName(item), item.id().equals(selected), AcpAgentIcons.icon(item.id()), () -> {
                if (connecting
                        || prompting
                        || applyingOptions
                        || configUpdating
                        || (connected && item.id().equals(agentId()))) return;
                agentSelector.setSelectedItem(item);
                if (AgentCatalog.CUSTOM_AGENT_ID.equals(item.id())
                        && customCommand().isBlank()) showAgentManager();
                else onConnect.run();
            });
        }
        agentMenu.addFooterAction(
                "turboism-acp.manage-agents", localization.text("button.manage-agents"), this::showAgentManager);
        AcpThemeControls.attachPopup(composerAgent, agentMenu.finish());
        final boolean custom = AgentCatalog.CUSTOM_AGENT_ID.equals(selected);
        customCommand.setEnabled(custom);
        final AgentProfile profile = AgentCatalog.profile(selected).orElse(null);
        if (custom) {
            agentDetection.setText(localization.text("status.agent-custom"));
            agentHint.setText(localization.text("label.custom-command-detail"));
            agentLogin.setEnabled(false);
            return;
        }
        if (profile == null) {
            agentDetection.setText(localization.text("status.agent-unknown"));
            agentHint.setText("");
            agentLogin.setEnabled(false);
            return;
        }
        final String detected = detectedPaths.get(profile.id());
        if (detected == null) {
            agentDetection.setText(localization.text("status.agent-undetected"));
        } else if (detected.isEmpty()) {
            final AgentAvailability.Detection result = detectionResults.get(profile.id());
            if (result != null && result.executable() != null) {
                final String key = "native-mode-not-advertised".equals(result.reason())
                        ? "status.agent-unsupported"
                        : "status.agent-probe-failed";
                agentDetection.setText(
                        localization.format(key, result.executable().toString(), result.version()));
            } else {
                agentDetection.setText(localization.format(
                        "status.agent-not-found", profile.executableCandidates().get(0)));
            }
        } else {
            final AgentAvailability.Detection result = detectionResults.get(profile.id());
            final String version = result == null ? "" : result.version();
            agentDetection.setText(
                    version.isBlank()
                            ? localization.format("status.agent-found", detected)
                            : localization.format("status.agent-found-version", detected, version));
        }
        agentHint.setText(
                profile.installHint().isEmpty()
                        ? profile.homepage()
                        : localization.format("label.agent-install-hint", profile.installHint()));
        final boolean canTerminalLogin = detected != null && !detected.isBlank()
                ? !profile.loginArgumentsFor(java.nio.file.Path.of(detected)).isEmpty()
                : !profile.loginArguments().isEmpty();
        agentLogin.setEnabled(canTerminalLogin);
    }

    private JPanel agentContent() {
        final JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (themeReady) SwingUtilities.invokeLater(AcpChatWindow.this::refreshTheme);
            }
        };

        final JPanel sessionPanel = new JPanel(new BorderLayout());
        sessionPanel.setMinimumSize(new Dimension(180, 0));
        final JPanel sessionHeader = new JPanel(new BorderLayout(4, 0));
        sessionHeader.setPreferredSize(new Dimension(0, AcpTitleBar.HEIGHT));
        sessionHeader.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 6));
        final JLabel sessionTitle = new JLabel(localization.text("label.sessions"));
        sessionTitle.setFont(sessionTitle.getFont().deriveFont(Font.BOLD));
        final JPanel sessionActions =
                new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, (AcpTitleBar.HEIGHT - AcpTitleBar.CONTROL) / 2));
        sessionActions.add(newSession);
        sessionHeader.add(sessionTitle, BorderLayout.WEST);
        sessionHeader.add(sessionActions, BorderLayout.EAST);
        sessionHeaderPanel = sessionHeader;
        sessionTitleLabel = sessionTitle;
        sessionPanel.add(sessionHeader, BorderLayout.NORTH);
        final JScrollPane sessionScroll = new JScrollPane(sessionList);
        sessionScroll.setBorder(BorderFactory.createEmptyBorder());
        sessionScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        AcpThemeControls.configureScrollPane(sessionScroll, true);
        sessionPanel.add(sessionScroll, BorderLayout.CENTER);

        conversation.setBorder(BorderFactory.createEmptyBorder(
                CONVERSATION_INSET, CONVERSATION_INSET, CONVERSATION_INSET, CONVERSATION_INSET));
        transcriptScroll.setName("turboism-acp.transcript-scroll");
        transcriptScroll.setBorder(BorderFactory.createEmptyBorder());
        AcpThemeControls.configureScrollPane(transcriptScroll, false);
        messageRail.install();
        transcriptScroll.addMouseWheelListener(event -> {
            cancelAutoScroll();
            if (event.getPreciseWheelRotation() < 0) readingHistory = true;
        });
        transcriptScroll.getVerticalScrollBar().addAdjustmentListener(event -> {
            final var bar = event.getAdjustable();
            if (event.getValueIsAdjusting()) {
                cancelAutoScroll();
                readingHistory = true;
            }
            if (bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum()) readingHistory = false;
        });
        conversation.add(transcriptScroll, BorderLayout.CENTER);
        conversation.add(composer(), BorderLayout.SOUTH);

        final JPanel workspacePanel = new JPanel(new BorderLayout());
        workspacePanel.add(titleBar, BorderLayout.NORTH);
        workspacePanel.add(conversation, BorderLayout.CENTER);

        final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sessionPanel, workspacePanel);
        split.setName("turboism-acp.split");
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setDividerSize(1);
        split.setContinuousLayout(true);
        if (split.getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI ui) {
            ui.getDivider().setBorder(BorderFactory.createEmptyBorder());
            ui.getDivider().setBackground(outlineColor());
        }
        split.setResizeWeight(0.2);
        split.setDividerLocation(SESSION_WIDTH);
        root.add(split, BorderLayout.CENTER);
        return root;
    }

    private JPanel composer() {
        final JPanel composer = new JPanel(new BorderLayout(0, 6));
        composer.setBorder(BorderFactory.createEmptyBorder(0, 16, 12, 16));
        composer.add(promptPanel(), BorderLayout.CENTER);
        composer.add(statusStrip(), BorderLayout.SOUTH);
        return composer;
    }

    private JPanel statusStrip() {
        final JPanel strip = new JPanel(new BorderLayout(8, 0));
        strip.setBorder(BorderFactory.createEmptyBorder(6, 0, 2, 0));
        final JPanel state = new JPanel(new BorderLayout(6, 0));
        connectionDot.setPreferredSize(new Dimension(STATUS_DOT_WIDTH, connectionDot.getPreferredSize().height));
        connectionDot.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        state.add(connectionDot, BorderLayout.WEST);
        state.add(agentStatus, BorderLayout.CENTER);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.add(authenticate);
        actions.add(quickConnect);
        actions.add(quickConnecting);
        actions.add(openGuide);
        strip.add(state, BorderLayout.CENTER);
        strip.add(actions, BorderLayout.EAST);
        return strip;
    }

    private JPanel settingsContent() {
        final JPanel root = new JPanel(new BorderLayout(0, SETTINGS_SECTION_GAP)) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (themeReady) SwingUtilities.invokeLater(AcpChatWindow.this::refreshTheme);
            }
        };
        root.setBorder(BorderFactory.createEmptyBorder(
                SETTINGS_OUTER_PADDING_TOP,
                SETTINGS_OUTER_PADDING_SIDE,
                SETTINGS_OUTER_PADDING_BOTTOM,
                SETTINGS_OUTER_PADDING_SIDE));

        final JPanel body = new JPanel(new GridBagLayout());
        final GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(0, 0, SETTINGS_HEADER_GAP, 0);
        body.add(sectionHeading("section.agent"), gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, SETTINGS_SECTION_GAP, 0);
        body.add(agentSection(), gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, SETTINGS_HEADER_GAP, 0);
        body.add(sectionHeading("settings.initial-prompt"), gc);

        gc.gridy++;
        gc.weighty = 1;
        gc.fill = GridBagConstraints.BOTH;
        gc.insets = new Insets(0, 0, 0, 0);
        initialPrompt.setMargin(new Insets(6, 8, 6, 8));
        initialPrompt.setOpaque(false);
        final JScrollPane initialPromptScroll = new JScrollPane(initialPrompt);
        initialPromptScroll.setBorder(BorderFactory.createEmptyBorder());
        initialPromptScroll.setOpaque(false);
        initialPromptScroll.getViewport().setOpaque(false);
        AcpThemeControls.configureScrollPane(initialPromptScroll, true);
        final JPanel instructionsCard = AcpThemeControls.createSectionCard(new BorderLayout());
        instructionsCard.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        instructionsCard.add(initialPromptScroll, BorderLayout.CENTER);
        body.add(instructionsCard, gc);
        root.add(body, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBorder(BorderFactory.createEmptyBorder(2, 0, 0, 0));
        final JPanel statusPanel = new JPanel(new BorderLayout(6, 0));
        settingsConnectionDot.setPreferredSize(
                new Dimension(STATUS_DOT_WIDTH, settingsConnectionDot.getPreferredSize().height));
        settingsConnectionDot.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        statusPanel.add(settingsConnectionDot, BorderLayout.WEST);
        statusPanel.add(settingsStatus, BorderLayout.CENTER);
        final JPanel footerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footerActions.add(settingsGuide);
        footerActions.add(saveSettings);
        footerActions.add(connect);
        footerActions.add(settingsConnecting);
        footer.add(statusPanel, BorderLayout.CENTER);
        footer.add(footerActions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    /** Brings the unified Settings window to the front and focuses the active agent control. */
    void showAgentManager() {
        if (!acceptingEvents.get()) return;
        final Component focusTarget = AgentCatalog.CUSTOM_AGENT_ID.equals(agentId()) ? customCommand : agentSelector;
        showAndFront(settingsFrame, focusTarget);
    }

    private JPanel agentSection() {
        final JPanel panel = AcpThemeControls.createSectionCard(new GridBagLayout());
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        final GridBagConstraints constraints = formConstraints();
        add(panel, constraints, localization.text("label.agent"), agentSelector);
        constraints.gridx = 2;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(detectAgents, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(agentDetection, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(localization.text("label.custom-command")), constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        panel.add(customCommand, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(agentHint, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(localization.text("label.proxy")), constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        panel.add(proxyAddress, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(proxyHint, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        final JPanel authButtons = new JPanel();
        authButtons.setLayout(new javax.swing.BoxLayout(authButtons, javax.swing.BoxLayout.X_AXIS));
        authButtons.setOpaque(false);
        authButtons.add(agentLogin);
        authButtons.add(javax.swing.Box.createHorizontalStrut(6));
        authButtons.add(agentLogout);
        panel.add(authButtons, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(
                AcpThemeControls.styleMutedLabel(
                        new JLabel("<html>" + localization.text("label.agent-login-detail") + "</html>")),
                constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(
                AcpThemeControls.styleMutedLabel(
                        new JLabel("<html>" + localization.text("label.agent-external-detail") + "</html>")),
                constraints);
        return panel;
    }

    private JLabel sectionHeading(final String titleKey) {
        final JLabel heading = new JLabel(localization.text(titleKey));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        return heading;
    }

    private void triggerConnect() {
        if (AgentCatalog.CUSTOM_AGENT_ID.equals(agentId()) && customCommand().isBlank()) {
            showAgentManager();
            return;
        }
        onConnect.run();
    }

    private void updateConnectionButtons(final String textKey, final boolean enabled) {
        quickConnecting.setVisible(connecting);
        settingsConnecting.setVisible(connecting);
        connect.setVisible(!connecting);
        quickConnect.setVisible(!connecting);
        final String label = localization.text(textKey);
        connect.setText(label);
        connect.setEnabled(enabled);
        quickConnect.setText(label);
        quickConnect.setEnabled(enabled);
    }

    private void setConnectionButtonsEnabled(final boolean enabled) {
        connect.setEnabled(enabled);
        quickConnect.setEnabled(enabled);
    }

    private JPanel promptPanel() {
        final AcpComposerPanel panel = new AcpComposerPanel();
        composerCard = panel;
        panel.setLayout(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        final JScrollPane promptScroll = new JScrollPane(
                prompt, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        promptScroll.setBorder(BorderFactory.createEmptyBorder());
        promptScroll.setOpaque(false);
        promptScroll.getViewport().setOpaque(false);
        promptScroll.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        promptScroll.getViewport().setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        AcpThemeControls.configureScrollPane(promptScroll, true);
        prompt.setOpaque(false);
        installComposerFocusBridge(panel, promptScroll, prompt);
        panel.add(promptScroll, BorderLayout.CENTER);
        final JPanel header = new JPanel(new BorderLayout(TAB_GAP, TAB_BOTTOM_GAP));
        header.setOpaque(false);
        final JPanel tab = new JPanel(new BorderLayout());
        tab.setOpaque(false);
        tab.setBorder(BorderFactory.createEmptyBorder(0, 0, TAB_BOTTOM_GAP, 0));
        final JPanel accessRow = new JPanel(new BorderLayout(TAB_BOTTOM_GAP, 0));
        accessRow.setOpaque(false);
        approvalOptions.setOpaque(false);
        accessRow.add(projectAccess, BorderLayout.WEST);
        accessRow.add(approvalOptions, BorderLayout.CENTER);
        tab.add(accessRow, BorderLayout.NORTH);
        header.add(tab, BorderLayout.WEST);
        header.add(composerTrack, BorderLayout.CENTER);
        header.add(attachmentStrip, BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.setAccessTab(accessRow);
        submitSlot.setOpaque(false);
        submitSlot.add(send, "send");
        submitSlot.add(cancel, "stop");
        final JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.setOpaque(false);
        toolbar.add(composerOptions, BorderLayout.CENTER);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        actions.setOpaque(false);
        actions.add(waitToSend);
        actions.add(sendNow);
        actions.add(submitSlot);
        toolbar.add(actions, BorderLayout.EAST);
        panel.add(toolbar, BorderLayout.SOUTH);
        return panel;
    }

    private static void configureCompactButton(final JButton button) {
        button.setFont(button.getFont().deriveFont(Font.PLAIN));
        button.setContentAreaFilled(false);
        button.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
        button.putClientProperty("html.disable", true);
    }

    private void rebuildComposerOptions(final List<AcpConfigOption> options) {
        composerOptions.removeAll();
        approvalOptions.removeAll();
        composerOptions.add(attach);
        if (quickCommands != null) composerOptions.add(quickCommands);
        composerOptions.add(composerAgent);
        composerOptionButtons.clear();
        final List<AcpConfigOption> ordered = new ArrayList<>(options);
        ordered.sort(java.util.Comparator.comparingInt(AcpChatWindow::composerOptionOrder));
        boolean hasAgentPermissionOption = false;
        for (AcpConfigOption option : ordered) {
            if (NativeCodexProvider.PERSISTENT_OPTION.equals(option.id())) {
                addPersistentToggle(option);
                continue;
            }
            final int role = composerOptionOrder(option);
            if (role == 2) hasAgentPermissionOption = true;
            final boolean isAutoPermissionOverride =
                    role == 2 && permissionMode == AcpChatController.PermissionMode.AUTO;
            final String confirmedLabel = option.choices().stream()
                    .filter(choice -> choice.value().equals(option.currentValue()))
                    .map(AcpConfigOption.Choice::name)
                    .findFirst()
                    .orElse(option.currentValue());
            final String value = isAutoPermissionOverride ? localization.text("permission.mode.auto") : confirmedLabel;
            final boolean iconOnly = role == 3 || role == 4;
            final JButton button = new AcpComposerPanel.OptionButton(iconOnly ? "" : value);
            button.putClientProperty(AcpComposerPanel.CARET_PROPERTY, !iconOnly);
            configureCompactButton(button);
            button.setIcon(composerOptionIcon(role));
            button.setName("turboism-acp.composer-option." + option.id());
            final boolean active = (role == 3 || role == 4)
                    && java.util.Set.of("fast", "plan", "true", "on", "enabled")
                            .contains(option.currentValue().toLowerCase(java.util.Locale.ROOT));
            button.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, active);
            button.setForeground(AcpChatTheme.foreground());
            button.setEnabled(connected && !configUpdating);
            button.setToolTipText(option.name() + ": " + value
                    + (option.description().isBlank() ? "" : " · " + option.description()));
            button.getAccessibleContext().setAccessibleName(option.name() + ": " + value);
            final Dimension size = button.getPreferredSize();
            button.setPreferredSize(new Dimension(
                    iconOnly ? 28 : Math.min(MAX_OPTION_BUTTON_WIDTH, size.width), Math.max(28, size.height)));
            final AcpThemeControls.ThemedPopupMenu menu =
                    new AcpThemeControls.ThemedPopupMenu(localization.text("composer.filter-options"));
            final javax.swing.Icon modelChoiceIcon = role == 0 ? AcpAgentIcons.icon(agentId()) : null;
            for (AcpConfigOption.Choice choice : option.choices()) {
                final boolean selectedChoice =
                        !isAutoPermissionOverride && choice.value().equals(option.currentValue());
                final String secondary = role == 0 ? modelChannelSubtitle(choice, agentId()) : "";
                menu.addChoice(choice.name(), secondary, selectedChoice, modelChoiceIcon, () -> {
                    if (!button.isEnabled() || applyingOptions || configUpdating) return;
                    if (role == 2 && permissionMode != AcpChatController.PermissionMode.ASK) {
                        permissionMode = AcpChatController.PermissionMode.ASK;
                        onSelectPermissionMode.accept(AcpChatController.PermissionMode.ASK);
                        if (choice.value().equals(option.currentValue())) {
                            rebuildComposerOptions(currentConfigOptions);
                            return;
                        }
                    }
                    if (choice.value().equals(option.currentValue())) return;
                    showConfigUpdating(option.id());
                    onConfig.accept(option.id(), choice.value());
                });
            }
            if (role == 2 && extendedControlsBound) {
                menu.addChoice(localization.text("permission.mode.auto"), isAutoPermissionOverride, null, () -> {
                    if (!button.isEnabled() || applyingOptions || configUpdating) return;
                    permissionMode = AcpChatController.PermissionMode.AUTO;
                    onSelectPermissionMode.accept(AcpChatController.PermissionMode.AUTO);
                    rebuildComposerOptions(currentConfigOptions);
                });
            }
            final JPopupMenu finalizedMenu = menu.finish();
            AcpThemeControls.attachPopup(button, finalizedMenu);
            button.addActionListener(ignored -> AcpThemeControls.showPopup(button, finalizedMenu));
            composerOptionButtons.put(option.id(), button);
            if (role == PERMISSION_ROLE) approvalOptions.add(button);
            else composerOptions.add(button);
        }
        if (extendedControlsBound && !hasAgentPermissionOption) {
            updatePermissionModeSelector();
            approvalOptions.add(composerPermissionMode);
        }
        approvalOptions.revalidate();
        approvalOptions.repaint();
        if (composerCard != null) {
            composerCard.revalidate();
            composerCard.repaint();
        }
        if (targetSdkControlBound) {
            updateTargetSdkSelector();
            composerOptions.add(composerTargetSdk);
        }
        refreshCommands();
        composerOptions.revalidate();
        composerOptions.repaint();
    }

    private void updatePermissionModeSelector() {
        final boolean auto = permissionMode == AcpChatController.PermissionMode.AUTO;
        final String label = localization.text(auto ? "permission.mode.auto" : "permission.mode.ask");
        composerPermissionMode.setText(label);
        composerPermissionMode.setForeground(AcpChatTheme.foreground());
        composerPermissionMode.setEnabled(true);
        composerPermissionMode.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, false);
        final String tooltip = localization.text("composer.permissions") + ": " + label;
        composerPermissionMode.setToolTipText(tooltip);
        composerPermissionMode.getAccessibleContext().setAccessibleName(tooltip);

        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        menu.addChoice(localization.text("permission.mode.ask"), !auto, null, () -> {
            permissionMode = AcpChatController.PermissionMode.ASK;
            onSelectPermissionMode.accept(AcpChatController.PermissionMode.ASK);
            updatePermissionModeSelector();
        });
        menu.addChoice(localization.text("permission.mode.auto"), auto, null, () -> {
            permissionMode = AcpChatController.PermissionMode.AUTO;
            onSelectPermissionMode.accept(AcpChatController.PermissionMode.AUTO);
            updatePermissionModeSelector();
        });
        AcpThemeControls.attachPopup(composerPermissionMode, menu.finish());
    }

    private String targetSdkDisplayLabel(final AcpTargetSdk sdk) {
        return sdk.labelKey().map(localization::text).orElse(sdk.label());
    }

    private void updateTargetSdkSelector() {
        final String label = targetSdkDisplayLabel(targetSdk);
        composerTargetSdk.setText(label);
        composerTargetSdk.setForeground(AcpChatTheme.foreground());
        composerTargetSdk.setEnabled(!prompting);
        composerTargetSdk.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, false);
        final String tooltip = localization.text("composer.target-sdk") + ": " + label;
        composerTargetSdk.setToolTipText(tooltip);
        composerTargetSdk.getAccessibleContext().setAccessibleName(tooltip);

        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        for (AcpTargetSdk choice : targetSdkChoices) {
            final String choiceLabel = targetSdkDisplayLabel(choice);
            menu.addChoice(choiceLabel, choice == targetSdk, null, () -> {
                targetSdk = choice;
                updateTargetSdkSelector();
                onSelectTargetSdk.accept(choice);
            });
        }
        AcpThemeControls.attachPopup(composerTargetSdk, menu.finish());
    }

    static String modelChannelSubtitle(final AcpConfigOption.Choice choice, final String selectedAgentId) {
        final String desc = choice.description();
        final String raw = !desc.isEmpty() ? desc : choice.value();
        if (raw.isEmpty() || "unavailable".equalsIgnoreCase(raw)) return "";
        if (raw.contains("/")) return raw;
        final String prefix = defaultChannelPrefix(raw, selectedAgentId);
        if (!prefix.isEmpty()) return prefix + "/" + raw;
        return raw.equalsIgnoreCase(choice.name()) ? "" : raw;
    }

    private static String defaultChannelPrefix(final String modelValue, final String selectedAgentId) {
        final String lower = modelValue.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("claude-")) return "anthropic";
        if (lower.startsWith("gpt-") || lower.startsWith("o1-") || lower.startsWith("o3") || lower.startsWith("o4")) {
            return "openai";
        }
        if (lower.startsWith("gemini-")) return "google";
        if (lower.startsWith("codestral") || lower.startsWith("mistral") || lower.startsWith("devstral")) {
            return "mistral";
        }
        if (lower.startsWith("deepseek-")) return "deepseek";
        if (lower.startsWith("qwen")) return "qwen";
        if (lower.startsWith("glm-")) return "zai";
        if (lower.startsWith("kimi-")) return "moonshot";
        return switch (Objects.requireNonNullElse(selectedAgentId, "")) {
            case "claude" -> "anthropic";
            case "codex" -> "openai";
            case "gemini" -> "google";
            case "deepseek" -> "deepseek";
            default -> "";
        };
    }

    private void refreshTodoPill() {
        final List<AcpPlanTracker.Item> items = planTracker.items();
        if (items.isEmpty()) {
            todoPill.setVisible(false);
            updateComposerTrackVisibility();
            return;
        }
        final long completed = items.stream()
                .filter(item -> item.status() == AcpPlanTracker.Status.COMPLETED)
                .count();
        final String activeText = items.stream()
                .filter(item -> item.status() == AcpPlanTracker.Status.IN_PROGRESS)
                .map(AcpPlanTracker.Item::displayText)
                .findFirst()
                .orElse("");
        final String label = activeText.isEmpty()
                ? localization.format("todo.pill-progress", completed, items.size())
                : localization.format("todo.pill-active", completed, items.size(), truncatePill(activeText));
        todoPill.setText(label);
        todoPill.setForeground(AcpChatTheme.foreground());
        todoPill.putClientProperty(
                AcpComposerPanel.ACTIVE_MODE_PROPERTY, completed < items.size() && !activeText.isEmpty());
        todoPill.setToolTipText(localization.format("todo.tooltip", completed, items.size()));
        todoPill.getAccessibleContext().setAccessibleName(todoPill.getToolTipText());
        todoPill.setVisible(true);
        updateComposerTrackVisibility();
    }

    private void refreshTpsPill() {
        final AcpTurnMeter.Snapshot snap = turnMeter.snapshot();
        final String text = snap.pillText();
        if (!snap.visible() || text.isEmpty()) {
            tpsPill.setVisible(false);
            updateComposerTrackVisibility();
            return;
        }
        tpsPill.setText(text);
        tpsPill.setForeground(snap.running() ? AcpChatTheme.foreground() : AcpChatTheme.muted());
        tpsPill.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, false);
        final String tooltip = localization.format(
                "tps.tooltip",
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatRate(snap.averageTokPerSec()), snap.approximate()),
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatTokens(snap.outputTokens()), snap.approximate()),
                AcpTurnMeter.formatDurationMillis(snap.ttftMillis()));
        tpsPill.setToolTipText(tooltip);
        tpsPill.getAccessibleContext().setAccessibleName(tooltip);
        tpsPill.setVisible(true);
        updateComposerTrackVisibility();
    }

    private void updateComposerTrackVisibility() {
        final boolean visible = todoPill.isVisible() || tpsPill.isVisible();
        composerTrack.setExpanded(visible, AcpMotion.STRIP_EXPAND_MS, null);
        composerTrack.revalidate();
        composerTrack.repaint();
    }

    JPopupMenu buildTodoPopover() {
        final JPopupMenu popup = new AcpThemeControls.AnimatedPopupMenu();
        popup.setUI(new javax.swing.plaf.basic.BasicPopupMenuUI());
        popup.setOpaque(true);
        popup.setBackground(AcpChatTheme.surface());
        popup.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AcpChatTheme.border()),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        final JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setOpaque(false);
        final List<AcpPlanTracker.Item> items = planTracker.items();
        final long done = items.stream()
                .filter(i -> i.status() == AcpPlanTracker.Status.COMPLETED)
                .count();
        final JLabel header = new JLabel(localization.format("todo.popover-title", done, items.size()));
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        header.setForeground(AcpChatTheme.foreground());
        root.add(header, BorderLayout.NORTH);

        final JPanel listPanel = new JPanel();
        listPanel.setLayout(new javax.swing.BoxLayout(listPanel, javax.swing.BoxLayout.Y_AXIS));
        listPanel.setOpaque(false);
        for (AcpPlanTracker.Item item : items) {
            final JPanel row = new JPanel(new BorderLayout(8, 0));
            row.setOpaque(false);
            row.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 4));
            final String mark =
                    switch (item.status()) {
                        case COMPLETED -> "✓";
                        case IN_PROGRESS -> "●";
                        case PENDING -> "○";
                    };
            final JLabel bullet = new JLabel(mark);
            bullet.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
            bullet.setForeground(
                    switch (item.status()) {
                        case COMPLETED -> AcpChatTheme.success();
                        case IN_PROGRESS -> AcpChatTheme.accent();
                        case PENDING -> AcpChatTheme.muted();
                    });
            final JLabel content = new JLabel(item.displayText());
            content.putClientProperty("html.disable", true);
            content.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
            content.setForeground(
                    item.status() == AcpPlanTracker.Status.COMPLETED
                            ? AcpChatTheme.muted()
                            : AcpChatTheme.foreground());
            row.add(bullet, BorderLayout.WEST);
            row.add(content, BorderLayout.CENTER);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            listPanel.add(row);
        }
        final JScrollPane scroll = new JScrollPane(
                listPanel, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        AcpThemeControls.configureScrollPane(scroll, true);
        final Dimension listPref = listPanel.getPreferredSize();
        scroll.setPreferredSize(new Dimension(
                Math.max(POPOVER_WIDTH, Math.min(380, listPref.width + 16)),
                Math.min(POPOVER_MAX_SCROLL_HEIGHT, listPref.height + 4)));
        root.add(scroll, BorderLayout.CENTER);
        popup.add(root);
        return popup;
    }

    private JPopupMenu buildTpsPopover() {
        final AcpTurnMeter.Snapshot snap = turnMeter.snapshot();
        final JPopupMenu popup = new AcpThemeControls.AnimatedPopupMenu();
        popup.setUI(new javax.swing.plaf.basic.BasicPopupMenuUI());
        popup.setOpaque(true);
        popup.setBackground(AcpChatTheme.surface());
        popup.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AcpChatTheme.border()),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        final GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridwidth = 2;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 6, 0);
        final JLabel title = new JLabel(localization.text("tps.popover-title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setForeground(AcpChatTheme.foreground());
        panel.add(title, gc);

        if (snap.running()) {
            addMetricRow(
                    panel,
                    ++gc.gridy,
                    localization.text("tps.live"),
                    AcpTurnMeter.formatApproximate(AcpTurnMeter.formatRate(snap.liveTokPerSec()), snap.approximate())
                            + " tok/s");
        }
        addMetricRow(
                panel,
                ++gc.gridy,
                localization.text("tps.decode"),
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatRate(snap.averageTokPerSec()), snap.approximate())
                        + " tok/s");
        addMetricRow(
                panel,
                ++gc.gridy,
                localization.text("tps.tokens"),
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatTokens(snap.outputTokens()), snap.approximate()));
        addMetricRow(
                panel, ++gc.gridy, localization.text("tps.ttft"), AcpTurnMeter.formatDurationMillis(snap.ttftMillis()));
        addMetricRow(
                panel,
                ++gc.gridy,
                localization.text("tps.duration"),
                AcpTurnMeter.formatDurationMillis(snap.activeMillis()));
        popup.add(panel);
        return popup;
    }

    private static void addMetricRow(
            final JPanel panel, final int row, final String labelText, final String valueText) {
        final GridBagConstraints left = new GridBagConstraints();
        left.gridx = 0;
        left.gridy = row;
        left.anchor = GridBagConstraints.WEST;
        left.insets = new Insets(2, 0, 2, 20);
        final JLabel label = new JLabel(labelText);
        label.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
        label.setForeground(AcpChatTheme.muted());
        panel.add(label, left);

        final GridBagConstraints right = new GridBagConstraints();
        right.gridx = 1;
        right.gridy = row;
        right.weightx = 1;
        right.anchor = GridBagConstraints.EAST;
        right.insets = new Insets(2, 0, 2, 0);
        final JLabel value = new JLabel(valueText);
        value.setFont(new Font(Font.MONOSPACED, Font.PLAIN, value.getFont().getSize()));
        value.setForeground(AcpChatTheme.foreground());
        panel.add(value, right);
    }

    private static String truncatePill(final String text) {
        if (text == null || text.length() <= MAX_PILL_TEXT_CHARS) return Objects.requireNonNullElse(text, "");
        final int cut = Character.isLowSurrogate(text.charAt(MAX_PILL_TEXT_CHARS))
                ? MAX_PILL_TEXT_CHARS - 1
                : MAX_PILL_TEXT_CHARS;
        return text.substring(0, cut) + "…";
    }

    private static javax.swing.Icon composerOptionIcon(final int role) {
        return switch (role) {
            case 3 -> AcpIcons.icon(AcpIcons.Kind.FAST);
            case 4 -> AcpIcons.icon(AcpIcons.Kind.PLAN);
            default -> null;
        };
    }

    private static int composerOptionOrder(final AcpConfigOption option) {
        final String key = (option.category() + " " + option.id()).toLowerCase(java.util.Locale.ROOT);
        if (key.contains("model")) return 0;
        if (key.contains("effort") || key.contains("thought") || key.contains("thinking") || key.contains("reasoning"))
            return 1;
        if (key.contains("permission")
                || key.contains("approval")
                || AGENT_MODE.equals(option.id())
                        && option.choices().stream().anyMatch(choice -> ACCEPT_EDITS.equals(choice.value())))
            return PERMISSION_ROLE;
        if (key.contains("fast") || key.contains("speed")) return 3;
        if (key.contains("plan")
                || option.choices().stream().anyMatch(choice -> choice.value().equalsIgnoreCase("plan"))) return 4;
        return 5;
    }

    private AcpListener.PermissionDecision permissionDialog(final AcpListener.PermissionRequest request) {
        try {
            return showPermissionDialog(request);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            return AcpListener.PermissionDecision.CANCELLED;
        }
    }

    private AcpListener.PermissionDecision showPermissionDialog(final AcpListener.PermissionRequest request) {
        if (!acceptingEvents.get() || request.cancellation().isCancelled())
            return AcpListener.PermissionDecision.CANCELLED;
        taskbarAttention.request(agentFrame);
        showAgentAndFront();
        final AtomicReference<AcpListener.PermissionDecision> decision =
                new AtomicReference<>(AcpListener.PermissionDecision.CANCELLED);
        final JDialog dialog = TurboismWindowFactory.dialog(agentFrame, localization.text("permission.title"), true);
        if (dialog == null) return AcpListener.PermissionDecision.CANCELLED;
        activePermissionDialog = dialog;
        final var cancellation = request.cancellation().onCancel(() -> SwingUtilities.invokeLater(dialog::dispose));
        AcpThemeControls.CollapsibleStripPanel detailContainer = null;
        try {
            if (request.cancellation().isCancelled()) return AcpListener.PermissionDecision.CANCELLED;
            dialog.setName("turboism-acp.permission");
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            dialog.setMinimumSize(permissionDialogMinimum());

            final AcpPermissionFormatter.FormattedPermission formatted =
                    AcpPermissionFormatter.format(localization, request);
            final JPanel body = new JPanel();
            body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
            body.setBorder(BorderFactory.createEmptyBorder(16, 18, 10, 18));

            final JLabel headline = new JLabel(formatted.headline());
            headline.putClientProperty("html.disable", true);
            headline.setFont(
                    headline.getFont().deriveFont(Font.BOLD, headline.getFont().getSize2D() + 1.5F));
            headline.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(headline);

            if (!formatted.toolBadge().isEmpty()) {
                body.add(javax.swing.Box.createVerticalStrut(4));
                final JLabel badge = new JLabel(formatted.toolBadge());
                badge.putClientProperty("html.disable", true);
                badge.setFont(new Font(
                        Font.MONOSPACED,
                        Font.PLAIN,
                        Math.max(11, badge.getFont().getSize() - 1)));
                badge.setForeground(AcpChatTheme.muted());
                badge.setAlignmentX(Component.LEFT_ALIGNMENT);
                body.add(badge);
            }

            if (!formatted.summaryRows().isEmpty()) {
                body.add(javax.swing.Box.createVerticalStrut(12));
                final JPanel summaryCard = new JPanel(new GridBagLayout());
                summaryCard.setAlignmentX(Component.LEFT_ALIGNMENT);
                summaryCard.setBackground(AcpChatTheme.surface());
                summaryCard.setBorder(BorderFactory.createCompoundBorder(
                        AcpThemeControls.dynamicLineBorder(), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
                int rowIndex = 0;
                for (AcpPermissionFormatter.SummaryRow row : formatted.summaryRows()) {
                    final GridBagConstraints keyGc = new GridBagConstraints();
                    keyGc.gridx = 0;
                    keyGc.gridy = rowIndex;
                    keyGc.anchor = GridBagConstraints.NORTHWEST;
                    keyGc.insets = new Insets(2, 0, 2, 12);
                    final JLabel keyLabel = new JLabel(row.label());
                    keyLabel.putClientProperty("html.disable", true);
                    keyLabel.setForeground(AcpChatTheme.muted());
                    summaryCard.add(keyLabel, keyGc);

                    final GridBagConstraints valGc = new GridBagConstraints();
                    valGc.gridx = 1;
                    valGc.gridy = rowIndex;
                    valGc.weightx = 1;
                    valGc.fill = GridBagConstraints.HORIZONTAL;
                    valGc.anchor = GridBagConstraints.NORTHWEST;
                    valGc.insets = new Insets(2, 0, 2, 0);
                    final JLabel valLabel = new JLabel(row.value());
                    valLabel.putClientProperty("html.disable", true);
                    valLabel.setForeground(AcpChatTheme.foreground());
                    summaryCard.add(valLabel, valGc);
                    rowIndex++;
                }
                body.add(summaryCard);
            }

            if (!formatted.rawDetails().isBlank()) {
                body.add(javax.swing.Box.createVerticalStrut(8));
                final JTextArea details = new JTextArea(formatted.rawDetails());
                details.setEditable(false);
                details.setLineWrap(true);
                details.setWrapStyleWord(false);
                details.setFont(new Font(
                        Font.MONOSPACED,
                        Font.PLAIN,
                        Math.max(11, details.getFont().getSize() - 1)));
                details.setMargin(new Insets(8, 8, 8, 8));
                details.setCaretPosition(0);
                final JScrollPane detailScroll = new JScrollPane(
                        details, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
                detailScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
                detailScroll.setBorder(AcpThemeControls.dynamicLineBorder());
                AcpThemeControls.configureScrollPane(detailScroll, true);
                detailScroll.setPreferredSize(new Dimension(440, PERMISSION_DETAIL_SCROLL_HEIGHT));
                final boolean initiallyVisible = formatted.summaryRows().isEmpty();
                final AcpThemeControls.CollapsibleStripPanel detailsWrap =
                        new AcpThemeControls.CollapsibleStripPanel(new BorderLayout());
                detailsWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
                detailsWrap.add(detailScroll, BorderLayout.CENTER);
                detailsWrap.setExpanded(initiallyVisible, 0, null);
                detailContainer = detailsWrap;

                final JButton toggleDetails = new JButton(
                        localization.text(initiallyVisible ? "permission.hide-details" : "permission.show-details"));
                toggleDetails.setAlignmentX(Component.LEFT_ALIGNMENT);
                AcpThemeControls.styleButton(toggleDetails, AcpThemeControls.ButtonVariant.GHOST);
                final boolean[] detailsExpanded = {initiallyVisible};
                toggleDetails.addActionListener(ignored -> {
                    final boolean nextVisible = !detailsExpanded[0];
                    detailsExpanded[0] = nextVisible;
                    toggleDetails.setText(
                            localization.text(nextVisible ? "permission.hide-details" : "permission.show-details"));
                    detailsWrap.setExpanded(nextVisible, AcpMotion.DETAILS_EXPAND_MS, () -> {
                        dialog.pack();
                        ensureMinimumSize(dialog, permissionDialogMinimum());
                    });
                });
                body.add(toggleDetails);
                body.add(javax.swing.Box.createVerticalStrut(4));
                body.add(detailsWrap);
            }

            final JButton reject = permissionButton(
                    "turboism-acp.permission.reject",
                    "permission.reject",
                    AcpListener.PermissionDecision.REJECT_ONCE,
                    AcpThemeControls.ButtonVariant.SECONDARY,
                    decision,
                    dialog);
            final JButton allowOnce = permissionButton(
                    "turboism-acp.permission.allow-once",
                    "permission.allow-once",
                    AcpListener.PermissionDecision.ALLOW_ONCE,
                    AcpThemeControls.ButtonVariant.SECONDARY,
                    decision,
                    dialog);
            final JButton allowSession = permissionButton(
                    "turboism-acp.permission.allow-session",
                    "permission.allow-session",
                    AcpListener.PermissionDecision.ALLOW_ALWAYS,
                    AcpThemeControls.ButtonVariant.PRIMARY,
                    decision,
                    dialog);
            if (request.options() != null) {
                final boolean canAllow = request.options().allowOnce() != null
                        || request.options().allowAlways() != null;
                allowOnce.setVisible(request.options().allowOnce() != null);
                allowSession.setVisible(canAllow);
                reject.setVisible(request.options().rejectOnce() != null);
            }
            final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
            buttons.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
            buttons.add(reject);
            buttons.add(allowOnce);
            buttons.add(allowSession);

            final JPanel content = new JPanel(new BorderLayout()) {
                @Override
                public void updateUI() {
                    super.updateUI();
                    if (themeReady) SwingUtilities.invokeLater(() -> applyThemeTree(this));
                }
            };
            content.add(body, BorderLayout.CENTER);
            content.add(buttons, BorderLayout.SOUTH);
            applyThemeTree(content);
            if (!formatted.toolBadge().isEmpty()) {
                // Keep secondary muted contrast on the tool identifier after tree theming.
                for (Component child : body.getComponents()) {
                    if (child instanceof JLabel lbl && formatted.toolBadge().equals(lbl.getText())) {
                        lbl.setForeground(AcpChatTheme.muted());
                    }
                }
            }
            dialog.getRootPane()
                    .registerKeyboardAction(
                            ignored -> dialog.dispose(),
                            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                            javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setContentPane(content);
            dialog.getRootPane().setDefaultButton(reject);
            dialog.pack();
            ensureMinimumSize(dialog, permissionDialogMinimum());
            dialog.setLocationRelativeTo(agentFrame);
            dialog.setVisible(true);
            return request.cancellation().isCancelled() ? AcpListener.PermissionDecision.CANCELLED : decision.get();
        } finally {
            if (detailContainer != null) detailContainer.stopAnimations();
            activePermissionDialog = null;
            cancellation.close();
            dialog.dispose();
        }
    }

    private JButton permissionButton(
            final String name,
            final String localizationKey,
            final AcpListener.PermissionDecision selected,
            final AcpThemeControls.ButtonVariant variant,
            final AtomicReference<AcpListener.PermissionDecision> decision,
            final JDialog dialog) {
        final JButton button = new JButton(localization.text(localizationKey));
        button.setName(name);
        AcpThemeControls.styleButton(button, variant);
        button.addActionListener(ignored -> {
            decision.set(selected);
            dialog.dispose();
        });
        return button;
    }

    static Dimension permissionDialogMinimum() {
        return new Dimension(PERMISSION_DIALOG_MINIMUM);
    }

    static void ensureMinimumSize(final Component component, final Dimension minimum) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(minimum, "minimum");
        component.setSize(
                Math.max(component.getWidth(), minimum.width), Math.max(component.getHeight(), minimum.height));
    }

    /**
     * Handles set quick command settings.
     *
     * @param settings the settings
     */
    public void setQuickCommandSettings(final AcpPluginSettings settings) {
        quickCommands = new AcpComposerPanel.OptionButton(localization.text(AcpQuickCommands.TITLE));
        quickCommands.setName(AcpQuickCommands.BUTTON_NAME);
        configureCompactButton(quickCommands);
        quickCommands.addActionListener(ignored ->
                AcpQuickCommands.show(agentFrame, localization, settings, prompt.getFont(), this::runQuickCommand));
        rebuildComposerOptions(currentConfigOptions);
    }

    boolean runQuickCommand(final String text) {
        if (!connected
                || dispatchingFollowUp
                || stopIntent != StopIntent.NONE
                || attachmentLoads > 0
                || !pendingAttachments.isEmpty()
                || text.isBlank()) return false;
        if (prompting) {
            followUps.addLast(text);
            refreshTaskStatus();
        } else {
            dispatchPrompt(text, false);
        }
        return true;
    }

    @Override
    public void showCommands(final List<String> commands, final boolean codex) {
        agentCommands = List.copyOf(commands);
        nativeCodex = codex;
        refreshCommands();
    }

    private void refreshCommands() {
        localCommands.clear();
        if (nativeCodex) {
            localCommands.put(NEW_COMMAND, newSession);
            composerOptionButtons.forEach((id, button) -> {
                final String command = CODEX_OPTIONS.get(id);
                if (command != null) localCommands.put(command, button);
            });
        }
        final List<String> commands = new ArrayList<>(agentCommands);
        commands.addAll(localCommands.keySet());
        slashCommands.setCommands(commands);
    }

    private void addPersistentToggle(final AcpConfigOption option) {
        final boolean enabled = NativeCodexProvider.ENABLED.equals(option.currentValue());
        final JButton button = new AcpComposerPanel.OptionButton(localization.text(PERSISTENT_LABEL));
        configureCompactButton(button);
        button.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, enabled);
        button.setSelected(enabled);
        button.setEnabled(connected && !configUpdating);
        button.setToolTipText(PERSISTENT_COMMAND);
        button.addActionListener(event -> {
            if (!connected || applyingOptions || configUpdating) return;
            showConfigUpdating(option.id());
            onConfig.accept(option.id(), enabled ? NativeCodexProvider.DISABLED : NativeCodexProvider.ENABLED);
        });
        composerOptionButtons.put(option.id(), button);
        composerOptions.add(button);
    }

    private void submitOrComplete() {
        if (!slashCommands.complete()) submitPrompt();
    }

    private void submitPrompt() {
        submitPrompt(prompting);
    }

    private void submitPrompt(final boolean immediate) {
        if (!connected || dispatchingFollowUp || immediate && !prompting) return;
        final String text = prompt.getText().strip();
        if ((text.isEmpty() && pendingAttachments.isEmpty()) || attachmentLoads > 0) return;
        final JButton local = localCommands.get(text);
        if (local != null && prompt.getText().startsWith(COMMAND_PREFIX)) {
            if (local.isEnabled() && pendingAttachments.isEmpty()) {
                prompt.setText(EMPTY_COMMAND);
                local.doClick();
            }
            return;
        }
        if (prompting) {
            if (stopIntent != StopIntent.NONE || text.isEmpty() || !pendingAttachments.isEmpty()) return;
            if (immediate) {
                stopIntent = StopIntent.REPLACE;
                followUps.addFirst(text);
            } else {
                followUps.addLast(text);
            }
            resetPromptHistory();
            prompt.setText("");
            refreshTaskStatus();
            prompt.requestFocusInWindow();
            if (immediate) onCancel.run();
            return;
        }
        dispatchPrompt(text, true);
    }

    private void dispatchPrompt(final String text, final boolean fromComposer) {
        final int selected = sessionList.getSelectedIndex();
        if (selected >= 0) {
            final SessionItem current = sessions.get(selected);
            final String preview = (text.isEmpty() ? pendingAttachments.get(0).name() : text).replaceAll("\\s+", " ");
            final String fallback = localization.format("session.label", selected + 1);
            final String title = current.label().equals(fallback)
                    ? preview.substring(0, safePrefixLength(preview, Math.min(48, preview.length())))
                    : current.label();
            final SessionItem updated = new SessionItem(
                    current.sessionId(), title, sessionDateTime(Instant.now().toString(), ZoneId.systemDefault()));
            sessionDisplay.put(updated.sessionId(), updated);
            applyingSessions = true;
            try {
                sessions.set(selected, updated);
            } finally {
                applyingSessions = false;
            }
        }
        submittedPrompt = fromComposer ? text : null;
        onPrompt.accept(text);
    }

    /**
     * Handles set attachment base directory.
     *
     * @param directory the directory
     */
    public void setAttachmentBaseDirectory(final java.nio.file.Path directory) {
        attachmentBaseDirectory = directory.toAbsolutePath().normalize();
    }

    /**
     * Handles attachments.
     *
     * @return the result
     */
    public List<AcpAttachment> attachments() {
        return List.copyOf(pendingAttachments);
    }

    private void configureAttachments() {
        attach.addActionListener(ignored -> {
            final javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
            chooser.setMultiSelectionEnabled(true);
            if (chooser.showOpenDialog(agentFrame) == javax.swing.JFileChooser.APPROVE_OPTION) {
                final java.io.File[] files = chooser.getSelectedFiles();
                loadAttachments(() -> {
                    if (files.length > AcpAttachment.MAX_COUNT)
                        throw new IllegalArgumentException(localization.text("attachment.limit"));
                    final List<AcpAttachment> result = new ArrayList<>();
                    for (java.io.File file : files) result.add(AcpAttachment.fromPath(file.toPath()));
                    return result;
                });
            }
        });
        final javax.swing.TransferHandler textHandler = prompt.getTransferHandler();
        prompt.setTransferHandler(new javax.swing.TransferHandler() {
            @Override
            public boolean canImport(final TransferSupport support) {
                return !prompting
                        && (support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
                                || support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor)
                                || textHandler.canImport(support));
            }

            @Override
            public boolean importData(final TransferSupport support) {
                if (prompting) return false;
                final var transfer = support.getTransferable();
                try {
                    if (transfer.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                        final Object value =
                                transfer.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                        if (!(value instanceof List<?> files)) return false;
                        final List<java.nio.file.Path> paths = new ArrayList<>();
                        for (Object file : files) if (file instanceof java.io.File f) paths.add(f.toPath());
                        loadAttachments(() -> {
                            if (paths.size() > AcpAttachment.MAX_COUNT)
                                throw new IllegalArgumentException(localization.text("attachment.limit"));
                            final List<AcpAttachment> result = new ArrayList<>();
                            for (var path : paths) result.add(AcpAttachment.fromPath(path));
                            return result;
                        });
                        return true;
                    }
                    if (transfer.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor)) {
                        final java.awt.Image image =
                                (java.awt.Image) transfer.getTransferData(java.awt.datatransfer.DataFlavor.imageFlavor);
                        loadAttachments(() -> List.of(AcpAttachment.fromClipboard(image)));
                        return true;
                    }
                    return textHandler.importData(support);
                } catch (Exception failure) {
                    attachmentFailure(failure);
                    return false;
                }
            }

            @Override
            public void exportToClipboard(
                    final javax.swing.JComponent source,
                    final java.awt.datatransfer.Clipboard clipboard,
                    final int action) {
                textHandler.exportToClipboard(source, clipboard, action);
            }

            @Override
            public int getSourceActions(final javax.swing.JComponent component) {
                return textHandler.getSourceActions(component);
            }
        });
    }

    private void loadAttachments(final java.util.concurrent.Callable<List<AcpAttachment>> loader) {
        if (prompting || attachmentLoads > 0) return;
        attachmentLoads++;
        attach.setEnabled(false);
        updateSendEnabled();
        new javax.swing.SwingWorker<List<AcpAttachment>, Void>() {
            @Override
            protected List<AcpAttachment> doInBackground() throws Exception {
                return loader.call();
            }

            @Override
            protected void done() {
                attachmentLoads--;
                if (!acceptingEvents.get()) return;
                try {
                    addAttachments(get());
                } catch (Exception failure) {
                    attachmentFailure(failure.getCause() == null ? failure : failure.getCause());
                }
                attach.setEnabled(!prompting && attachmentLoads == 0);
                updateSendEnabled();
            }
        }.execute();
    }

    void addAttachments(final List<AcpAttachment> attachments) {
        final long bytes = java.util.stream.Stream.concat(pendingAttachments.stream(), attachments.stream())
                .mapToLong(AcpAttachment::byteSize)
                .sum();
        if (pendingAttachments.size() + attachments.size() > AcpAttachment.MAX_COUNT || bytes > AcpAttachment.MAX_BYTES)
            throw new IllegalArgumentException(localization.text("attachment.limit"));
        pendingAttachments.addAll(attachments);
        refreshAttachmentStrip();
        updateSendEnabled();
    }

    private void refreshAttachmentStrip() {
        for (AcpAttachment attachment : pendingAttachments) {
            if (attachment.mimeType().startsWith("image/")
                    && !attachmentPreviews.containsKey(attachment)
                    && loadingPreviews.add(attachment)) {
                new javax.swing.SwingWorker<javax.swing.ImageIcon, Void>() {
                    @Override
                    protected javax.swing.ImageIcon doInBackground() throws Exception {
                        return attachment.preview();
                    }

                    @Override
                    protected void done() {
                        loadingPreviews.remove(attachment);
                        if (!acceptingEvents.get() || !pendingAttachments.contains(attachment)) return;
                        try {
                            attachmentPreviews.put(attachment, get());
                            refreshAttachmentStrip();
                        } catch (Exception failure) {
                            attachmentPreviews.put(attachment, null);
                        }
                    }
                }.execute();
            }
        }
        attachmentStrip.syncAttachments(pendingAttachments, attachmentPreviews, attachment -> {
            final AcpAttachmentCard chip =
                    new AcpAttachmentCard(attachment, localization.format("attachment.remove", attachment.name()));
            chip.addActionListener(ignored -> {
                if (prompting) return;
                pendingAttachments.remove(attachment);
                attachmentPreviews.remove(attachment);
                refreshAttachmentStrip();
                updateSendEnabled();
            });
            return chip;
        });
    }

    private void attachmentFailure(final Throwable failure) {
        final String message = localization.format("attachment.error", AcpClient.failureDetails(failure));
        agentStatus.setText(message);
        agentStatus.setToolTipText(message);
    }

    private void loadMarkdownImages(final TranscriptEntry entry) {
        if (entry.attachment || entry.requestedImages.size() >= MAX_INLINE_MARKDOWN_IMAGES) return;
        int scanStart = Math.min(entry.imageScanOffset, entry.content.length());
        while (scanStart > 0 && entry.content.charAt(scanStart - 1) != '\n') {
            scanStart--;
        }
        final Matcher images = MARKDOWN_IMAGE_LINE.matcher(entry.content);
        images.region(scanStart, entry.content.length());
        while (images.find() && entry.requestedImages.size() < MAX_INLINE_MARKDOWN_IMAGES) {
            final String reference = images.group(1);
            if (!entry.requestedImages.add(reference)) continue;
            final java.nio.file.Path path;
            try {
                java.nio.file.Path candidate = reference.startsWith("file:")
                        ? java.nio.file.Path.of(java.net.URI.create(reference))
                        : java.nio.file.Path.of(reference);
                if (!candidate.isAbsolute()) {
                    if (attachmentBaseDirectory == null || reference.contains("://")) continue;
                    candidate = attachmentBaseDirectory.resolve(candidate).normalize();
                }
                path = candidate;
            } catch (IllegalArgumentException failure) {
                continue;
            }
            new javax.swing.SwingWorker<LoadedInlineImage, Void>() {
                @Override
                protected LoadedInlineImage doInBackground() throws Exception {
                    final AcpAttachment attachment = AcpAttachment.fromPath(path);
                    return new LoadedInlineImage(attachment, attachment.preview());
                }

                @Override
                protected void done() {
                    if (!acceptingEvents.get() || !transcriptEntries.contains(entry)) return;
                    try {
                        final LoadedInlineImage loaded = get();
                        if (loaded == null || loaded.preview() == null) return;
                        final int before = entry.weight();
                        entry.inlineAttachments.put(reference, loaded.attachment());
                        entry.inlineImages.put(reference, loaded.preview());
                        transcriptChars += entry.weight() - before;
                        if (trimTranscript()) {
                            renderTranscript();
                        } else {
                            replaceRenderedEntry(entry, entry.renderedLength);
                        }
                    } catch (Exception failure) {
                        // Preserve the original Markdown reference when the local file cannot be previewed.
                    }
                }
            }.execute();
        }
        int committedEnd = entry.content.length();
        while (committedEnd > scanStart && entry.content.charAt(committedEnd - 1) != '\n') {
            committedEnd--;
        }
        entry.imageScanOffset = committedEnd;
    }

    @Override
    public void appendAttachment(final AcpAttachment attachment, final boolean user) {
        if (!acceptingEvents.get()) return;
        if (!user && AcpToolImageLabel.isToolImageLabel(attachment.name())) {
            final String key = AcpToolImageLabel.toolId(attachment.name());
            if (!tools.containsKey(key)) appendTool(key, localization.text("sender.tool"), UNKNOWN_TOOL_KIND, "");
            final var owner = tools.get(key);
            if (owner != null) {
                owner.previews.add(new ToolPreview(attachment));
                trimToolImages();
                refreshToolEntry(owner, isNearBottom());
            }
            return;
        }
        final boolean isImage = attachment.mimeType().startsWith("image/");
        final TranscriptEntry entry = new TranscriptEntry(
                user ? Sender.USER : Sender.AGENT, "", "", "", new StringBuilder(attachment.name()));
        entry.attachment = true;
        entry.startsUserTurn = user
                && (attachmentStartsTurn
                        || transcriptEntries.isEmpty()
                        || transcriptEntries.get(transcriptEntries.size() - 1).sender != Sender.USER);
        attachmentStartsTurn = false;
        entry.attachmentData = attachment;
        entry.loadingImage = isImage;
        transcriptEntries.add(entry);
        transcriptChars += entry.weight();
        trimTranscript();
        renderTranscript();
        if (!isImage) return;
        new javax.swing.SwingWorker<javax.swing.ImageIcon, Void>() {
            @Override
            protected javax.swing.ImageIcon doInBackground() throws Exception {
                return attachment.preview();
            }

            @Override
            protected void done() {
                entry.loadingImage = false;
                if (!acceptingEvents.get() || !transcriptEntries.contains(entry)) return;
                try {
                    final int previousWeight = entry.weight();
                    entry.image = get();
                    transcriptChars += entry.weight() - previousWeight;
                    trimTranscript();
                } catch (Exception failure) {
                    entry.content.append(" · ").append(localization.text(PREVIEW_UNAVAILABLE));
                }
                renderTranscript();
            }
        }.execute();
    }

    /**
     * Installs the conversation composer contract: unmodified Enter submits, while Shift+Enter,
     * Ctrl+Enter, and Ctrl+Shift+Enter retain multiline editing. Enter remains available to the
     * platform input method while it owns uncommitted composition text.
     */
    static AtomicBoolean configurePromptKeys(final JTextArea input, final Runnable submit) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(submit, "submit");
        input.enableInputMethods(true);
        final AtomicBoolean composing = new AtomicBoolean();
        input.addInputMethodListener(new InputMethodListener() {
            @Override
            public void inputMethodTextChanged(final InputMethodEvent event) {
                composing.set(hasUncommittedText(event.getText(), event.getCommittedCharacterCount()));
            }

            @Override
            public void caretPositionChanged(final InputMethodEvent event) {
                // Text-change callbacks own the composition lifetime.
            }
        });
        input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), SEND_ACTION);
        input.getActionMap().put(SEND_ACTION, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!composing.get()) submit.run();
            }
        });
        final int[] newlineModifiers = {
            InputEvent.SHIFT_DOWN_MASK,
            InputEvent.CTRL_DOWN_MASK,
            InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK
        };
        input.getActionMap().put(DefaultEditorKit.insertBreakAction, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!composing.get() && input.isEditable() && input.isEnabled()) {
                    input.replaceSelection("\n");
                }
            }
        });
        for (int modifiers : newlineModifiers) {
            input.getInputMap()
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, modifiers), DefaultEditorKit.insertBreakAction);
        }
        return composing;
    }

    private void bindPromptHistory(final int key, final String movement, final AtomicBoolean composing) {
        final KeyStroke stroke = KeyStroke.getKeyStroke(key, 0);
        prompt.getInputMap().put(stroke, stroke);
        prompt.getActionMap().put(stroke, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (composing.get()) return;
                final boolean older = key == KeyEvent.VK_UP;
                if (slashCommands.move(older)) return;
                if (atPromptBoundary(older) && recallPrompt(older)) return;
                final var action = prompt.getActionMap().get(movement);
                if (action != null) action.actionPerformed(event);
            }
        });
    }

    /** Preserves caret movement across wrapped lines and explicit line breaks. */
    private boolean atPromptBoundary(final boolean older) {
        if (prompt.getSelectionStart() != prompt.getSelectionEnd()) return false;
        final int caret = prompt.getCaretPosition();
        final int end = prompt.getDocument().getLength();
        if (caret == (older ? 0 : end)) return true;
        try {
            return older
                    ? javax.swing.text.Utilities.getRowStart(prompt, caret) == 0
                    : javax.swing.text.Utilities.getRowEnd(prompt, caret) == end;
        } catch (final javax.swing.text.BadLocationException ignored) {
            return false;
        }
    }

    private boolean recallPrompt(final boolean older) {
        if (!older && recalledPrompt == null) return false;
        final int step = older ? -1 : 1;
        final int start = recalledPrompt == null ? transcriptEntries.size() : transcriptEntries.indexOf(recalledPrompt);
        for (int index = start + step; index >= 0 && index < transcriptEntries.size(); index += step) {
            final TranscriptEntry entry = transcriptEntries.get(index);
            if (entry.sender != Sender.USER || entry.attachment) continue;
            if (recalledPrompt == null) promptDraft = prompt.getText();
            recalledPrompt = entry;
            prompt.setText(entry.content.toString());
            prompt.setCaretPosition(prompt.getDocument().getLength());
            return true;
        }
        if (!older) {
            prompt.setText(promptDraft);
            prompt.setCaretPosition(prompt.getDocument().getLength());
            resetPromptHistory();
        }
        return recalledPrompt != null || !older;
    }

    private void resetPromptHistory() {
        recalledPrompt = null;
        promptDraft = null;
    }

    static boolean hasUncommittedText(final AttributedCharacterIterator text, final int committedCharacters) {
        return text != null && committedCharacters < text.getEndIndex() - text.getBeginIndex();
    }

    private static void installComposerFocusBridge(
            final AcpComposerPanel panel, final JScrollPane promptScroll, final JTextArea input) {
        final MouseAdapter focusInput = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || !input.isEnabled()) return;
                if (event.getSource() != input) {
                    input.setCaretPosition(input.getDocument().getLength());
                }
                input.requestFocusInWindow();
            }
        };
        panel.addMouseListener(focusInput);
        promptScroll.addMouseListener(focusInput);
        promptScroll.getViewport().addMouseListener(focusInput);
        input.addMouseListener(focusInput);
        input.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(final java.awt.event.FocusEvent event) {
                panel.setInputFocused(true);
            }

            @Override
            public void focusLost(final java.awt.event.FocusEvent event) {
                panel.setInputFocused(false);
            }
        });
    }

    private void restoreFollowUps() {
        stopIntent = StopIntent.NONE;
        dispatchingFollowUp = false;
        if (followUps.isEmpty()) return;
        final String draft = prompt.getText();
        if (!draft.isEmpty()) followUps.addLast(draft);
        prompt.setText(String.join(DRAFT_SEPARATOR, followUps));
        followUps.clear();
    }

    private void setConversationControls(final boolean connectionReady, final boolean busy) {
        if (!connectionReady) slashCommands.hide();
        if (!busy) restoreFollowUps();
        updateSendEnabled();
        attach.setEnabled(!busy && attachmentLoads == 0);
        composerAgent.setEnabled(!connecting && !busy);
        composerPermissionMode.setEnabled(true);
        newSession.setEnabled(connectionReady && !busy && !creatingSession);
        reloadSession.setEnabled(connectionReady && !busy && durableSessionsAvailable);
        sessionList.setEnabled(!connecting && !busy && (localHistory || connectionReady && durableSessionsAvailable));
        composerOptionButtons.values().forEach(button -> button.setEnabled(connectionReady && !configUpdating));
    }

    private void updateSendEnabled() {
        final boolean ready = connected && !dispatchingFollowUp && stopIntent == StopIntent.NONE;
        final boolean hasText = !prompt.getText().isBlank();
        final boolean offerFollowUp =
                ready && prompting && hasText && attachmentLoads == 0 && pendingAttachments.isEmpty();
        waitToSend.setVisible(offerFollowUp);
        sendNow.setVisible(offerFollowUp);
        cancel.setEnabled(ready && prompting);
        send.setEnabled(ready && !prompting && attachmentLoads == 0 && (hasText || !pendingAttachments.isEmpty()));
        submitSlot.setStopMode(dispatchingFollowUp || prompting);
    }

    /**
     * Updates the compact connection state and mirrors each state transition into the transcript.
     * Repeating the same callback is ignored so reconnect races cannot flood the conversation.
     */
    private void showLifecycleStatus(final String localizationKey, final StatusTone tone) {
        final String text = localization.text(localizationKey);
        currentStatusTone = tone;
        setStatusText(text, statusColor(tone));
        if (recordLifecycleMessage(lastLifecycleMessage, text)) {
            lastLifecycleMessage = text;
            appendSystem(text);
        }
    }

    static boolean recordLifecycleMessage(final String previous, final String next) {
        return next != null && !next.isEmpty() && !next.equals(previous);
    }

    private void setStatusText(final String text, final Color color) {
        taskState = "";
        connectionDot.setPulsing(false);
        connectionDot.setText("●");
        settingsConnectionDot.setPulsing(false);
        settingsConnectionDot.setText("●");
        agentStatus.setToolTipText(null);
        agentStatus.setText(text);
        settingsStatus.setToolTipText(text);
        settingsStatus.setText(text);
        connectionDot.setForeground(color);
        settingsConnectionDot.setForeground(color);
    }

    private long elapsedTaskMillis() {
        return Math.max(0L, (taskClock.getAsLong() - taskStartedNanos) / NANOS_PER_MILLI);
    }

    private long elapsedTaskSeconds() {
        return taskState.equals(WORKING_STATE)
                ? Math.max(0, (taskClock.getAsLong() - taskStartedNanos) / 1_000_000_000L)
                : taskElapsedSeconds;
    }

    private void finishTask(final String state, final String error) {
        taskElapsedSeconds = elapsedTaskSeconds();
        turnMeter.finishTurn();
        taskState = state;
        taskError = error.replaceAll("[\\r\\n\\t]+", " ").strip();
        refreshTaskStatus();
    }

    void refreshTaskStatus() {
        if (!acceptingEvents.get()) return;
        refreshTpsPill();
        if (taskState.isEmpty()) return;
        final long seconds = elapsedTaskSeconds();
        final String duration = seconds >= 60 ? seconds / 60 + "m" + seconds % 60 + "s" : seconds + "s";
        final boolean working = taskState.equals(WORKING_STATE);
        final String statusKey = TASK_PREFIX + taskState;
        final String text = working && stopIntent == StopIntent.REPLACE
                ? localization.text(INTERRUPTING_STATUS)
                : working && !followUps.isEmpty()
                        ? localization.format(QUEUED_STATUS, duration, followUps.size())
                        : localization.format(statusKey, duration, taskError).strip();
        agentStatus.setText(text);
        agentStatus.setToolTipText(text);
        settingsStatus.setText(text);
        settingsStatus.setToolTipText(text);
        final Color dotColor = taskState.equals("failed") ? AcpChatTheme.error() : AcpChatTheme.success();
        connectionDot.setForeground(dotColor);
        connectionDot.setPulsing(working);
        settingsConnectionDot.setForeground(dotColor);
        settingsConnectionDot.setPulsing(working);
        connectionDot.setText("●");
        settingsConnectionDot.setText("●");
    }

    static String selectedConfigValue(final JComboBox<AcpConfigOption.Choice> combo) {
        final Object selected = combo.getEditor().getItem();
        if (selected instanceof AcpConfigOption.Choice choice) {
            return "unavailable".equals(choice.value()) ? null : choice.value();
        }
        if (selected instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }

    private void appendSystem(final String text) {
        appendEntry(Sender.SYSTEM, null, null, null, text, false);
    }

    private void appendError(final String text) {
        appendEntry(Sender.ERROR, null, null, null, text, false);
    }

    private void appendEntry(
            final Sender sender,
            final String id,
            final String title,
            final String kind,
            final String text,
            final boolean coalesce) {
        if (!acceptingEvents.get() || text == null || text.isEmpty()) return;
        final boolean stickToBottom = isNearBottom();
        final TranscriptEntry previous =
                transcriptEntries.isEmpty() ? null : transcriptEntries.get(transcriptEntries.size() - 1);
        if (coalesce && previous != null && previous.sender == sender && !previous.attachment) {
            previous.content.append(text);
            transcriptChars += text.length();
            if (trimTranscript()) {
                renderTranscript();
            } else if (isActivity(sender)) {
                updateActivityGroupAt(transcriptEntries.size() - 1);
            } else {
                appendRenderedText(previous);
            }
            scheduleScrollToBottom(stickToBottom);
            return;
        }
        final TranscriptEntry entry = new TranscriptEntry(
                sender,
                Objects.requireNonNullElse(id, ""),
                Objects.requireNonNullElse(title, ""),
                Objects.requireNonNullElse(kind, ""),
                new StringBuilder(text),
                sender == Sender.USER || sender == Sender.AGENT ? currentMessageTimestamp(sender) : "");
        transcriptEntries.add(entry);
        transcriptChars += entry.weight();
        if (trimTranscript()) {
            renderTranscript();
        } else if (isActivity(sender)) {
            updateActivityGroupAt(transcriptEntries.size() - 1);
        } else {
            appendRenderedEntry(entry);
        }
        scheduleScrollToBottom(stickToBottom);
    }

    private static boolean isActivity(final Sender sender) {
        return sender == Sender.THINKING || sender == Sender.TOOL;
    }

    private boolean isNearBottom() {
        final javax.swing.JScrollBar bar = transcriptScroll.getVerticalScrollBar();
        if (bar == null) return true;
        if (readingHistory || bar.getValueIsAdjusting()) return false;
        return bar.getMaximum() - (bar.getValue() + bar.getVisibleAmount()) <= STICKY_SCROLL_THRESHOLD_PX;
    }

    private void cancelAutoScroll() {
        scrollGeneration++;
        scrollToBottomScheduled = false;
        scrollTrack.stop();
    }

    private void scheduleScrollToBottom(final boolean shouldScroll) {
        scheduleScrollToBottom(shouldScroll, false);
    }

    private void scheduleScrollToBottom(final boolean shouldScroll, final boolean smooth) {
        if (!shouldScroll || scrollToBottomScheduled) return;
        scrollToBottomScheduled = true;
        final long generation = scrollGeneration;
        SwingUtilities.invokeLater(() -> {
            if (generation != scrollGeneration) return;
            scrollToBottomScheduled = false;
            if (!acceptingEvents.get()) return;
            final javax.swing.JScrollBar bar = transcriptScroll.getVerticalScrollBar();
            if (bar == null || bar.getValueIsAdjusting()) return;
            final int target = Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
            if (!smooth
                    || AcpMotion.isReduceMotion()
                    || !transcriptScroll.isShowing()
                    || Math.abs(target - bar.getValue()) <= SMOOTH_SCROLL_MIN_DELTA_PX) {
                scrollTrack.stop();
                bar.setValue(bar.getMaximum());
                return;
            }
            scrollTrack.snapTo(bar.getValue());
            scrollTrack.animateTo(
                    target,
                    AcpMotion.SCROLL_TO_BOTTOM_MS,
                    AcpMotion.EMPHASIZED,
                    () -> {
                        if (!acceptingEvents.get() || bar.getValueIsAdjusting()) {
                            scrollTrack.stop();
                            return;
                        }
                        bar.setValue((int) Math.round(scrollTrack.value()));
                    },
                    () -> {
                        if (acceptingEvents.get() && !bar.getValueIsAdjusting()) {
                            bar.setValue(bar.getMaximum());
                        }
                    });
        });
    }

    private boolean trimTranscript() {
        boolean changed = false;
        while ((transcriptChars > MAX_TRANSCRIPT_CHARS || transcriptEntries.size() > MAX_TRANSCRIPT_ENTRIES)
                && transcriptEntries.size() > 1) {
            final int removalIndex = transcriptRemovalIndex();
            final boolean wasGroupStart =
                    removalIndex == 0 || !isActivity(transcriptEntries.get(removalIndex - 1).sender);
            final TranscriptEntry removed = transcriptEntries.remove(removalIndex);
            if (wasGroupStart
                    && isActivity(removed.sender)
                    && removalIndex < transcriptEntries.size()
                    && isActivity(transcriptEntries.get(removalIndex).sender)) {
                transcriptEntries.get(removalIndex).expanded = removed.expanded;
            }
            transcriptChars -= removed.weight();
            removeToolEntry(removed);
            changed = true;
        }
        if (transcriptChars > MAX_TRANSCRIPT_CHARS && !transcriptEntries.isEmpty()) {
            final TranscriptEntry first = transcriptEntries.get(0);
            final int excess = transcriptChars - MAX_TRANSCRIPT_CHARS;
            final int removed = safePrefixLength(first.content, excess);
            first.content.delete(0, removed);
            first.imageScanOffset = Math.max(0, first.imageScanOffset - removed);
            transcriptChars -= removed;
            changed |= removed > 0;
        }
        return changed;
    }

    private void removeToolEntry(final TranscriptEntry entry) {
        if (entry.sender == Sender.TOOL && isToolRunningStatus(entry.toolStatus)) {
            runningToolCount = Math.max(0, runningToolCount - 1);
            if (runningToolCount == 0) activitySpinnerStep = 0;
        }
        if (entry.id.isBlank()) return;
        tools.remove(entry.id, entry);
    }

    private int transcriptRemovalIndex() {
        int oldestOutput = -1;
        for (int index = 0; index < transcriptEntries.size() - 1; index++) {
            final var entry = transcriptEntries.get(index);
            if (isActivity(entry.sender) && !entry.expanded) return index;
            if (!entry.startsUserTurn && oldestOutput < 0) oldestOutput = index;
        }
        return Math.max(0, oldestOutput);
    }

    static int safePrefixLength(final CharSequence text, final int requested) {
        if (requested <= 0 || text.length() == 0) return 0;
        if (requested >= text.length()) return text.length();
        final Matcher graphemes = GRAPHEME.matcher(text);
        while (graphemes.find()) {
            if (graphemes.end() >= requested) return graphemes.end();
        }
        return text.length();
    }

    private void appendRenderedEntry(final TranscriptEntry entry) {
        if (entry.sender == Sender.USER) transcriptScroll.repaint();
        final StyledDocument document = transcript.getStyledDocument();
        try {
            renderEntry(document, entry, document.getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        }
    }

    private void appendRenderedText(final TranscriptEntry entry) {
        // Only the trailing line of the current message is re-rendered, so a stream chunk
        // costs its own length instead of the whole message.
        if (appendIncrementalEntry(entry)) {
            return;
        }
        replaceRenderedEntry(entry, entry.renderedLength);
    }

    private boolean appendIncrementalEntry(final TranscriptEntry entry) {
        final AcpMessageRenderer.StreamRender stream = entry.stream;
        if (stream == null || entry.renderedStart < 0 || entry.image != null) {
            return false;
        }
        final StyledDocument document = transcript.getStyledDocument();
        try {
            if (entry.renderedStart + entry.renderedLength > document.getLength()) {
                return false;
            }
            final int tailStart = stream.tailDocumentStart();
            final int previousLength = entry.renderedLength;
            final int contentEndBefore = entry.renderedStart + previousLength - entry.renderedFooterLength;
            if (contentEndBefore < tailStart || contentEndBefore > document.getLength()) {
                return false;
            }
            if (entry.renderedFooterLength > 0) {
                document.remove(contentEndBefore, entry.renderedFooterLength);
                entry.renderedFooterLength = 0;
            }
            if (!AcpMessageRenderer.append(
                    document,
                    stream,
                    entry.content,
                    contentAttributes(entry.sender),
                    entry.sender == Sender.AGENT,
                    entry.inlineImages)) {
                return false;
            }
            final int tailEnd = stream.tailDocumentStart() + stream.tailLength();
            applyEntryParagraphs(entry, document, tailStart, tailEnd - tailStart, tailEnd - entry.renderedStart);
            final int footerLen = insertEntryTimestamp(document, entry, tailEnd);
            entry.renderedFooterLength = footerLen;
            entry.renderedLength = (tailEnd - entry.renderedStart) + footerLen;
            document.setParagraphAttributes(document.getLength(), 0, new SimpleAttributeSet(), true);
            shiftRenderedEntriesAfter(entry, entry.renderedLength - previousLength);
            return true;
        } catch (javax.swing.text.BadLocationException failure) {
            return false;
        }
    }

    private void replaceRenderedEntry(final TranscriptEntry entry, final int previousRenderedLength) {
        final StyledDocument document = transcript.getStyledDocument();
        try {
            if (entry.renderedStart < 0
                    || entry.renderedLength != previousRenderedLength
                    || entry.renderedStart + entry.renderedLength > document.getLength()) {
                renderTranscript();
                return;
            }
            final int previousLength = entry.renderedLength;
            document.remove(entry.renderedStart, previousLength);
            renderEntry(document, entry, entry.renderedStart);
            shiftRenderedEntriesAfter(entry, entry.renderedLength - previousLength);
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        }
    }

    private void shiftRenderedEntriesAfter(final TranscriptEntry changed, final int delta) {
        final int idx = transcriptEntries.indexOf(changed);
        if (idx >= 0) shiftRenderedEntriesFromIndex(idx + 1, delta);
    }

    private void shiftRenderedEntriesFromIndex(final int startIndex, final int delta) {
        if (delta == 0) return;
        for (int index = Math.max(0, startIndex); index < transcriptEntries.size(); index++) {
            final TranscriptEntry entry = transcriptEntries.get(index);
            if (entry.renderedStart >= 0) {
                entry.renderedStart += delta;
                if (entry.stream != null) entry.stream.shift(delta);
            }
        }
    }

    /**
     * Updates one unified activity group (consecutive thinking and tool entries) in-place inside
     * the document, skipping document edits completely when a collapsed group's summary is
     * unchanged.
     */
    private void updateActivityGroupAt(final int memberIndex) {
        if (memberIndex < 0 || memberIndex >= transcriptEntries.size()) return;
        int groupStart = memberIndex;
        while (groupStart > 0 && isActivity(transcriptEntries.get(groupStart - 1).sender)) {
            groupStart--;
        }
        int groupEnd = memberIndex + 1;
        while (groupEnd < transcriptEntries.size() && isActivity(transcriptEntries.get(groupEnd).sender)) {
            groupEnd++;
        }
        final List<TranscriptEntry> group = transcriptEntries.subList(groupStart, groupEnd);
        final TranscriptEntry first = group.get(0);
        final StyledDocument document = transcript.getStyledDocument();
        final javax.swing.text.DefaultCaret defaultCaret =
                transcript.getCaret() instanceof javax.swing.text.DefaultCaret dc ? dc : null;
        final int previousCaretPolicy = defaultCaret == null ? -1 : defaultCaret.getUpdatePolicy();
        if (defaultCaret != null) {
            defaultCaret.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        try {
            if (first.renderedStart < 0) {
                if (groupEnd == transcriptEntries.size()) {
                    renderActivityGroup(document, group, document.getLength());
                    return;
                }
                renderTranscript();
                return;
            }
            if (!first.expanded) {
                final String nextSummary = activitySummaryText(group);
                final boolean nextFailed = activityHasFailure(group);
                if (!first.cachedExpanded
                        && nextSummary.equals(first.cachedSummary)
                        && nextFailed == first.cachedFailed) {
                    if (!AcpMotion.isReduceMotion() && activityHasRunning(group)) {
                        repaintActivityRange(first.renderedStart, first.renderedLength);
                    }
                    return;
                }
            }
            if (first.renderedStart + first.renderedLength > document.getLength()) {
                renderTranscript();
                return;
            }
            final int oldLength = first.renderedLength;
            document.remove(first.renderedStart, oldLength);
            renderActivityGroup(document, group, first.renderedStart);
            shiftRenderedEntriesFromIndex(groupEnd, first.renderedLength - oldLength);
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        } finally {
            if (defaultCaret != null) {
                defaultCaret.setUpdatePolicy(previousCaretPolicy);
            }
        }
    }

    private void renderTranscript() {
        transcriptScroll.repaint();
        final StyledDocument document = transcript.getStyledDocument();
        try {
            document.remove(0, document.getLength());
            for (TranscriptEntry entry : transcriptEntries) {
                entry.renderedStart = -1;
                entry.renderedLength = 0;
                entry.renderedFooterLength = 0;
                entry.stream = null;
                entry.cachedSummary = "";
                entry.cachedFailed = false;
                entry.cachedExpanded = false;
            }
            for (int index = 0; index < transcriptEntries.size(); ) {
                final TranscriptEntry entry = transcriptEntries.get(index++);
                if (isActivity(entry.sender)) {
                    final List<TranscriptEntry> group = new ArrayList<>();
                    group.add(entry);
                    while (index < transcriptEntries.size()) {
                        final TranscriptEntry next = transcriptEntries.get(index);
                        if (isActivity(next.sender)) group.add(next);
                        else break;
                        index++;
                    }
                    renderActivityGroup(document, group, document.getLength());
                } else {
                    renderEntry(document, entry, document.getLength());
                }
            }
        } catch (javax.swing.text.BadLocationException failure) {
            transcript.setText("");
        }
    }

    private void renderEntry(final StyledDocument document, final TranscriptEntry entry, final int start)
            throws javax.swing.text.BadLocationException {
        final int before = document.getLength();
        if (entry.image != null) {
            final SimpleAttributeSet imageStyle = new SimpleAttributeSet();
            StyleConstants.setIcon(imageStyle, entry.image);
            imageStyle.addAttribute(IMAGE_SOURCE, new ImageSource(entry.attachmentData, entry.image));
            document.insertString(start, " ", imageStyle);
            document.insertString(start + 1, "\n", contentAttributes(entry.sender));
        }
        AcpMessageRenderer.StreamRender stream = null;
        final boolean standaloneCheckpoint =
                entry.sender == Sender.SYSTEM && entry.checkpoint != null && entry.content.isEmpty();
        if (!suppressAttachmentCaption(entry) && !standaloneCheckpoint) {
            stream = AcpMessageRenderer.insert(
                    document,
                    document.getLength() == before ? start : start + 2,
                    renderedEntry(entry),
                    contentAttributes(entry.sender),
                    entry.sender == Sender.AGENT,
                    entry.inlineImages);
        }
        final int contentLength = document.getLength() - before;
        entry.renderedStart = start;
        entry.stream = entry.image == null ? stream : null;
        applyEntryParagraphs(entry, document, start, contentLength, contentLength);
        final int footerLen = insertEntryTimestamp(document, entry, start + contentLength);
        final int checkpointLen = insertEntryCheckpoint(document, entry, start + contentLength + footerLen);
        entry.renderedFooterLength = footerLen + checkpointLen;
        entry.renderedLength = contentLength + entry.renderedFooterLength;
        document.setParagraphAttributes(document.getLength(), 0, new SimpleAttributeSet(), true);
    }

    private static boolean suppressAttachmentCaption(final TranscriptEntry entry) {
        return entry.attachment
                && (entry.image != null || entry.loadingImage)
                && AcpToolImageLabel.isToolImageLabel(entry.content.toString());
    }

    private int insertEntryTimestamp(final StyledDocument document, final TranscriptEntry entry, final int offset)
            throws javax.swing.text.BadLocationException {
        if ((entry.sender != Sender.USER && entry.sender != Sender.AGENT)
                || entry.attachment
                || entry.timestampText.isEmpty()) {
            return 0;
        }
        final String line = entry.timestampText + "\n";
        final SimpleAttributeSet charStyle = new SimpleAttributeSet();
        final Font baseFont = transcript.getFont();
        StyleConstants.setFontFamily(charStyle, baseFont.getFamily());
        StyleConstants.setFontSize(
                charStyle, Math.round(Math.max(TIMESTAMP_MIN_FONT_SIZE, baseFont.getSize2D() - TIMESTAMP_FONT_DELTA)));
        StyleConstants.setForeground(charStyle, secondaryForeground());
        StyleConstants.setBold(charStyle, false);
        StyleConstants.setItalic(charStyle, false);
        document.insertString(offset, line, charStyle);

        final SimpleAttributeSet paraStyle = new SimpleAttributeSet();
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
        if (entry.sender == Sender.USER) {
            StyleConstants.setAlignment(paraStyle, StyleConstants.ALIGN_RIGHT);
            StyleConstants.setLeftIndent(paraStyle, 12F);
            StyleConstants.setRightIndent(paraStyle, 4F);
            StyleConstants.setSpaceAbove(paraStyle, 0F);
            StyleConstants.setSpaceBelow(paraStyle, 6F);
        } else {
            StyleConstants.setAlignment(paraStyle, StyleConstants.ALIGN_LEFT);
            StyleConstants.setLeftIndent(paraStyle, 4F);
            StyleConstants.setRightIndent(paraStyle, 12F);
            StyleConstants.setSpaceAbove(paraStyle, 2F);
            StyleConstants.setSpaceBelow(paraStyle, entry.checkpoint == null ? 8F : 2F);
        }
        document.setParagraphAttributes(offset, line.length(), paraStyle, true);
        return line.length();
    }

    private int insertEntryCheckpoint(final StyledDocument document, final TranscriptEntry entry, final int offset)
            throws javax.swing.text.BadLocationException {
        final TurnCheckpointState checkpoint = entry.checkpoint;
        if (checkpoint == null) {
            return 0;
        }
        final int before = document.getLength();
        final Font baseFont = transcript.getFont();
        final int metaFontSize =
                Math.round(Math.max(TIMESTAMP_MIN_FONT_SIZE, baseFont.getSize2D() - TIMESTAMP_FONT_DELTA));
        final SimpleAttributeSet metaStyle = new SimpleAttributeSet();
        StyleConstants.setFontFamily(metaStyle, baseFont.getFamily());
        StyleConstants.setFontSize(metaStyle, metaFontSize);
        StyleConstants.setForeground(metaStyle, secondaryForeground());
        StyleConstants.setBold(metaStyle, false);
        StyleConstants.setItalic(metaStyle, false);

        final String summaryText = checkpoint.labelsSummary().isEmpty()
                ? localization.format("checkpoint.summary.steps-only", checkpoint.stepCount())
                : localization.format(
                        "checkpoint.summary.steps-with-labels", checkpoint.stepCount(), checkpoint.labelsSummary());
        final String statusTag = checkpointStatusTag(checkpoint);
        final String prefix = statusTag.isEmpty() ? summaryText : summaryText + AGENT_SEPARATOR + statusTag;
        document.insertString(offset, prefix, metaStyle);

        final String actionLabel = checkpointActionLabel(checkpoint);
        if (!actionLabel.isEmpty()) {
            document.insertString(document.getLength(), AGENT_SEPARATOR, metaStyle);
            final SimpleAttributeSet actionStyle = new SimpleAttributeSet(metaStyle);
            final boolean clickable = checkpoint.actionable() && !prompting;
            if (clickable) {
                StyleConstants.setForeground(actionStyle, AcpChatTheme.highlight());
                StyleConstants.setBold(actionStyle, true);
                StyleConstants.setUnderline(actionStyle, true);
                actionStyle.addAttribute(CHECKPOINT_ACTION, checkpoint.id());
            }
            document.insertString(document.getLength(), actionLabel, actionStyle);
        }
        document.insertString(document.getLength(), "\n", metaStyle);

        final int inserted = document.getLength() - before;
        final SimpleAttributeSet paraStyle = new SimpleAttributeSet();
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
        StyleConstants.setAlignment(paraStyle, StyleConstants.ALIGN_LEFT);
        StyleConstants.setLeftIndent(paraStyle, 4F);
        StyleConstants.setRightIndent(paraStyle, 12F);
        StyleConstants.setSpaceAbove(paraStyle, 1F);
        StyleConstants.setSpaceBelow(paraStyle, 8F);
        document.setParagraphAttributes(offset, inserted, paraStyle, true);
        return inserted;
    }

    private String checkpointStatusTag(final TurnCheckpointState checkpoint) {
        return switch (checkpoint.status()) {
            case READY, HISTORICAL -> "";
            case ROLLED_BACK -> localization.text("checkpoint.status.undone-tag");
            case SUBSEQUENT_EDITS ->
                localization.format("checkpoint.status.subsequent-edits", checkpoint.subsequentSteps());
            case INVALIDATED ->
                switch (checkpoint.invalidationReason()) {
                    case DOCUMENT_CHANGED -> localization.text("checkpoint.invalid.document-changed");
                    case UNAVAILABLE -> localization.text("checkpoint.invalid.unavailable");
                    case HISTORY_CHANGED, DIVERGED, CURSOR_BEFORE_TURN, NONE ->
                        localization.text("checkpoint.invalid.stale");
                };
        };
    }

    private String checkpointActionLabel(final TurnCheckpointState checkpoint) {
        return switch (checkpoint.status()) {
            case READY -> localization.text("checkpoint.action.undo");
            case ROLLED_BACK -> localization.text("checkpoint.action.redo");
            case SUBSEQUENT_EDITS -> localization.text("checkpoint.action.undo-with-confirm");
            case INVALIDATED, HISTORICAL -> "";
        };
    }

    private void stampLatestAgentTimestamp(final long elapsedMillis) {
        for (int index = transcriptEntries.size() - 1; index >= 0; index--) {
            final TranscriptEntry entry = transcriptEntries.get(index);
            if (entry.sender == Sender.USER) return;
            if (entry.sender == Sender.AGENT && !entry.attachment) {
                final String base = currentMessageTimestamp(Sender.AGENT);
                final String refreshed = elapsedMillis >= 0L
                        ? base + AGENT_SEPARATOR + AcpTurnMeter.formatDurationMillis(elapsedMillis)
                        : base;
                if (!refreshed.equals(entry.timestampText)) {
                    entry.timestampText = refreshed;
                    replaceRenderedEntry(entry, entry.renderedLength);
                }
                return;
            }
        }
    }

    private String currentMessageTimestamp(Sender sender) {
        final String time = formatMessageTimestamp(Instant.now(), ZoneId.systemDefault(), localization.locale());
        return sender == Sender.AGENT && replyAgent != null ? replyAgent + AGENT_SEPARATOR + time : time;
    }

    static String formatMessageTimestamp(final Instant instant, final ZoneId zone, final java.util.Locale locale) {
        final java.util.Locale effective = locale == null ? java.util.Locale.getDefault() : locale;
        return DateTimeFormatter.ofPattern(MESSAGE_TIMESTAMP_PATTERN, effective)
                .withZone(zone)
                .format(instant);
    }

    /** Applies the entry-level paragraph attributes over a rendered content range. */
    private void applyEntryParagraphs(
            final TranscriptEntry entry,
            final StyledDocument document,
            final int start,
            final int length,
            final int contentLength)
            throws javax.swing.text.BadLocationException {
        if (length <= 0 && contentLength <= 0) {
            return;
        }
        if (entry.sender == Sender.USER) {
            final SimpleAttributeSet userMiddle = new SimpleAttributeSet();
            userMiddle.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, AcpChatTheme.messageSurface());
            userMiddle.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
            userMiddle.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
            StyleConstants.setAlignment(userMiddle, StyleConstants.ALIGN_RIGHT);
            StyleConstants.setLeftIndent(userMiddle, 12F);
            StyleConstants.setRightIndent(userMiddle, 12F);
            StyleConstants.setSpaceAbove(userMiddle, 2F);
            StyleConstants.setSpaceBelow(userMiddle, 2F);
            document.setParagraphAttributes(entry.renderedStart, contentLength, userMiddle, false);

            final javax.swing.text.Element firstPara = document.getParagraphElement(entry.renderedStart);
            final int lastPos = Math.max(entry.renderedStart, entry.renderedStart + contentLength - 1);
            final javax.swing.text.Element lastPara = document.getParagraphElement(lastPos);
            if (firstPara == lastPara) {
                final SimpleAttributeSet single = new SimpleAttributeSet();
                single.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.TRUE);
                single.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.TRUE);
                StyleConstants.setSpaceAbove(single, 16F);
                StyleConstants.setSpaceBelow(single, 14F);
                document.setParagraphAttributes(entry.renderedStart, 1, single, false);
            } else {
                final SimpleAttributeSet firstAttrs = new SimpleAttributeSet();
                firstAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.TRUE);
                firstAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
                StyleConstants.setSpaceAbove(firstAttrs, 16F);
                StyleConstants.setSpaceBelow(firstAttrs, 2F);
                document.setParagraphAttributes(entry.renderedStart, 1, firstAttrs, false);

                final SimpleAttributeSet lastAttrs = new SimpleAttributeSet();
                lastAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
                lastAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.TRUE);
                StyleConstants.setSpaceAbove(lastAttrs, 2F);
                StyleConstants.setSpaceBelow(lastAttrs, 14F);
                document.setParagraphAttributes(lastPara.getStartOffset(), 1, lastAttrs, false);
            }
        } else {
            final SimpleAttributeSet message = new SimpleAttributeSet();
            message.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
            message.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
            message.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
            StyleConstants.setAlignment(message, StyleConstants.ALIGN_LEFT);
            document.setParagraphAttributes(start, length, message, false);
            if (start == entry.renderedStart) {
                final SimpleAttributeSet paragraph = new SimpleAttributeSet();
                StyleConstants.setLeftIndent(paragraph, 4F);
                StyleConstants.setRightIndent(paragraph, 12F);
                StyleConstants.setSpaceAbove(paragraph, 10F);
                // Preserve zero spacing on compact multi-line blocks such as tables and fenced code.
                if (StyleConstants.getSpaceBelow(
                                document.getParagraphElement(start).getAttributes())
                        > 0F) {
                    StyleConstants.setSpaceBelow(paragraph, 4F);
                }
                document.setParagraphAttributes(start, 1, paragraph, false);
            }
        }
    }

    private String activitySummaryText(final List<TranscriptEntry> group) {
        final TranscriptEntry first = group.get(0);
        long commands = 0L;
        long otherTools = 0L;
        long running = 0L;
        long failed = 0L;
        for (TranscriptEntry entry : group) {
            if (entry.sender == Sender.TOOL) {
                if ("execute".equals(entry.kind)) commands++;
                else otherTools++;
                if (isToolRunningStatus(entry.toolStatus)) running++;
                if ("failed".equals(entry.toolStatus)) failed++;
            }
        }
        if (commands == 0L && otherTools == 0L) {
            return localization.text("sender.thinking") + "\n";
        }
        final String toolCounts = commands == 0L
                ? localization.format("transcript.tools-other-only", otherTools)
                : otherTools == 0L
                        ? localization.format("transcript.tools-commands-only", commands)
                        : localization.format("transcript.tools-summary", commands, otherTools);
        return toolCounts
                + (running > 0L ? "  ·  " + localization.format("transcript.tools-running", running) : "")
                + (failed > 0L ? "  ·  " + localization.format("transcript.tools-failed", failed) : "")
                + "\n";
    }

    private static boolean activityHasFailure(final List<TranscriptEntry> group) {
        for (TranscriptEntry entry : group) {
            if (entry.sender == Sender.TOOL && "failed".equals(entry.toolStatus)) return true;
        }
        return false;
    }

    private static boolean activityHasRunning(final List<TranscriptEntry> group) {
        for (TranscriptEntry entry : group) {
            if (entry.sender == Sender.TOOL && isToolRunningStatus(entry.toolStatus)) return true;
        }
        return false;
    }

    private static boolean isToolRunningStatus(final String status) {
        return TOOL_STATUS_PENDING.equals(status) || TOOL_STATUS_IN_PROGRESS.equals(status);
    }

    /**
     * Returns whether an ACP tool kind represents a state-changing write operation. Write
     * operations earn the prominent card treatment in the transcript; read-only kinds stay
     * compact so frequent inspections do not flood the conversation with cards.
     */
    private static boolean isWriteToolKind(final String kind) {
        if (kind == null) return false;
        return switch (kind.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "edit", "write", "delete", "move" -> true;
            default -> false;
        };
    }

    /** Maps an ACP tool status string to the visual icon state for the transcript card. */
    private static AcpIcons.ToolStatus toolStatusIcon(final String status) {
        if (TOOL_STATUS_FAILED.equals(status)) return AcpIcons.ToolStatus.FAILED;
        if (TOOL_STATUS_PENDING.equals(status)) return AcpIcons.ToolStatus.PENDING;
        if (TOOL_STATUS_IN_PROGRESS.equals(status)) return AcpIcons.ToolStatus.RUNNING;
        return AcpIcons.ToolStatus.COMPLETED;
    }

    /** Status palette from the transcript card reference: green done, amber wait. */
    private static final Color TOOL_DONE_COLOR = new Color(0x59A869);

    private static final Color TOOL_WAIT_COLOR = new Color(0xC58A2E);

    /** Returns the accent color for a tool status: green, amber, red, or the theme accent. */
    private static Color toolStatusColor(final String status) {
        if (TOOL_STATUS_FAILED.equals(status)) return AcpChatTheme.error();
        if (TOOL_STATUS_PENDING.equals(status)) return TOOL_WAIT_COLOR;
        if (TOOL_STATUS_IN_PROGRESS.equals(status)) return AcpChatTheme.highlight();
        return TOOL_DONE_COLOR;
    }

    /** Returns the localized status label shown on the tool card, or empty for unknown statuses. */
    private String toolStatusLabel(final String status) {
        if (status == null || status.isBlank()) return "";
        return switch (status) {
            case TOOL_STATUS_COMPLETED -> localization.text("transcript.tool-status-completed");
            case TOOL_STATUS_FAILED -> localization.text("transcript.tool-status-failed");
            case TOOL_STATUS_PENDING -> localization.text("transcript.tool-status-pending");
            case TOOL_STATUS_IN_PROGRESS -> localization.text("transcript.tool-status-running");
            default -> status;
        };
    }

    /** Matches a human-readable explanation carried inside a tool's raw JSON arguments. */
    private static final Pattern TOOL_SUMMARY_FIELD =
            Pattern.compile("\"(?:summary|description|title)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    /**
     * Builds a one-line explanation for a tool card. The card shows the first line of the tool
     * output; write calls without output fall back to a human-readable argument field so the card
     * still explains what is about to change. Read calls never echo raw arguments.
     */
    private static String toolContentPreview(final TranscriptEntry entry) {
        final String output = firstLine(entry.content.toString());
        if (!output.isEmpty()) return truncatePreview(output);
        if (!isWriteToolKind(entry.kind)) return "";
        final String input = Objects.requireNonNullElse(entry.input, "");
        final Matcher summary = TOOL_SUMMARY_FIELD.matcher(input);
        if (summary.find()) {
            final String text = firstLine(AcpJsonTextSupport.unescapeJson(summary.group(1)));
            if (!text.isEmpty()) return truncatePreview(text);
        }
        return truncatePreview(firstLine(compactJsonArguments(input)));
    }

    private static String truncatePreview(final String text) {
        if (text.length() <= TOOL_PREVIEW_MAX_CHARS) return text;
        return safePrefixLength(text, TOOL_PREVIEW_MAX_CHARS) + "…";
    }

    private static String firstLine(final String raw) {
        final String text = Objects.requireNonNullElse(raw, "").strip();
        if (text.isEmpty()) return "";
        final int newline = text.indexOf('\n');
        return (newline >= 0 ? text.substring(0, newline) : text).strip();
    }

    /** Collapses raw arguments into one readable line so a card never shows a JSON blob. */
    private static String compactJsonArguments(final String raw) {
        final String text = Objects.requireNonNullElse(raw, "").strip();
        if (text.isEmpty()) return "";
        return text.replaceAll("\\s+", " ")
                .replaceAll("^\\{[\\s]*", "")
                .replaceAll("[\\s]*}$", "")
                .replace("\"", "")
                .replaceAll("\\s*,\\s*", " · ")
                .replaceAll("\\s*:\\s*", ": ")
                .strip();
    }

    /**
     * Builds paragraph attributes for one line of a tool card, mirroring the reference card:
     * uniform pale outline, state-colored glyph and right-aligned state label, all vertically
     * centered on the card. Lines of one card share the card id for the centering computation.
     */
    private SimpleAttributeSet toolCardParagraph(
            final TranscriptEntry entry,
            final boolean firstLine,
            final boolean lastLine,
            final TranscriptEntry groupId,
            final boolean groupExpanded) {
        final SimpleAttributeSet paragraph = new SimpleAttributeSet();
        paragraph.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_BACKGROUND, AcpChatTheme.toolCardSurface());
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_BORDER, AcpChatTheme.toolCardBorder());
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_ID, entry);
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_GROUP_ID, groupId);
        if (groupExpanded) {
            // The rail marks an expanded group; a collapsed group shows only its summary.
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_GROUP_RAIL, AcpChatTheme.highlight());
        }
        if (firstLine) {
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_FIRST, Boolean.TRUE);
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_STATUS_ICON, toolStatusIcon(entry.toolStatus));
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_STATUS_COLOR, toolStatusColor(entry.toolStatus));
            final String statusLabel = toolStatusLabel(entry.toolStatus);
            if (!statusLabel.isEmpty()) {
                paragraph.addAttribute(
                        AcpTranscriptEditorKit.TOOL_STATUS_TEXT, statusLabel.toUpperCase(localization.locale()));
            }
        }
        if (lastLine) {
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_LAST, Boolean.TRUE);
        }
        StyleConstants.setLeftIndent(paragraph, TOOL_CARD_TEXT_INDENT);
        StyleConstants.setRightIndent(paragraph, TOOL_CARD_STATUS_RIGHT_PAD);
        return paragraph;
    }

    private void updateToolStatus(final TranscriptEntry entry, final String newStatus) {
        final String normalized = Objects.requireNonNullElse(newStatus, "");
        final boolean wasRunning = isToolRunningStatus(entry.toolStatus);
        entry.toolStatus = normalized;
        final boolean isRunning = isToolRunningStatus(entry.toolStatus);
        if (!wasRunning && isRunning) {
            runningToolCount++;
        } else if (wasRunning && !isRunning) {
            runningToolCount = Math.max(0, runningToolCount - 1);
            if (runningToolCount == 0) {
                activitySpinnerStep = 0;
            }
        }
    }

    private void advanceActivitySpinnerPhase() {
        if (runningToolCount <= 0) {
            activitySpinnerStep = 0;
            return;
        }
        if (AcpMotion.isReduceMotion()) {
            return;
        }
        activitySpinnerStep = (activitySpinnerStep + 1) % ACTIVITY_SPINNER_STEPS;
    }

    private void repaintActivityRange(final int startOffset, final int length) {
        if (!acceptingEvents.get() || !transcript.isShowing() || length <= 0) {
            return;
        }
        final int width = transcript.getWidth();
        final int height = transcript.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        final int documentLength = transcript.getDocument().getLength();
        if (startOffset < 0 || startOffset >= documentLength) {
            return;
        }
        final int endOffset = Math.max(startOffset, Math.min(documentLength - 1, startOffset + length - 1));
        try {
            final java.awt.geom.Rectangle2D startBounds = transcript.modelToView2D(startOffset);
            final java.awt.geom.Rectangle2D endBounds =
                    endOffset == startOffset ? startBounds : transcript.modelToView2D(endOffset);
            if (startBounds == null || endBounds == null) {
                return;
            }
            final int top = Math.max(
                    0, (int) Math.floor(Math.min(startBounds.getY(), endBounds.getY())) - ACTIVITY_REPAINT_PAD_PX);
            final int bottom = Math.min(
                    height,
                    (int) Math.ceil(Math.max(startBounds.getMaxY(), endBounds.getMaxY())) + ACTIVITY_REPAINT_PAD_PX);
            if (bottom > top) {
                transcript.repaint(new java.awt.Rectangle(0, top, width, bottom - top));
            }
        } catch (javax.swing.text.BadLocationException ignored) {
            // Layout may be unavailable while hidden or mid-mutation; skip local repaint safely.
        }
    }

    private double activitySpinnerPhase() {
        if (AcpMotion.isReduceMotion() || runningToolCount <= 0) return 0.0;
        return (double) activitySpinnerStep / ACTIVITY_SPINNER_STEPS;
    }

    private static final class ToolPreview {
        private final AcpAttachment attachment;
        private javax.swing.ImageIcon icon;
        private boolean loading;
        private boolean failed;
        private boolean visible;

        private ToolPreview(AcpAttachment attachment) {
            this.attachment = attachment;
        }
    }

    private void trimToolImages() {
        int bytes = 0;
        int count = 0;
        boolean redraw = false;
        for (int index = transcriptEntries.size() - 1; index >= 0; index--) {
            final var entry = transcriptEntries.get(index);
            for (int image = entry.previews.size() - 1; image >= 0; image--) {
                final var preview = entry.previews.get(image);
                bytes += preview.attachment.byteSize();
                if (++count > MAX_TOOL_IMAGES || bytes > MAX_TOOL_IMAGE_BYTES) {
                    entry.previews.remove(image);
                    entry.missingPreview = true;
                    redraw |= preview.visible;
                }
            }
        }
        if (redraw) renderTranscript();
    }

    private void loadToolPreview(TranscriptEntry entry, ToolPreview preview) {
        if (preview.loading || preview.failed || preview.icon != null) return;
        preview.loading = true;
        new javax.swing.SwingWorker<javax.swing.ImageIcon, Void>() {
            @Override
            protected javax.swing.ImageIcon doInBackground() throws Exception {
                return preview.attachment.preview();
            }

            @Override
            protected void done() {
                preview.loading = false;
                if (!acceptingEvents.get()
                        || !preview.visible
                        || !entry.previews.contains(preview)
                        || !transcriptEntries.contains(entry)) return;
                try {
                    preview.icon = get();
                    preview.failed = preview.icon == null;
                } catch (Exception failure) {
                    preview.failed = true;
                }
                refreshToolEntry(entry, false);
            }
        }.execute();
    }

    private void renderActivityGroup(final StyledDocument document, final List<TranscriptEntry> group, final int start)
            throws javax.swing.text.BadLocationException {
        final TranscriptEntry first = group.get(0);
        boolean hasTools = false;
        for (int i = 0; i < group.size(); i++) {
            final TranscriptEntry member = group.get(i);
            for (var preview : member.previews) {
                preview.visible = first.expanded && member.detailExpanded;
                if (!preview.visible) preview.icon = null;
            }
            if (member.sender == Sender.TOOL) hasTools = true;
            if (i > 0) {
                member.renderedStart = -1;
                member.renderedLength = 0;
                member.stream = null;
            }
        }
        final int beforeLength = document.getLength();
        final String summary = activitySummaryText(group);
        final boolean hasFailed = activityHasFailure(group);
        final boolean hasRunning = activityHasRunning(group);
        final Color summaryColor = hasFailed ? statusColor(StatusTone.ERROR) : AcpChatTheme.highlight();
        final SimpleAttributeSet style = contentAttributes(Sender.TOOL);
        StyleConstants.setForeground(style, summaryColor);
        final SimpleAttributeSet link = new SimpleAttributeSet(style);
        link.addAttribute(DISCLOSURE, first);
        document.insertString(start, summary, link);

        final SimpleAttributeSet paragraph = new SimpleAttributeSet();
        paragraph.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        StyleConstants.setLeftIndent(paragraph, 6F);
        StyleConstants.setSpaceAbove(paragraph, 8F);
        StyleConstants.setSpaceBelow(paragraph, first.expanded ? 4F : 8F);
        final SimpleAttributeSet summaryParagraph = new SimpleAttributeSet(paragraph);
        if (hasRunning) {
            summaryParagraph.addAttribute(AcpTranscriptEditorKit.ACTIVITY_SPINNER_COLOR, summaryColor);
        }
        document.setParagraphAttributes(start, summary.length(), summaryParagraph, true);

        int cursor = start + summary.length();
        if (first.expanded) {
            final SimpleAttributeSet thinkingStyle = contentAttributes(Sender.THINKING);
            StyleConstants.setForeground(thinkingStyle, secondaryForeground());
            StyleConstants.setItalic(thinkingStyle, false);

            final SimpleAttributeSet code = new SimpleAttributeSet(style);
            StyleConstants.setFontFamily(code, Font.MONOSPACED);
            StyleConstants.setForeground(code, transcript.getForeground());

            for (TranscriptEntry entry : group) {
                if (entry.sender == Sender.THINKING) {
                    if (entry.content.isEmpty()) continue;
                    if (!hasTools) {
                        final int detailStart = cursor;
                        final int lenBeforeItem = document.getLength();
                        AcpMessageRenderer.insert(document, cursor, entry.content.toString(), thinkingStyle, true);
                        final int insertedForItem = document.getLength() - lenBeforeItem;
                        if (insertedForItem > 0) {
                            final SimpleAttributeSet detail = new SimpleAttributeSet(paragraph);
                            StyleConstants.setLeftIndent(detail, 18F);
                            StyleConstants.setSpaceAbove(detail, 2F);
                            StyleConstants.setSpaceBelow(detail, 4F);
                            document.setParagraphAttributes(detailStart, insertedForItem, detail, true);
                            cursor += insertedForItem;
                        }
                        continue;
                    }
                    final int headerStart = cursor;
                    entry.detailHeaderOffset = headerStart;
                    final String thinkingHeader = localization.text("sender.thinking") + "\n";
                    final SimpleAttributeSet thinkingLink = new SimpleAttributeSet(style);
                    StyleConstants.setForeground(thinkingLink, secondaryForeground());
                    thinkingLink.addAttribute(DISCLOSURE, entry);
                    document.insertString(cursor, thinkingHeader, thinkingLink);
                    final SimpleAttributeSet headerParagraph = new SimpleAttributeSet(paragraph);
                    StyleConstants.setLeftIndent(headerParagraph, 18F);
                    StyleConstants.setSpaceAbove(headerParagraph, 3F);
                    StyleConstants.setSpaceBelow(headerParagraph, entry.detailExpanded ? 2F : 4F);
                    document.setParagraphAttributes(headerStart, thinkingHeader.length(), headerParagraph, true);
                    cursor += thinkingHeader.length();
                    if (entry.detailExpanded) {
                        final int bodyStart = cursor;
                        final int lenBeforeBody = document.getLength();
                        AcpMessageRenderer.insert(document, cursor, entry.content.toString(), thinkingStyle, true);
                        final int insertedBody = document.getLength() - lenBeforeBody;
                        if (insertedBody > 0) {
                            final SimpleAttributeSet bodyParagraph = new SimpleAttributeSet(paragraph);
                            StyleConstants.setLeftIndent(bodyParagraph, 30F);
                            StyleConstants.setSpaceAbove(bodyParagraph, 2F);
                            StyleConstants.setSpaceBelow(bodyParagraph, 4F);
                            document.setParagraphAttributes(bodyStart, insertedBody, bodyParagraph, true);
                            cursor += insertedBody;
                        }
                    }
                } else {
                    // Every tool call becomes a card; the outline marks read versus write access.
                    final int headerStart = cursor;
                    entry.detailHeaderOffset = headerStart;
                    final String reportedTitle = entry.title.isBlank() ? boundedToolMetadata(entry.id) : entry.title;
                    final AcpToolLabels.Label toolLabel = AcpToolLabels.resolve(localization, reportedTitle);
                    final String title = toolLabel == null ? reportedTitle : toolLabel.name();
                    final boolean hasDetails = !entry.input.isBlank()
                            || !entry.content.isEmpty()
                            || !entry.previews.isEmpty()
                            || entry.missingPreview;
                    final String statusLabel = toolStatusLabel(entry.toolStatus);
                    final String preview = entry.detailExpanded ? "" : toolContentPreview(entry);
                    final boolean hasSubtitle = !preview.isEmpty();

                    // Card line 1: the localized tool name. The status glyph, the raw MCP tool id and
                    // the right-aligned status label are painted by the paragraph view, not inserted
                    // as text.
                    final SimpleAttributeSet titleStyle = new SimpleAttributeSet(style);
                    StyleConstants.setForeground(titleStyle, AcpChatTheme.toolCardName());
                    if (toolLabel == null) StyleConstants.setFontFamily(titleStyle, Font.MONOSPACED);
                    StyleConstants.setFontSize(titleStyle, TOOL_NAME_FONT_SIZE);
                    StyleConstants.setBold(titleStyle, entry.detailExpanded);
                    if (hasDetails) {
                        titleStyle.addAttribute(DISCLOSURE, entry);
                    }
                    document.insertString(cursor, title, titleStyle);
                    cursor += title.length();
                    document.insertString(cursor, "\n", titleStyle);
                    cursor += 1;
                    final int headerLength = cursor - headerStart;

                    // Card line 2 (optional): one-line content preview in muted text.
                    int subtitleLength = 0;
                    if (hasSubtitle) {
                        final int subtitleStart = cursor;
                        final SimpleAttributeSet subtitleStyle = new SimpleAttributeSet(style);
                        StyleConstants.setForeground(subtitleStyle, AcpChatTheme.toolCardDetail());
                        StyleConstants.setBold(subtitleStyle, false);
                        StyleConstants.setFontSize(subtitleStyle, TOOL_DETAIL_FONT_SIZE);
                        // The whole card is the click target: the explanation toggles too.
                        subtitleStyle.addAttribute(DISCLOSURE, entry);
                        final String subtitleLine = preview + "\n";
                        document.insertString(cursor, subtitleLine, subtitleStyle);
                        cursor += subtitleLine.length();
                        subtitleLength = cursor - subtitleStart;
                    }

                    // Expanded detail lines stay inside the same card surface.
                    int detailLength = 0;
                    if (entry.detailExpanded && hasDetails) {
                        final int detailStart = cursor;
                        final StringBuilder detailBody = new StringBuilder();
                        boolean unavailable = entry.missingPreview;
                        for (var previewImage : entry.previews) {
                            loadToolPreview(entry, previewImage);
                            unavailable |= previewImage.failed;
                            if (previewImage.icon == null) continue;
                            final var imageStyle = new SimpleAttributeSet();
                            StyleConstants.setIcon(imageStyle, previewImage.icon);
                            imageStyle.addAttribute(
                                    IMAGE_SOURCE, new ImageSource(previewImage.attachment, previewImage.icon));
                            document.insertString(cursor++, " ", imageStyle);
                            document.insertString(cursor++, "\n", code);
                        }
                        if (unavailable)
                            detailBody
                                    .append(localization.text(PREVIEW_UNAVAILABLE))
                                    .append('\n');
                        if (!entry.input.isBlank()) {
                            detailBody.append(entry.input).append('\n');
                        }
                        if (!entry.content.isEmpty()) {
                            detailBody.append(entry.content).append('\n');
                        }
                        if (detailBody.length() > 0) {
                            final String bodyText = detailBody.toString();
                            document.insertString(cursor, bodyText, code);
                            cursor += bodyText.length();
                        }
                        detailLength = cursor - detailStart;
                    }

                    // Apply card paragraph attributes bottom-up so FIRST/LAST landmarks are correct.
                    final boolean cardHasMultipleLines = hasSubtitle || detailLength > 0;
                    if (detailLength > 0) {
                        final SimpleAttributeSet detailParagraph =
                                toolCardParagraph(entry, false, true, first, first.expanded);
                        StyleConstants.setLeftIndent(detailParagraph, TOOL_CARD_DETAIL_INDENT);
                        StyleConstants.setSpaceAbove(detailParagraph, 2F);
                        StyleConstants.setSpaceBelow(detailParagraph, TOOL_CARD_GAP);
                        document.setParagraphAttributes(
                                headerStart + headerLength + subtitleLength, detailLength, detailParagraph, true);
                    }
                    if (hasSubtitle) {
                        final SimpleAttributeSet subtitleParagraph =
                                toolCardParagraph(entry, false, detailLength == 0, first, first.expanded);
                        StyleConstants.setSpaceAbove(subtitleParagraph, 0F);
                        StyleConstants.setSpaceBelow(subtitleParagraph, detailLength > 0 ? 0F : TOOL_CARD_GAP);
                        document.setParagraphAttributes(
                                headerStart + headerLength, subtitleLength, subtitleParagraph, true);
                    }
                    final SimpleAttributeSet headerParagraph =
                            toolCardParagraph(entry, true, !cardHasMultipleLines, first, first.expanded);
                    if (toolLabel != null) {
                        // A localized name replaces the tool id as the card title, so the id the agent
                        // reported stays readable on the right of the same line.
                        headerParagraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_RAW_NAME, toolLabel.id());
                    }
                    StyleConstants.setSpaceAbove(headerParagraph, TOOL_CARD_GAP);
                    StyleConstants.setSpaceBelow(headerParagraph, cardHasMultipleLines ? 0F : TOOL_CARD_GAP);
                    document.setParagraphAttributes(headerStart, headerLength, headerParagraph, true);
                }
            }
        }
        first.renderedStart = start;
        first.renderedLength = document.getLength() - beforeLength;
        first.cachedSummary = summary;
        first.cachedFailed = hasFailed;
        first.cachedExpanded = first.expanded;
        document.setParagraphAttributes(document.getLength(), 0, new SimpleAttributeSet(), true);
    }

    private void configureDisclosures() {
        final MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) {
                    final int offset = transcript.viewToModel2D(event.getPoint());
                    final String checkpointId = checkpointActionAt(offset);
                    if (checkpointId != null) {
                        onTurnCheckpointAction.accept(checkpointId);
                        return;
                    }
                    toggleDisclosure(offset, true);
                }
            }

            @Override
            public void mousePressed(final MouseEvent event) {
                maybeShowImageContextMenu(event);
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                maybeShowImageContextMenu(event);
            }

            @Override
            public void mouseMoved(final MouseEvent event) {
                final java.awt.Point point = event.getPoint();
                final int offset = transcript.viewToModel2D(point);
                final int cursorType;
                if (checkpointActionAt(offset) != null || disclosureAt(offset) != null) {
                    cursorType = Cursor.HAND_CURSOR;
                } else if (imageAtPoint(point) != null) {
                    cursorType = Cursor.DEFAULT_CURSOR;
                } else {
                    cursorType = Cursor.TEXT_CURSOR;
                }
                transcript.setCursor(Cursor.getPredefinedCursor(cursorType));
            }
        };
        transcript.addMouseListener(mouse);
        transcript.addMouseMotionListener(mouse);
        final String action = "turboism-acp.toggle-disclosure";
        transcript.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), action);
        transcript.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), action);
        transcript.getActionMap().put(action, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                final int caret = transcript.getCaretPosition();
                final String checkpointId = checkpointActionAt(caret);
                if (checkpointId != null) {
                    onTurnCheckpointAction.accept(checkpointId);
                    return;
                }
                toggleDisclosure(caret, false);
            }
        });
    }

    private void maybeShowImageContextMenu(final MouseEvent event) {
        if (!event.isPopupTrigger()) return;
        final ImageSource source = imageAtPoint(event.getPoint());
        if (source == null) return;
        event.consume();
        final AcpThemeControls.ThemedPopupMenu menu = buildImageContextMenu(source);
        AcpThemeControls.showPopupAt(transcript, menu, event.getX(), event.getY());
    }

    AcpThemeControls.ThemedPopupMenu buildImageContextMenu(final ImageSource source) {
        Objects.requireNonNull(source, "source");
        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        menu.setName("turboism-acp.image-context-menu");
        final var copyItem = menu.addChoice(localization.text("image.menu.copy"), false, null, () -> copyImage(source));
        copyItem.setName("turboism-acp.image-menu-copy");
        final var saveItem =
                menu.addChoice(localization.text("image.menu.save-as"), false, null, () -> saveImageAs(source));
        saveItem.setName("turboism-acp.image-menu-save-as");
        menu.finish();
        return menu;
    }

    ImageSource imageAtPoint(final java.awt.Point point) {
        if (point == null) return null;
        final int length = transcript.getDocument().getLength();
        if (length <= 0) return null;
        final int offset = transcript.viewToModel2D(point);
        final int[] candidates = offset > 0 ? new int[] {offset, offset - 1} : new int[] {offset};
        for (int candidate : candidates) {
            if (candidate < 0 || candidate >= length) continue;
            final ImageSource source = imageAtOffset(candidate);
            if (source == null) continue;
            if (isPointInsideIcon(candidate, source.icon(), point)) {
                return source;
            }
        }
        return null;
    }

    ImageSource imageAtOffset(final int offset) {
        if (offset < 0 || offset >= transcript.getDocument().getLength()) return null;
        final var attributes =
                transcript.getStyledDocument().getCharacterElement(offset).getAttributes();
        if (attributes.getAttribute(IMAGE_SOURCE) instanceof ImageSource source) {
            return source;
        }
        final javax.swing.Icon icon = StyleConstants.getIcon(attributes);
        if (icon instanceof javax.swing.ImageIcon imageIcon) {
            return new ImageSource(findInlineAttachment(imageIcon), imageIcon);
        }
        return null;
    }

    private AcpAttachment findInlineAttachment(final javax.swing.ImageIcon icon) {
        for (TranscriptEntry entry : transcriptEntries) {
            for (var entryImage : entry.inlineImages.entrySet()) {
                if (entryImage.getValue() == icon) {
                    return entry.inlineAttachments.get(entryImage.getKey());
                }
            }
        }
        return null;
    }

    private boolean isPointInsideIcon(final int offset, final javax.swing.Icon icon, final java.awt.Point point) {
        if (icon == null) return false;
        try {
            final java.awt.geom.Rectangle2D rect = transcript.modelToView2D(offset);
            if (rect == null) return false;
            final double left = rect.getX();
            final double top = rect.getY();
            final double right = left + icon.getIconWidth();
            final double bottom = top + icon.getIconHeight();
            return point.x >= left && point.x <= right && point.y >= top && point.y <= bottom;
        } catch (javax.swing.text.BadLocationException failure) {
            return false;
        }
    }

    private void copyImage(final ImageSource source) {
        new javax.swing.SwingWorker<java.awt.image.BufferedImage, Void>() {
            @Override
            protected java.awt.image.BufferedImage doInBackground() throws Exception {
                return AcpTranscriptImages.toBufferedImage(source.attachment(), source.icon());
            }

            @Override
            protected void done() {
                if (!acceptingEvents.get()) return;
                try {
                    AcpTranscriptImages.copyToSystemClipboard(get());
                } catch (Exception failure) {
                    final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    final String message = localization.format("image.copy-failed", AcpClient.failureDetails(cause));
                    agentStatus.setText(message);
                    agentStatus.setToolTipText(message);
                }
            }
        }.execute();
    }

    private void saveImageAs(final ImageSource source) {
        final javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
        final String suggested = AcpTranscriptImages.suggestedFileName(source.attachment());
        final String defaultExtension = AcpTranscriptImages.extensionForMime(
                source.attachment() == null ? null : source.attachment().mimeType());
        chooser.setSelectedFile(new java.io.File(suggested));
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                localization.format("image.filter-description", "*." + defaultExtension),
                defaultExtension,
                "png",
                "jpg",
                "jpeg",
                "gif",
                "bmp"));
        if (chooser.showSaveDialog(agentFrame) != javax.swing.JFileChooser.APPROVE_OPTION) return;
        final java.nio.file.Path target =
                AcpTranscriptImages.ensureExtension(chooser.getSelectedFile().toPath(), defaultExtension);
        new javax.swing.SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                AcpTranscriptImages.saveToFile(source.attachment(), source.icon(), target);
                return null;
            }

            @Override
            protected void done() {
                if (!acceptingEvents.get()) return;
                try {
                    get();
                } catch (Exception failure) {
                    final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    final String message = localization.format("image.save-failed", AcpClient.failureDetails(cause));
                    agentStatus.setText(message);
                    agentStatus.setToolTipText(message);
                }
            }
        }.execute();
    }

    private String checkpointActionAt(final int offset) {
        if (prompting || offset < 0 || offset >= transcript.getDocument().getLength()) return null;
        final Object value = transcript
                .getStyledDocument()
                .getCharacterElement(offset)
                .getAttributes()
                .getAttribute(CHECKPOINT_ACTION);
        return value instanceof String id && !id.isBlank() ? id : null;
    }

    private TranscriptEntry disclosureAt(final int offset) {
        if (offset < 0 || offset >= transcript.getDocument().getLength()) return null;
        final Object value = transcript
                .getStyledDocument()
                .getCharacterElement(offset)
                .getAttributes()
                .getAttribute(DISCLOSURE);
        return value instanceof TranscriptEntry entry ? entry : null;
    }

    private void toggleDisclosure(final int offset, final boolean fromMouse) {
        final TranscriptEntry target = disclosureAt(offset);
        if (target == null) return;
        final int index = transcriptEntries.indexOf(target);
        final javax.swing.JScrollBar vBar = transcriptScroll.getVerticalScrollBar();
        final int scrollValue = vBar != null ? vBar.getValue() : 0;
        if (index < 0) {
            target.expanded = !target.expanded;
            renderTranscript();
            if (vBar != null) vBar.setValue(Math.min(scrollValue, vBar.getMaximum()));
            return;
        }
        int groupStart = index;
        while (groupStart > 0 && isActivity(transcriptEntries.get(groupStart - 1).sender)) {
            groupStart--;
        }
        final TranscriptEntry groupFirst = transcriptEntries.get(groupStart);
        final int anchorOffset = groupFirst.renderedStart >= 0 ? groupFirst.renderedStart : offset;
        final boolean togglingGroupHeader =
                target == groupFirst && offset < anchorOffset + groupFirst.cachedSummary.length();
        final boolean expanding;
        if (togglingGroupHeader) {
            groupFirst.expanded = !groupFirst.expanded;
            expanding = groupFirst.expanded;
        } else {
            target.detailExpanded = !target.detailExpanded;
            expanding = target.detailExpanded;
        }
        updateActivityGroupAt(index);
        if (expanding && transcript.isShowing()) {
            triggerDisclosureReveal(groupFirst, target, togglingGroupHeader);
        }
        if (!fromMouse) {
            final int caretTarget =
                    togglingGroupHeader || target.detailHeaderOffset < 0 ? anchorOffset : target.detailHeaderOffset;
            transcript.setCaretPosition(
                    Math.min(Math.max(0, caretTarget), transcript.getDocument().getLength()));
        }
        if (vBar != null) {
            vBar.setValue(Math.min(scrollValue, vBar.getMaximum()));
        }
    }

    private void triggerDisclosureReveal(
            final TranscriptEntry groupFirst, final TranscriptEntry target, final boolean togglingGroupHeader) {
        final int docLen = transcript.getDocument().getLength();
        if (docLen <= 0 || groupFirst.renderedStart < 0) return;
        final int revealStart = togglingGroupHeader
                ? Math.min(docLen - 1, groupFirst.renderedStart + groupFirst.cachedSummary.length())
                : Math.min(docLen - 1, Math.max(0, target.detailHeaderOffset));
        final int revealEnd =
                Math.min(docLen - 1, Math.max(revealStart, groupFirst.renderedStart + groupFirst.renderedLength - 1));
        if (revealEnd <= revealStart) return;
        try {
            final java.awt.geom.Rectangle2D startRect = transcript.modelToView2D(revealStart);
            final java.awt.geom.Rectangle2D endRect = transcript.modelToView2D(revealEnd);
            if (startRect == null || endRect == null) return;
            final int topY = (int) Math.floor(startRect.getY());
            final int bottomY = (int) Math.ceil(endRect.getY() + endRect.getHeight());
            if (bottomY > topY) {
                transcript.triggerRevealFade(topY, bottomY - topY);
            }
        } catch (javax.swing.text.BadLocationException ignored) {
            // Skip visual reveal when offsets shift concurrently.
        }
    }

    private static String boundedDetailPreview(final CharSequence raw) {
        if (raw == null) return "";
        if (raw.length() <= MAX_RENDERED_TOOL_DETAIL_CHARS) return raw.toString();
        final int limit = safePrefixLength(raw, MAX_RENDERED_TOOL_DETAIL_CHARS);
        return raw.subSequence(0, limit) + "\n…";
    }

    private SimpleAttributeSet contentAttributes(final Sender sender) {
        final SimpleAttributeSet content = new SimpleAttributeSet();
        StyleConstants.setForeground(
                content,
                sender == Sender.AGENT || sender == Sender.USER ? transcript.getForeground() : senderColor(sender));
        final Font font = transcript.getFont();
        StyleConstants.setFontFamily(content, font.getFamily());
        StyleConstants.setFontSize(content, font.getSize());
        StyleConstants.setBold(content, false);
        StyleConstants.setItalic(content, false);
        if (sender == Sender.THINKING) StyleConstants.setItalic(content, true);
        return content;
    }

    private String renderedEntry(final TranscriptEntry entry) {
        if (entry.sender != Sender.TOOL) return entry.content.toString();
        final String identity = entry.title.isBlank() ? boundedToolMetadata(entry.id) : entry.title;
        if (identity.isBlank()) return entry.content.toString();
        final String kind = entry.kind.isBlank() ? "" : " (" + entry.kind + ")";
        return identity + kind + ": " + entry.content;
    }

    private Color senderColor(final Sender sender) {
        return switch (sender) {
            case USER -> AcpChatTheme.accent();
            case ERROR -> AcpChatTheme.error();
            default -> AcpChatTheme.muted();
        };
    }

    static void installFallbackSwingUis(final javax.swing.UIDefaults defaults) {
        final Map<String, String> fallbacks = Map.ofEntries(
                Map.entry("ButtonUI", "javax.swing.plaf.basic.BasicButtonUI"),
                Map.entry("CheckBoxUI", "javax.swing.plaf.basic.BasicCheckBoxUI"),
                Map.entry("ComboBoxUI", "javax.swing.plaf.basic.BasicComboBoxUI"),
                Map.entry("EditorPaneUI", "javax.swing.plaf.basic.BasicEditorPaneUI"),
                Map.entry("FileChooserUI", "javax.swing.plaf.basic.BasicFileChooserUI"),
                Map.entry("LabelUI", "javax.swing.plaf.basic.BasicLabelUI"),
                Map.entry("ListUI", "javax.swing.plaf.basic.BasicListUI"),
                Map.entry("MenuUI", "javax.swing.plaf.basic.BasicMenuUI"),
                Map.entry("MenuItemUI", "javax.swing.plaf.basic.BasicMenuItemUI"),
                Map.entry("OptionPaneUI", "javax.swing.plaf.basic.BasicOptionPaneUI"),
                Map.entry("PanelUI", "javax.swing.plaf.basic.BasicPanelUI"),
                Map.entry("PasswordFieldUI", "javax.swing.plaf.basic.BasicPasswordFieldUI"),
                Map.entry("PopupMenuUI", "javax.swing.plaf.basic.BasicPopupMenuUI"),
                Map.entry("RadioButtonUI", "javax.swing.plaf.basic.BasicRadioButtonUI"),
                Map.entry("RootPaneUI", "javax.swing.plaf.basic.BasicRootPaneUI"),
                Map.entry("ScrollPaneUI", "javax.swing.plaf.basic.BasicScrollPaneUI"),
                Map.entry("SeparatorUI", "javax.swing.plaf.basic.BasicSeparatorUI"),
                Map.entry("SplitPaneUI", "javax.swing.plaf.basic.BasicSplitPaneUI"),
                Map.entry("TabbedPaneUI", "javax.swing.plaf.basic.BasicTabbedPaneUI"),
                Map.entry("TextAreaUI", "javax.swing.plaf.basic.BasicTextAreaUI"),
                Map.entry("TextFieldUI", "javax.swing.plaf.basic.BasicTextFieldUI"),
                Map.entry("TextPaneUI", "javax.swing.plaf.basic.BasicTextPaneUI"),
                Map.entry("ToolTipUI", "javax.swing.plaf.basic.BasicToolTipUI"),
                Map.entry("ViewportUI", "javax.swing.plaf.basic.BasicViewportUI"));
        // MultiUIDefaults.putIfAbsent bypasses the active LookAndFeel table and overwrites global UIs.
        // Resolving each UI class now caches the Class<?> via the LookAndFeel/context loader so
        // plugin Swing subclasses never load LookAndFeel UI classes through an isolated plugin loader.
        final javax.swing.LookAndFeel laf = UIManager.getLookAndFeel();
        final ClassLoader lafLoader = laf != null ? laf.getClass().getClassLoader() : null;
        final ClassLoader uiLoader = defaults.get("ClassLoader") instanceof ClassLoader loader ? loader : lafLoader;
        fallbacks.forEach((key, value) -> {
            if (defaults.get(key) == null) {
                defaults.put(key, value);
            }
            if (defaults.getUIClass(key, uiLoader) == null && uiLoader != null) {
                defaults.getUIClass(key, null);
            }
        });
    }

    private JFrame frame(final String titleKey) {
        final JFrame frame = TurboismWindowFactory.frame(localization.text(titleKey));
        if (frame == null) throw new IllegalStateException("Swing is unavailable in a headless JVM");
        return frame;
    }

    private static void showAndFront(final JFrame frame, final Component preferredFocus) {
        frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
        SwingUtilities.invokeLater(() -> {
            if (!frame.isVisible()) return;
            frame.toFront();
            frame.requestFocus();
            if (preferredFocus != null) preferredFocus.requestFocusInWindow();
        });
    }

    private static GridBagConstraints formConstraints() {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(5, 5, 5, 5);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.gridy = 0;
        return constraints;
    }

    private static void add(
            final JPanel panel, final GridBagConstraints constraints, final String label, final Component component) {
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(label), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(component, constraints);
    }

    static String boundedToolMetadata(final String value) {
        final String text = Objects.requireNonNullElse(value, "");
        if (text.length() <= MAX_TOOL_METADATA_CHARS) return text;
        final Matcher graphemes = GRAPHEME.matcher(text);
        int end = 0;
        while (graphemes.find() && graphemes.end() <= MAX_TOOL_METADATA_CHARS) {
            end = graphemes.end();
        }
        return text.substring(0, end);
    }

    private static Color statusColor(final StatusTone tone) {
        return switch (tone) {
            case CONNECTED -> AcpChatTheme.success();
            case WORKING -> AcpChatTheme.warning();
            case ERROR -> AcpChatTheme.error();
        };
    }

    private static Color color(final String key, final Color fallback) {
        final Color value = UIManager.getColor(key);
        return value == null ? fallback : value;
    }

    private static Color secondaryForeground() {
        return AcpChatTheme.muted();
    }

    private static Color outlineColor() {
        return AcpChatTheme.workspace();
    }

    static void tintPanels(final Component component, final Color color) {
        if (component instanceof JPanel
                || component instanceof JScrollPane
                || component instanceof javax.swing.JViewport
                || component instanceof JSplitPane) {
            if (component.isOpaque()) component.setBackground(color);
            for (Component child : ((Container) component).getComponents()) tintPanels(child, color);
        }
    }

    void refreshTheme() {
        if (!acceptingEvents.get()) return;
        applyThemeTree(agentFrame.getContentPane());
        applyThemeTree(settingsFrame.getContentPane());
        tintPanels(agentFrame.getContentPane(), AcpChatTheme.workspace());
        tintPanels(conversation, AcpChatTheme.paper());
        sessionList.setBackground(AcpChatTheme.workspace());
        sessionList.setForeground(AcpChatTheme.ink());
        sessionList.setSelectionBackground(AcpChatTheme.selectedSession());
        sessionList.setSelectionForeground(Color.WHITE);
        if (activePermissionDialog != null) applyThemeTree(activePermissionDialog.getContentPane());
        if (activeCustomCommandDialog != null) applyThemeTree(activeCustomCommandDialog.getContentPane());
        for (Component child : agentFrame.getContentPane().getComponents()) {
            if (child instanceof JSplitPane split
                    && split.getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI ui) {
                ui.getDivider().setBackground(outlineColor());
            }
        }
        transcript.setBackground(AcpChatTheme.paper());
        transcript.setForeground(AcpChatTheme.ink());
        transcriptScroll.setBackground(AcpChatTheme.paper());
        transcriptScroll.getViewport().setBackground(AcpChatTheme.paper());
        prompt.setOpaque(false);
        openGuide.setForeground(AcpChatTheme.muted());
        openSettings.setForeground(AcpChatTheme.muted());
        titleBar.refreshTheme();
        agentStatus.setForeground(AcpChatTheme.secondaryInk());
        composerAgent.setForeground(AcpChatTheme.foreground());
        waitToSend.setForeground(AcpChatTheme.foreground());
        sendNow.setForeground(AcpChatTheme.accent());
        composerPermissionMode.setForeground(AcpChatTheme.foreground());
        composerOptionButtons.values().forEach(button -> button.setForeground(AcpChatTheme.foreground()));
        refreshTodoPill();
        refreshTpsPill();
        final Color statusDotColor = statusColor(currentStatusTone);
        connectionDot.setForeground(statusDotColor);
        settingsConnectionDot.setForeground(statusDotColor);
        refreshTaskStatus();
        final java.awt.Rectangle visible = transcript.getVisibleRect();
        renderTranscript();
        transcript.scrollRectToVisible(visible);
        agentFrame.repaint();
        settingsFrame.repaint();
        if (activePermissionDialog != null) activePermissionDialog.repaint();
        if (activeCustomCommandDialog != null) activeCustomCommandDialog.repaint();
    }

    private static void applyThemeTree(final Component component) {
        AcpThemeControls.applyThemeTree(component);
    }

    private enum Sender {
        USER,
        AGENT,
        SYSTEM,
        ERROR,
        TOOL,
        THINKING
    }

    private enum StatusTone {
        CONNECTED,
        WORKING,
        ERROR
    }

    /** Selector item carrying the profile id; the label is rendered from the catalog. */
    private record AgentItem(String id, String unused) {
        private AgentItem {
            Objects.requireNonNull(id, "id");
        }
    }

    record ImageSource(AcpAttachment attachment, javax.swing.ImageIcon icon) {}

    private record LoadedInlineImage(AcpAttachment attachment, javax.swing.ImageIcon preview) {}

    /** Keeps message navigation outside the text selection and the scroll bar hit area. */
    private final class MessageRail extends MouseAdapter implements javax.swing.border.Border {
        private static final int SHORT_WIDTH = 15;
        private static final int CURRENT_WIDTH = 27;
        private static final int GAP = 10;
        private static final int WIDTH = CURRENT_WIDTH + GAP;
        private static final int HEIGHT = 3;
        private static final int PITCH = 9;
        private static final int INACTIVE_ALPHA = 165;
        private static final int MIN_PITCH = HEIGHT + 2;
        private static final int CENTER = 2;
        private static final int NO_ROW = -1;
        private static final int HOVER_MS = 140;
        private static final int HOVER_HEIGHT = HEIGHT + 2;
        private static final int HOVER_WIDTH = (SHORT_WIDTH + CURRENT_WIDTH) / CENTER;
        private final AcpMotion.Track hover = new AcpMotion.Track(0.0);
        private int highlightedRow = NO_ROW;

        void install() {
            transcriptScroll.setViewportBorder(this);
            transcriptScroll.addMouseListener(this);
            transcriptScroll.addMouseMotionListener(this);
            transcriptScroll.getViewport().addChangeListener(event -> repaintRail());
        }

        private void repaintRail() {
            final var bounds = transcriptScroll.getViewport().getBounds();
            transcriptScroll.repaint(bounds.x + bounds.width, bounds.y, WIDTH, bounds.height);
        }

        void resetHover() {
            highlightedRow = NO_ROW;
            hover.snapTo(0.0);
            transcriptScroll.setCursor(null);
        }

        private void highlight(final int row) {
            final boolean inside = row != NO_ROW;
            final double target = inside ? 1.0 : 0.0;
            if (hover.target() == target && (!inside || highlightedRow == row)) return;
            transcriptScroll.setCursor(inside ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
            if (inside && highlightedRow != row) {
                highlightedRow = row;
                hover.snapTo(0.0);
            }
            if (AcpMotion.isReduceMotion()) {
                hover.snapTo(target);
                repaintRail();
            } else {
                hover.animateTo(target, HOVER_MS, AcpMotion.EMPHASIZED, this::repaintRail, this::repaintRail);
            }
        }

        @Override
        public void mouseEntered(final MouseEvent event) {
            mouseMoved(event);
        }

        @Override
        public void mouseMoved(final MouseEvent event) {
            final var bounds = transcriptScroll.getViewport().getBounds();
            highlight(rowAt(event, bounds, layout(bounds.height)));
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            highlight(NO_ROW);
        }

        private int rowAt(final MouseEvent event, final java.awt.Rectangle bounds, final Layout rail) {
            final int left = bounds.x + bounds.width;
            if (rail == null || event.getX() < left || event.getX() >= left + CURRENT_WIDTH) return NO_ROW;
            final int relative = event.getY() - bounds.y - rail.top();
            if (relative < 0 || relative >= rail.count() * rail.pitch()) return NO_ROW;
            return relative / rail.pitch();
        }

        @Override
        public Insets getBorderInsets(final Component component) {
            return new Insets(0, 0, 0, WIDTH);
        }

        @Override
        public boolean isBorderOpaque() {
            return false;
        }

        private record Layout(List<Integer> starts, int current, int first, int count, int top, int pitch) {}

        private Layout layout(final int height) {
            final var viewport = transcriptScroll.getViewport();
            final var visible = viewport.getViewRect();
            final boolean atEnd = visible.y + visible.height >= transcript.getHeight();
            final int offset = atEnd
                    ? transcript.getDocument().getLength()
                    : transcript.viewToModel2D(new java.awt.Point(visible.x, visible.y + transcript.getInsets().top));
            final List<Integer> starts = new ArrayList<>();
            int current = 0;
            for (final TranscriptEntry entry : transcriptEntries) {
                if (entry.startsUserTurn && entry.renderedStart >= 0) {
                    if (entry.renderedStart <= offset) current = starts.size();
                    starts.add(entry.renderedStart);
                }
            }
            if (starts.isEmpty() || height < MIN_PITCH) return null;
            final int count = Math.min(starts.size(), height / MIN_PITCH);
            final int pitch = Math.min(PITCH, height / count);
            final int first = Math.max(0, Math.min(current - count / CENTER, starts.size() - count));
            return new Layout(starts, current, first, count, (height - count * pitch) / CENTER, pitch);
        }

        @Override
        public void paintBorder(
                final Component component,
                final java.awt.Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            final Layout rail = layout(height);
            if (rail == null) return;
            final int right = x + width - GAP;
            final Color accent = AcpChatTheme.highlight();
            final Color current =
                    accent.equals(AcpChatTheme.foreground()) ? AcpChatTheme.selectionBackground() : accent;
            final Color idle = new Color(current.getRed(), current.getGreen(), current.getBlue(), INACTIVE_ALPHA);
            for (int row = 0; row < rail.count(); row++) {
                final boolean active = rail.first() + row == rail.current();
                final double progress = row == highlightedRow ? hover.value() : 0.0;
                final int length =
                        active ? CURRENT_WIDTH : (int) Math.round(AcpMotion.lerp(SHORT_WIDTH, HOVER_WIDTH, progress));
                final int thickness = (int) Math.round(AcpMotion.lerp(HEIGHT, HOVER_HEIGHT, progress));
                final int top = y + rail.top() + row * rail.pitch() + (rail.pitch() - thickness) / CENTER;
                graphics.setColor(
                        active ? current : progress > 0 ? AcpMotion.blendColor(idle, current, progress) : idle);
                graphics.fillRoundRect(right - length, top, length, thickness, thickness, thickness);
            }
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            if (!javax.swing.SwingUtilities.isLeftMouseButton(event)) return;
            final var bounds = transcriptScroll.getViewport().getBounds();
            final Layout rail = layout(bounds.height);
            final int row = rowAt(event, bounds, rail);
            if (row == NO_ROW) return;
            final int index = rail.first() + row;
            try {
                final var target = transcript.modelToView2D(rail.starts().get(index));
                if (target == null) return;
                cancelAutoScroll();
                readingHistory = true;
                transcriptScroll.getVerticalScrollBar().setValue((int) target.getY() - transcript.getInsets().top);
            } catch (final javax.swing.text.BadLocationException ignored) {
                transcriptScroll.repaint();
            }
        }
    }

    private static final class TranscriptEntry {
        private final Sender sender;
        private final String id;
        private String title;
        private String kind;
        private final StringBuilder content;
        private String input = "";
        private String toolStatus = "";
        private boolean expanded;
        private boolean detailExpanded;
        private final List<ToolPreview> previews = new ArrayList<>();
        private boolean missingPreview;
        private boolean attachment;
        private boolean startsUserTurn;
        private boolean loadingImage;
        private AcpAttachment attachmentData;
        private String timestampText;
        private TurnCheckpointState checkpoint;
        private javax.swing.ImageIcon image;
        private final Map<String, javax.swing.ImageIcon> inlineImages = new LinkedHashMap<>();
        private final Map<String, AcpAttachment> inlineAttachments = new LinkedHashMap<>();
        private final java.util.Set<String> requestedImages = new java.util.HashSet<>();
        private int renderedStart = -1;
        private int renderedLength;
        private int renderedFooterLength;
        private int detailHeaderOffset = -1;
        private int imageScanOffset;
        private String cachedSummary = "";
        private boolean cachedFailed;
        private boolean cachedExpanded;
        private AcpMessageRenderer.StreamRender stream;

        private TranscriptEntry(
                final Sender sender,
                final String id,
                final String title,
                final String kind,
                final StringBuilder content) {
            this(sender, id, title, kind, content, "");
        }

        private TranscriptEntry(
                final Sender sender,
                final String id,
                final String title,
                final String kind,
                final StringBuilder content,
                final String timestampText) {
            this.sender = Objects.requireNonNull(sender, "sender");
            startsUserTurn = sender == Sender.USER;
            this.id = Objects.requireNonNull(id, "id");
            this.title = Objects.requireNonNull(title, "title");
            this.kind = Objects.requireNonNull(kind, "kind");
            this.content = Objects.requireNonNull(content, "content");
            this.timestampText = Objects.requireNonNullElse(timestampText, "");
        }

        private int weight() {
            if (sender != Sender.TOOL)
                return content.length()
                        + 1
                        + (image == null ? 0 : image.getIconWidth() * image.getIconHeight())
                        + inlineImages.values().stream()
                                .mapToInt(icon -> icon.getIconWidth() * icon.getIconHeight())
                                .sum();
            final int identityLength = title.isBlank() ? boundedToolMetadata(id).length() : title.length();
            final int kindLength = kind.isBlank() ? 0 : kind.length() + 3;
            final int separatorLength = identityLength == 0 ? 0 : 2;
            return identityLength
                    + kindLength
                    + separatorLength
                    + content.length()
                    + input.length()
                    + toolStatus.length()
                    + 1;
        }
    }

    /** Relative "now / 5m / 3h / 2d" stamp for the sidebar, with a date fallback for old rows. */
    private String relativeSessionTime(final String timestamp) {
        try {
            final java.time.Instant moment = java.time.Instant.parse(timestamp);
            final long minutes = Math.max(
                    0L,
                    java.time.Duration.between(moment, java.time.Instant.now()).toMinutes());
            if (minutes < 1) return localization.text("session.time.now");
            if (minutes < 60) return localization.format("session.time.minutes", minutes);
            final long hours = minutes / 60;
            if (hours < 24) return localization.format("session.time.hours", hours);
            final long days = hours / 24;
            if (days < 7) return localization.format("session.time.days", days);
            return DateTimeFormatter.ofPattern("yyyy-MM-dd")
                    .withZone(ZoneId.systemDefault())
                    .format(moment);
        } catch (DateTimeParseException invalid) {
            return "";
        }
    }

    static String sessionDateTime(final String timestamp, final ZoneId zone) {
        try {
            return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(zone)
                    .format(Instant.parse(timestamp));
        } catch (DateTimeParseException invalid) {
            // "active" and "unknown" are local placeholders, not user-facing dates.
            return "active".equals(timestamp) || "unknown".equals(timestamp) ? "" : timestamp;
        }
    }

    /**
     * Sidebar row in the reference layout: conversation title, the model document the chat is bound
     * to, and the relative activity stamp pinned to the right edge.
     */
    static final class SessionRenderer extends JPanel implements javax.swing.ListCellRenderer<SessionItem> {
        /** One family draws both scripts, so Chinese and Latin read at the same visual size. */
        private static final String[] CJK_FAMILIES = {
            "Microsoft YaHei UI",
            "Microsoft YaHei",
            "Microsoft JhengHei UI",
            "Yu Gothic UI",
            "Meiryo UI",
            "Malgun Gothic",
            "PingFang SC",
            "Noto Sans CJK SC",
            "Source Han Sans SC"
        };

        private final JLabel title = new JLabel();
        private final JLabel model = new JLabel();
        private final JLabel stamp = new JLabel();
        private int swipeOffsetX;
        private float rowAlpha = 1.0F;

        SessionRenderer() {
            super(new BorderLayout(8, 0));
            setBorder(BorderFactory.createEmptyBorder(
                    SESSION_TEXT_PADDING, SESSION_TITLE_PADDING, SESSION_TEXT_PADDING, SESSION_TITLE_PADDING));
            for (JLabel label : List.of(title, model, stamp)) {
                label.putClientProperty("html.disable", true);
            }
            title.setFont(rowFont(title.getFont(), Font.PLAIN, title.getFont().getSize2D() + 0.5F));
            model.setFont(rowFont(
                    model.getFont(), Font.PLAIN, Math.max(10.5F, model.getFont().getSize2D() - 0.5F)));
            stamp.setFont(rowFont(
                    stamp.getFont(), Font.PLAIN, Math.max(10F, stamp.getFont().getSize2D() - 1F)));
            stamp.setHorizontalAlignment(javax.swing.SwingConstants.TRAILING);
            stamp.setVerticalAlignment(javax.swing.SwingConstants.TOP);
            stamp.setBorder(BorderFactory.createEmptyBorder(2, 0, 0, 0));
            final JPanel text = new JPanel(new BorderLayout(0, 1));
            text.setOpaque(false);
            text.add(title, BorderLayout.NORTH);
            text.add(model, BorderLayout.CENTER);
            add(text, BorderLayout.CENTER);
            add(stamp, BorderLayout.EAST);
        }

        /**
         * Picks a font that draws CJK and Latin glyphs from the same physical family. Logical
         * fonts such as {@code Dialog} fall back to a differently sized CJK face, which makes the
         * Chinese and English parts of one row look like different font sizes.
         */
        private static Font rowFont(final Font base, final int style, final float size) {
            if (drawsCjkNatively(base)) return base.deriveFont(style, size);
            for (String family : CJK_FAMILIES) {
                final Font candidate = new Font(family, style, 12).deriveFont(size);
                // An unknown family resolves to the logical Dialog font.
                if (candidate.getFamily().equalsIgnoreCase(Font.DIALOG)) continue;
                if (candidate.canDisplayUpTo("猫") != -1) continue;
                return candidate;
            }
            return base.deriveFont(style, size);
        }

        private static boolean drawsCjkNatively(final Font font) {
            final String family = font.getFamily();
            if (family.equalsIgnoreCase(Font.DIALOG)
                    || family.equalsIgnoreCase(Font.DIALOG_INPUT)
                    || family.equalsIgnoreCase(Font.SANS_SERIF)
                    || family.equalsIgnoreCase(Font.SERIF)
                    || family.equalsIgnoreCase(Font.MONOSPACED)) {
                return false;
            }
            return font.canDisplayUpTo("猫") == -1;
        }

        JLabel titleLabel() {
            return title;
        }

        JLabel modelLabel() {
            return model;
        }

        JLabel stampLabel() {
            return stamp;
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends SessionItem> list,
                final SessionItem value,
                final int index,
                final boolean selected,
                final boolean focus) {
            if (list instanceof AcpAnimatedSessionList animated) {
                swipeOffsetX = animated.swipeOffsetForRow(index);
                rowAlpha = animated.alphaForRow(index);
            } else {
                swipeOffsetX = 0;
                rowAlpha = 1.0F;
            }
            final String modelName = value.model();
            final boolean hasModel = !modelName.isBlank();
            final Color secondary = selected ? list.getSelectionForeground() : AcpChatTheme.secondaryInk();
            title.setText(value.label());
            model.setVisible(hasModel);
            model.setText(hasModel ? modelName : "");
            stamp.setText(value.dateTime());
            setOpaque(!(list instanceof AcpAnimatedSessionList));
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            title.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            model.setForeground(secondary);
            stamp.setForeground(secondary);
            setToolTipText(value.label()
                    + (hasModel ? " · " + modelName : "")
                    + (value.stamp().isBlank() ? "" : " · " + value.stamp()));
            getAccessibleContext().setAccessibleName(getToolTipText());
            return this;
        }

        @Override
        protected void paintChildren(final java.awt.Graphics graphics) {
            if (swipeOffsetX == 0 && rowAlpha >= 0.999F) {
                super.paintChildren(graphics);
                return;
            }
            final java.awt.Graphics2D g = (java.awt.Graphics2D) graphics.create();
            try {
                if (rowAlpha < 0.999F) {
                    g.setComposite(java.awt.AlphaComposite.getInstance(
                            java.awt.AlphaComposite.SRC_OVER, Math.max(0.0F, Math.min(1.0F, rowAlpha))));
                }
                if (swipeOffsetX != 0) {
                    g.translate(swipeOffsetX, 0);
                }
                super.paintChildren(g);
            } finally {
                g.dispose();
            }
        }
    }

    /** Morphs the circular submit disc and icon smoothly between send and stop modes. */
    private final class SubmitSlotPanel extends JPanel {
        private static final int DISC_DIAMETER = 34;
        private static final int GLYPH_OFFSET = 8;
        private static final double MIN_GLYPH_SCALE = 0.65;
        private final AcpMotion.Track morphTrack = new AcpMotion.Track(0.0);
        private boolean stopMode;

        private SubmitSlotPanel() {
            super(new CardLayout());
            setOpaque(false);
        }

        void setStopMode(final boolean stop) {
            final boolean changed = stopMode != stop;
            stopMode = stop;
            ((CardLayout) getLayout()).show(this, stop ? "stop" : "send");
            if (!changed) return;
            final double target = stop ? 1.0 : 0.0;
            final int durationMs =
                    AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.SUBMIT_MORPH_MS;
            final AcpMotion.Curve curve = AcpMotion.isReduceMotion() ? AcpMotion.LINEAR : AcpMotion.EMPHASIZED;
            morphTrack.animateTo(target, durationMs, curve, this::repaint, this::repaint);
        }

        void stopAnimations() {
            morphTrack.stop();
        }

        @Override
        public void paint(final java.awt.Graphics graphics) {
            if (!morphTrack.isRunning()) {
                super.paint(graphics);
                return;
            }
            final double value = AcpMotion.clamp01(morphTrack.value());
            final double progress = stopMode ? value : 1.0 - value;
            final boolean reduceMotion = AcpMotion.isReduceMotion();
            final java.awt.Graphics2D g = (java.awt.Graphics2D) graphics.create();
            try {
                g.setRenderingHint(
                        java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                final Color sendDisc = send.isEnabled() ? AcpChatTheme.foreground() : AcpChatTheme.surface();
                final Color stopDisc = cancel.isEnabled() ? AcpChatTheme.error() : AcpChatTheme.surface();
                g.setColor(AcpMotion.blendColor(sendDisc, stopDisc, value));
                g.fillOval(1, 1, DISC_DIAMETER, DISC_DIAMETER);

                final Color sendGlyph = send.isEnabled() ? AcpChatTheme.inputBackground() : AcpChatTheme.muted();
                final Color stopGlyph = cancel.isEnabled() ? AcpChatTheme.inputBackground() : AcpChatTheme.muted();
                final AcpIcons.Kind outKind = stopMode ? AcpIcons.Kind.SEND : AcpIcons.Kind.STOP;
                final AcpIcons.Kind inKind = stopMode ? AcpIcons.Kind.STOP : AcpIcons.Kind.SEND;
                final Color outColor = stopMode ? sendGlyph : stopGlyph;
                final Color inColor = stopMode ? stopGlyph : sendGlyph;

                final float outAlpha = AcpMotion.exitAlpha(progress);
                if (outAlpha > 0.0F) {
                    final double scale = reduceMotion ? 1.0 : AcpMotion.lerp(1.0, MIN_GLYPH_SCALE, progress);
                    paintMorphGlyph(g, outKind, outColor, outAlpha, scale);
                }
                final float inAlpha = AcpMotion.enterAlpha(progress);
                if (inAlpha > 0.0F) {
                    final double scale = reduceMotion ? 1.0 : AcpMotion.lerp(MIN_GLYPH_SCALE, 1.0, progress);
                    paintMorphGlyph(g, inKind, inColor, inAlpha, scale);
                }
            } finally {
                g.dispose();
            }
        }

        private void paintMorphGlyph(
                final java.awt.Graphics2D graphics,
                final AcpIcons.Kind kind,
                final Color color,
                final float alpha,
                final double scale) {
            final java.awt.Graphics2D layer = (java.awt.Graphics2D) graphics.create();
            try {
                layer.setComposite(java.awt.AlphaComposite.SrcOver.derive(alpha));
                final double center = getWidth() / 2.0;
                layer.translate(center, getHeight() / 2.0);
                layer.scale(scale, scale);
                layer.translate(-center, -getHeight() / 2.0);
                final JLabel glyph = new JLabel();
                glyph.setForeground(color);
                AcpIcons.icon(kind).paintIcon(glyph, layer, GLYPH_OFFSET, GLYPH_OFFSET);
            } finally {
                layer.dispose();
            }
        }
    }

    static record SessionItem(String sessionId, String label, String dateTime, String model, String stamp) {
        SessionItem(final String sessionId, final String label, final String dateTime) {
            this(sessionId, label, dateTime, "", "");
        }

        SessionItem(final String sessionId, final String label, final String dateTime, final String model) {
            this(sessionId, label, dateTime, model, "");
        }

        SessionItem {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(label, "label");
            model = model == null ? "" : model;
            stamp = stamp == null ? "" : stamp;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
