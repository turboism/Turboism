package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.session.TurnCheckpointState;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.plugin.acp.support.AcpModelContextView;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpProjectAccess;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.text.AttributedCharacterIterator;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/**
 * Paired plugin-owned Swing windows for agent conversation and unified settings. Both windows share
 * one controller and hide rather than terminate it when closed.
 */
public final class AcpChatWindow implements AcpChatController.View {

    final AcpChatDialogs dialogs = new AcpChatDialogs(this);
    final AcpChatLayoutBuilder layout = new AcpChatLayoutBuilder(this);
    final AcpComposerOptionsPresenter composerOptionsPresenter = new AcpComposerOptionsPresenter(this);
    final AcpComposerInputController composerInput = new AcpComposerInputController(this);
    final AcpSessionPresenter sessionPresenter = new AcpSessionPresenter(this);
    final AcpWindowThemeSupport themeSupport = new AcpWindowThemeSupport(this);
    final AcpTranscriptRenderer transcriptRenderer = new AcpTranscriptRenderer(this);
    final AcpActivityGroupRenderer activityRenderer = new AcpActivityGroupRenderer(this);
    final AcpTranscriptInteractions interactions = new AcpTranscriptInteractions(this);

    final PluginLocalization localization;
    final JFrame agentFrame;
    final AcpTitleBar titleBar;

    final JPanel conversation = new AcpChatLayoutBuilder.PaperPanel(new BorderLayout());
    final CardLayout workspaceCards = new CardLayout();
    final JPanel workspacePages = new JPanel(workspaceCards);
    JPanel quickCommandsPage;

    final JFrame settingsFrame;
    final JComboBox<AgentItem> agentSelector = new JComboBox<>();
    final JTextField customCommand = new JTextField(30);
    final JTextField proxyAddress = new JTextField(30);
    final JButton connect = new JButton();
    final JButton quickConnect = new JButton();
    final JLabel quickConnecting = new JLabel();
    final JLabel settingsConnecting = new JLabel();
    final JButton detectAgents = new JButton();
    final JButton agentLogin = new JButton();
    final JButton agentLogout = new JButton();
    final JLabel agentDetection = new JLabel();
    final JLabel agentHint = new JLabel();
    final JLabel proxyHint = new JLabel();
    final AcpStatusDotLabel settingsConnectionDot = new AcpStatusDotLabel();
    final JLabel settingsStatus = new JLabel();
    final JTextArea initialPrompt = new AcpComposerPanel.PromptArea();
    final JButton settingsGuide = new JButton();
    final JButton saveSettings = new JButton();
    final JCheckBox toolCards = new JCheckBox();
    private AcpPluginSettings appearanceSettings;
    final JButton authenticate = new JButton();
    final DefaultListModel<SessionItem> sessions = new DefaultListModel<>();
    final List<SessionItem> allSessions = new ArrayList<>();
    String activeSessionId;
    final AcpTranscriptInteractions.MessageRail messageRail;
    final AcpAnimatedSessionList sessionList = new AcpAnimatedSessionList(sessions);
    final AcpComposerPanel.PromptSearchField sessionSearch;
    final CardLayout sessionListCards = new CardLayout();
    final JPanel sessionListContainer = new JPanel(sessionListCards);
    final JButton newSession = new JButton();
    final JButton exportSession = new JButton();
    final JButton reloadSession = new JButton();
    JPanel sessionHeaderPanel;
    JLabel sessionTitleLabel;

    final JPanel approvalOptions = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
    final ProjectAccessSwitch projectAccess;
    long scrollGeneration;
    boolean readingHistory;
    boolean attachmentStartsTurn;
    final JButton openGuide = new JButton();
    final JButton openSettings = new JButton();
    final Map<String, SessionItem> sessionDisplay = new LinkedHashMap<>();
    final AcpAnimatedTranscriptPane transcript = new AcpAnimatedTranscriptPane();
    final JScrollPane transcriptScroll = new JScrollPane(
            transcript, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

    final JTextArea prompt = new AcpComposerPanel.PromptArea();
    final AcpSlashCommands slashCommands = new AcpSlashCommands(prompt);
    final JButton send = new JButton();
    final JButton waitToSend = new JButton();
    final JButton sendNow = new JButton();
    final JButton attach = new AcpComposerPanel.OptionButton("");
    final AcpAttachmentStripPanel attachmentStrip = new AcpAttachmentStripPanel();
    final List<AcpAttachment> pendingAttachments = new ArrayList<>();
    int attachmentLoads;
    final Map<AcpAttachment, javax.swing.ImageIcon> attachmentPreviews = new LinkedHashMap<>();
    final java.util.Set<AcpAttachment> loadingPreviews = new java.util.HashSet<>();
    java.nio.file.Path attachmentBaseDirectory;
    final JButton cancel = new JButton();
    final AcpSubmitSlotPanel submitSlot = new AcpSubmitSlotPanel(send::isEnabled, cancel::isEnabled);
    AcpComposerPanel composerCard;
    final JButton composerAgent = new AcpComposerPanel.OptionButton("");
    JButton quickCommands;
    final JButton composerPermissionMode = new AcpComposerPanel.OptionButton("");
    final JButton composerTargetSdk = new AcpComposerPanel.OptionButton("");
    final JPanel composerOptions = new JPanel(new AcpComposerPanel.WrapLayout());
    final Map<String, JButton> composerOptionButtons = new LinkedHashMap<>();
    final AcpThemeControls.CollapsibleStripPanel composerTrack =
            new AcpThemeControls.CollapsibleStripPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));

    final JButton todoPill = new AcpComposerPanel.OptionButton("");
    final JButton tpsPill = new AcpComposerPanel.OptionButton("");
    final AcpStatusDotLabel connectionDot = new AcpStatusDotLabel();
    final JLabel agentStatus = new JLabel();
    final java.util.function.LongSupplier taskClock;
    int runningToolCount;
    int activitySpinnerStep;
    final AcpMotion.Track scrollTrack = new AcpMotion.Track(0.0);
    final TaskbarAttention taskbarAttention = new TaskbarAttention();
    final AcpPlanTracker planTracker = new AcpPlanTracker();
    final AcpTurnMeter turnMeter;
    final java.beans.PropertyChangeListener uiDefaultsListener;
    long taskStartedNanos;
    long taskElapsedSeconds;
    String taskState = "";
    String taskError = "";
    StatusTone currentStatusTone = StatusTone.ERROR;
    final List<AcpTranscriptRenderer.TranscriptEntry> transcriptEntries = new ArrayList<>();
    final Map<String, AcpTranscriptRenderer.TranscriptEntry> tools = new LinkedHashMap<>();
    final AtomicBoolean acceptingEvents = new AtomicBoolean(true);
    Map<String, String> detectedPaths = Map.of();
    Map<String, AgentAvailability.Detection> detectionResults = Map.of();
    List<AcpAuthMethod> authMethods = List.of();
    List<AcpConfigOption> currentConfigOptions = List.of();
    AcpChatController.PermissionMode permissionMode = AcpChatController.PermissionMode.DEFAULT;
    boolean extendedControlsBound;
    boolean scrollToBottomScheduled;
    boolean applyingOptions;
    boolean configUpdating;
    boolean applyingSessions;
    boolean applyingAgents;
    volatile boolean userSelectionDirty;
    volatile boolean themeReady;
    boolean connected;
    boolean connecting;
    boolean durableSessionsAvailable;
    boolean localHistory;
    boolean replayingHistory;
    String replyAgent;

    boolean prompting;
    String submittedPrompt;
    final ArrayDeque<String> followUps = new ArrayDeque<>();
    boolean dispatchingFollowUp;

    enum StopIntent {
        NONE,
        STOP,
        REPLACE
    }

    StopIntent stopIntent = StopIntent.NONE;
    AcpTranscriptRenderer.TranscriptEntry recalledPrompt;
    String promptDraft;
    String lastLifecycleMessage = "";
    int transcriptChars;
    Runnable onConnect = () -> {};
    Consumer<String> onPrompt = ignored -> {};
    Runnable onCancel = () -> {};
    BiConsumer<String, String> onConfig = (id, value) -> {};
    Runnable onNewSession = () -> {};
    Consumer<String> onSelectSession = ignored -> {};
    Consumer<String> onDeleteSession = ignored -> {};
    BiConsumer<String, String> onRenameSession = (id, title) -> {};
    BiConsumer<String, Boolean> onPinSession = (id, pinned) -> {};
    BiConsumer<String, Consumer<AcpMarkdownExporter.ExportedMarkdown>> onExportSession =
            (id, callback) -> callback.accept(null);
    Runnable onDetectAgents = () -> {};
    Consumer<String> onAuthenticate = ignored -> {};
    Runnable onAgentLogin = () -> {};
    Runnable onAgentLogout = () -> {};
    Runnable onSaveSettings = () -> {};
    Consumer<AcpChatController.PermissionMode> onSelectPermissionMode = ignored -> {};
    Consumer<AcpTargetSdk> onSelectTargetSdk = ignored -> {};
    Runnable onRefreshTargetSdk = () -> {};
    Consumer<String> onTurnCheckpointAction = ignored -> {};
    Runnable onGuideDismissed = () -> {};
    AcpTargetSdk targetSdk = AcpTargetSdk.AUTO;
    List<AcpTargetSdk> targetSdkChoices = List.of(AcpTargetSdk.values());
    boolean targetSdkControlBound;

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
                AcpWindowThemeSupport.ensureSwingUis(taskClock),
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
        this.messageRail = interactions.new MessageRail();
        sessionSearch = new AcpComposerPanel.PromptSearchField(localization.text("session.search.placeholder"));
        projectAccess = new ProjectAccessSwitch(localization.text(ACCESS_READ), localization.text(ACCESS_WRITE));
        agentFrame = layout.frame("window.agent-title");
        settingsFrame = layout.frame("window.settings-title");
        toolCards.setSelected(true);
        toolCards.addActionListener(event -> {
            if (appearanceSettings != null && !appearanceSettings.writeToolCards(toolCards.isSelected())) {
                toolCards.setSelected(appearanceSettings.toolCards());
                settingsStatus.setText(localization.text(ACCESS_SAVE_FAILED));
                return;
            }
            transcriptRenderer.renderTranscript();
        });
        layout.configureComponents(selectedAgentId, savedCustomCommand, savedInitialPrompt, savedProxyAddress);
        titleBar = new AcpTitleBar(localization, exportSession, reloadSession, openSettings);
        uiDefaultsListener = themeSupport.createUiDefaultsListener();
        layout.finishWindowSetup();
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
        layout.bindActions(
                connectAction,
                promptAction,
                cancelAction,
                configAction,
                newSessionAction,
                selectSessionAction,
                refreshSessionsAction,
                detectAgentsAction,
                authenticateAction,
                agentLoginAction,
                agentLogoutAction,
                saveSettingsAction);
    }

    /**
     * Handles bind extended controls.
     *
     * @param selectPermissionModeAction the select permission mode action
     */
    public void bindExtendedControls(final Consumer<AcpChatController.PermissionMode> selectPermissionModeAction) {
        composerOptionsPresenter.bindExtendedControls(selectPermissionModeAction);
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
     * Binds session rename, pin, and Markdown export actions.
     *
     * @param renameSessionAction callback accepting {@code (sessionId, newTitle)}
     * @param pinSessionAction callback accepting {@code (sessionId, pinned)}
     * @param exportSessionAction callback accepting {@code (sessionId, onReady)}
     */
    public void bindSessionManagement(
            final BiConsumer<String, String> renameSessionAction,
            final BiConsumer<String, Boolean> pinSessionAction,
            final BiConsumer<String, Consumer<AcpMarkdownExporter.ExportedMarkdown>> exportSessionAction) {
        onRenameSession = Objects.requireNonNull(renameSessionAction, "renameSessionAction");
        onPinSession = Objects.requireNonNull(pinSessionAction, "pinSessionAction");
        onExportSession = Objects.requireNonNull(exportSessionAction, "exportSessionAction");
    }

    /**
     * Binds the project read/write access toggle and reload action.
     *
     * @param access the project access controller
     * @param reload the reload action
     */
    public void bindProjectAccess(final AcpProjectAccess access, final Runnable reload) {
        layout.bindProjectAccess(access, reload);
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
        composerOptionsPresenter.bindTargetSdkControl(selectTargetSdkAction, refreshTargetSdkAction);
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
        dialogs.showGuide();
    }

    /**
     * Handles show guide.
     *
     * @param anchor the anchor
     */
    public void showGuide(final Window anchor) {
        dialogs.showGuide(anchor);
    }

    /** Test seam: exposes the lazily created onboarding guide window. */
    AcpGuideWindow guideWindowForTesting() {
        return dialogs.guideWindowForTesting();
    }

    /**
     * Returns the agent selector control.
     *
     * @return the agent selector combo box
     */
    public JComboBox<AgentItem> agentSelector() {
        return agentSelector;
    }

    /**
     * Returns the currently selected agent identifier.
     *
     * @return the selected agent identifier
     */
    public String agentId() {
        final Object selected = agentSelector.getSelectedItem();
        return selected instanceof AgentItem item ? item.id() : AcpPluginSettings.defaultAgentId();
    }

    /**
     * Returns the trimmed custom agent command text.
     *
     * @return the custom agent command
     */
    public String customCommand() {
        return customCommand.getText().strip();
    }

    /**
     * Returns the configured initial prompt text.
     *
     * @return the initial prompt
     */
    public String initialPrompt() {
        return initialPrompt.getText();
    }

    /**
     * Returns the trimmed proxy address text.
     *
     * @return the proxy address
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
     * Claims the auto-connect slot if not already connected or connecting.
     *
     * @return {@code true} if auto-connect was claimed
     */
    public boolean claimAutoConnect() {
        return sessionPresenter.claimAutoConnect();
    }

    /**
     * @return the model-entity and viewport selection context handle
     */
    public AcpModelContextView modelContext() {
        return composerInput.modelContext();
    }

    /**
     * Updates the active project label in the title bar.
     *
     * @param projectName the active project name
     */
    public void showActiveProject(final String projectName) {
        if (!acceptingEvents.get()) return;
        titleBar.setActiveProject(projectName);
    }

    /** Handles show agent and front. */
    public void showAgentAndFront() {
        if (targetSdkControlBound) onRefreshTargetSdk.run();
        AcpChatLayoutBuilder.showAndFront(agentFrame, prompt);
    }

    /** Handles show settings and front. */
    public void showSettingsAndFront() {
        AcpChatLayoutBuilder.showAndFront(settingsFrame, null);
    }

    void showQuickCommandsPage(final JPanel page) {
        if (!acceptingEvents.get()) return;
        if (quickCommandsPage != null) workspacePages.remove(quickCommandsPage);
        quickCommandsPage = Objects.requireNonNull(page, "page");
        workspacePages.add(quickCommandsPage, WORKSPACE_QUICK_COMMANDS);
        workspaceCards.show(workspacePages, WORKSPACE_QUICK_COMMANDS);
        AcpThemeControls.applyThemeTree(quickCommandsPage);
        AcpWindowThemeSupport.tintPanels(quickCommandsPage, AcpChatTheme.workspace());
        workspacePages.revalidate();
        workspacePages.repaint();
    }

    void showAgentWorkspace() {
        if (!acceptingEvents.get()) return;
        workspaceCards.show(workspacePages, WORKSPACE_AGENT);
        workspacePages.revalidate();
        workspacePages.repaint();
        prompt.requestFocusInWindow();
    }

    /** Handles dispose. */
    public void dispose() {
        layout.disposeWindow();
    }

    @Override
    public void showConnecting(final String agentLabel) {
        sessionPresenter.showConnecting(agentLabel);
    }

    @Override
    public void showConnected(
            final AcpClient.AcpAgentInfo agentInfo,
            final List<AcpConfigOption> options,
            final boolean durableSessions,
            final AcpClient.McpAttachment mcpAttachment) {
        sessionPresenter.showConnected(agentInfo, options, durableSessions, mcpAttachment);
    }

    @Override
    public void showAuthRequired(final List<AcpAuthMethod> methods) {
        sessionPresenter.showAuthRequired(methods);
    }

    @Override
    public void showConfigOptions(final List<AcpConfigOption> options) {
        sessionPresenter.showConfigOptions(options);
    }

    @Override
    public void showConfigUpdating(final String optionId) {
        sessionPresenter.showConfigUpdating(optionId);
    }

    @Override
    public void showConfigFailure(final String optionId, final List<AcpConfigOption> confirmedOptions) {
        sessionPresenter.showConfigFailure(optionId, confirmedOptions, null);
    }

    @Override
    public void showConfigFailure(
            final String optionId, final List<AcpConfigOption> confirmedOptions, final String detail) {
        sessionPresenter.showConfigFailure(optionId, confirmedOptions, detail);
    }

    @Override
    public void showSessions(
            final List<AcpSessionSummary> available, final String activeSessionId, final boolean durableSessions) {
        sessionPresenter.showSessions(available, activeSessionId, durableSessions);
    }

    @Override
    public void showDetectionResults(final Map<String, AgentAvailability.Detection> results) {
        sessionPresenter.showDetectionResults(results);
    }

    @Override
    public void showDetectedAgents(final Map<String, String> detected) {
        sessionPresenter.showDetectedAgents(detected);
    }

    @Override
    public boolean isUserSelectionDirty() {
        return userSelectionDirty;
    }

    @Override
    public void showAgentSelected(final String agentId) {
        sessionPresenter.showAgentSelected(agentId);
    }

    @Override
    public void showHistory(List<ConversationHistory.Message> rows, String agent) {
        sessionPresenter.showHistory(rows, agent);
    }

    @Override
    public void animateSessionSwitch() {
        sessionPresenter.animateSessionSwitch();
    }

    @Override
    public void showSessionCreating(final boolean creating) {
        sessionPresenter.showSessionCreating(creating);
    }

    @Override
    public void clearTranscript() {
        transcriptRenderer.clearTranscript();
    }

    @Override
    public void showPrompting() {
        sessionPresenter.showPrompting();
    }

    @Override
    public void showPromptComplete(final String stopReason) {
        sessionPresenter.showPromptComplete(stopReason);
    }

    @Override
    public void showFailure(final String localizationKey) {
        sessionPresenter.showFailure(localizationKey);
    }

    @Override
    public void showSessionFailure(final String localizationKey) {
        sessionPresenter.showSessionFailure(localizationKey);
    }

    @Override
    public void showSessionFailure(final String localizationKey, final String details) {
        sessionPresenter.showSessionFailure(localizationKey, details);
    }

    @Override
    public void showDisconnected() {
        sessionPresenter.showDisconnected();
    }

    @Override
    public void showSettingsSaved() {
        sessionPresenter.showSettingsSaved();
    }

    @Override
    public void appendUser(final String text) {
        transcriptRenderer.appendUser(text);
    }

    @Override
    public void appendAgent(final String text) {
        transcriptRenderer.appendAgent(text);
    }

    @Override
    public void appendThinking(final String text) {
        transcriptRenderer.appendThinking(text);
    }

    @Override
    public void appendTool(final String toolCallId, final String title, final String kind, final String status) {
        transcriptRenderer.appendTool(toolCallId, title, kind, status);
    }

    @Override
    public void updateTool(final String toolCallId, final String status, final String content) {
        transcriptRenderer.updateTool(toolCallId, status, content);
    }

    @Override
    public void updateToolInput(final String toolCallId, final String input) {
        transcriptRenderer.updateToolInput(toolCallId, input);
    }

    @Override
    public void showPlan(final List<AcpPlanTracker.Item> items) {
        sessionPresenter.showPlan(items);
    }

    @Override
    public void recordUsageTokens(final long outputTokens) {
        sessionPresenter.recordUsageTokens(outputTokens);
    }

    @Override
    public void onPermissionWaitChanged(final boolean waiting) {
        sessionPresenter.onPermissionWaitChanged(waiting);
    }

    @Override
    public void showPermissionMode(final AcpChatController.PermissionMode mode) {
        sessionPresenter.showPermissionMode(mode);
    }

    @Override
    public void showTargetSdk(final AcpTargetSdk sdk) {
        sessionPresenter.showTargetSdk(sdk);
    }

    @Override
    public void showTargetSdk(final AcpTargetSdk sdk, final List<AcpTargetSdk> availableChoices) {
        sessionPresenter.showTargetSdk(sdk, availableChoices);
    }

    @Override
    public AcpListener.PermissionDecision requestPermission(final AcpListener.PermissionRequest request) {
        return dialogs.requestPermission(request);
    }

    @Override
    public AcpQuestion.Response requestQuestion(final AcpQuestion.Request request) {
        return dialogs.requestQuestion(request);
    }

    @Override
    public boolean confirmCustomCommand(final String command) {
        return dialogs.confirmCustomCommand(command);
    }

    JFrame resolveCustomCommandDialogOwner() {
        return dialogs.resolveCustomCommandDialogOwner();
    }

    JFrame resolveCustomCommandDialogOwner(
            final boolean settingsVisible, final boolean settingsActive, final boolean agentVisible) {
        return dialogs.resolveCustomCommandDialogOwner(settingsVisible, settingsActive, agentVisible);
    }

    JDialog createCustomCommandDialog(final JFrame owner, final String command, final AtomicBoolean approved) {
        return dialogs.createCustomCommandDialog(owner, command, approved);
    }

    static String sanitizeCustomCommandForDialog(final String command) {
        return AcpChatDialogs.sanitizeCustomCommandForDialog(command);
    }

    @Override
    public void showTurnCheckpoint(final TurnCheckpointState checkpoint) {
        transcriptRenderer.showTurnCheckpoint(checkpoint);
    }

    @Override
    public void updateTurnCheckpoints(final List<TurnCheckpointState> checkpoints) {
        transcriptRenderer.updateTurnCheckpoints(checkpoints);
    }

    @Override
    public void showCheckpointFeedback(final String localizationKey, final boolean error) {
        transcriptRenderer.showCheckpointFeedback(localizationKey, error);
    }

    @Override
    public void confirmCheckpointRollbackAsync(final TurnCheckpointState checkpoint, final Consumer<Boolean> onResult) {
        dialogs.confirmCheckpointRollbackAsync(checkpoint, onResult);
    }

    @Override
    public boolean confirmCheckpointRollback(final TurnCheckpointState checkpoint) {
        return dialogs.confirmCheckpointRollback(checkpoint);
    }

    JPopupMenu buildTodoPopover() {
        return composerOptionsPresenter.buildTodoPopover();
    }

    static Dimension permissionDialogMinimum() {
        return AcpChatDialogs.permissionDialogMinimum();
    }

    static void ensureMinimumSize(final Component component, final Dimension minimum) {
        AcpChatDialogs.ensureMinimumSize(component, minimum);
    }

    /**
     * Sets the plugin settings used by composer quick commands and custom models.
     *
     * @param settings the plugin settings
     */
    public void setQuickCommandSettings(final AcpPluginSettings settings) {
        composerInput.setQuickCommandSettings(settings);
        composerOptionsPresenter.setSettings(settings);
        appearanceSettings = settings;
        toolCards.setSelected(settings.toolCards());
    }

    boolean runQuickCommand(final String text) {
        return composerInput.runQuickCommand(text);
    }

    @Override
    public void showCommands(final List<String> commands, final boolean codex) {
        composerInput.showCommands(commands, codex);
    }

    @Override
    public void showCommandDescriptors(
            final List<dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor> commands,
            final boolean codex) {
        composerInput.showCommandDescriptors(commands, codex);
    }

    /**
     * Sets the base directory used for resolving relative attachment paths.
     *
     * @param directory the base directory
     */
    public void setAttachmentBaseDirectory(final java.nio.file.Path directory) {
        composerInput.setAttachmentBaseDirectory(directory);
    }

    /**
     * Returns the currently staged composer attachments.
     *
     * @return the staged attachments
     */
    public List<AcpAttachment> attachments() {
        return composerInput.attachments();
    }

    void addAttachments(final List<AcpAttachment> attachments) {
        composerInput.addAttachments(attachments);
    }

    @Override
    public void appendAttachment(final AcpAttachment attachment, final boolean user) {
        interactions.appendAttachment(attachment, user);
    }

    /**
     * Installs the conversation composer contract: unmodified Enter submits, while Shift+Enter,
     * Ctrl+Enter, and Ctrl+Shift+Enter retain multiline editing. Enter remains available to the
     * platform input method while it owns uncommitted composition text.
     */
    static AtomicBoolean configurePromptKeys(final JTextArea input, final Runnable submit) {
        return AcpComposerInputController.configurePromptKeys(input, submit);
    }

    static boolean hasUncommittedText(final AttributedCharacterIterator text, final int committedCharacters) {
        return AcpComposerInputController.hasUncommittedText(text, committedCharacters);
    }

    static boolean recordLifecycleMessage(final String previous, final String next) {
        return AcpSessionPresenter.recordLifecycleMessage(previous, next);
    }

    void refreshTaskStatus() {
        sessionPresenter.refreshTaskStatus();
    }

    static String selectedConfigValue(final JComboBox<AcpConfigOption.Choice> combo) {
        return AcpComposerOptionsPresenter.selectedConfigValue(combo);
    }

    static int safePrefixLength(final CharSequence text, final int requested) {
        return AcpTranscriptRenderer.safePrefixLength(text, requested);
    }

    static String formatMessageTimestamp(final Instant instant, final ZoneId zone, final java.util.Locale locale) {
        return AcpTranscriptRenderer.formatMessageTimestamp(instant, zone, locale);
    }

    AcpThemeControls.ThemedPopupMenu buildImageContextMenu(final ImageSource source) {
        return interactions.buildImageContextMenu(source);
    }

    ImageSource imageAtOffset(final int offset) {
        return interactions.imageAtOffset(offset);
    }

    static void installFallbackSwingUis(final javax.swing.UIDefaults defaults) {
        AcpWindowThemeSupport.installFallbackSwingUis(defaults);
    }

    static String boundedToolMetadata(final String value) {
        return AcpActivityGroupRenderer.boundedToolMetadata(value);
    }

    void refreshTheme() {
        themeSupport.refreshTheme();
    }

    enum Sender {
        USER,
        AGENT,
        SYSTEM,
        ERROR,
        TOOL,
        THINKING
    }

    /** Selector item carrying the profile id; the label is rendered from the catalog. */
    record AgentItem(String id, String unused) {
        AgentItem {
            Objects.requireNonNull(id, "id");
        }
    }

    record ImageSource(AcpAttachment attachment, javax.swing.ImageIcon icon) {}

    JPopupMenu buildSessionContextMenu(final SessionItem item) {
        return sessionPresenter.buildSessionContextMenu(item);
    }

    JDialog createRenameSessionDialog(final Window owner, final SessionItem item, final Consumer<String> onConfirm) {
        return sessionPresenter.createRenameSessionDialog(owner, item, onConfirm);
    }

    static String sessionDateTime(final String timestamp, final ZoneId zone) {
        return AcpWindowThemeSupport.sessionDateTime(timestamp, zone);
    }

    static final class SessionRenderer extends AcpSessionRowRenderer {
        SessionRenderer() {}

        SessionRenderer(final String pinnedBadge) {
            super(pinnedBadge);
        }
    }

    static record SessionItem(
            String sessionId, String label, String dateTime, String model, String stamp, boolean pinned) {
        SessionItem(final String sessionId, final String label, final String dateTime) {
            this(sessionId, label, dateTime, "", "", false);
        }

        SessionItem(final String sessionId, final String label, final String dateTime, final String model) {
            this(sessionId, label, dateTime, model, "", false);
        }

        SessionItem(
                final String sessionId,
                final String label,
                final String dateTime,
                final String model,
                final String stamp) {
            this(sessionId, label, dateTime, model, stamp, false);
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
