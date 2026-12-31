package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.session.TurnCheckpointState;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.session.AcpSessionActions;
import dev.turboism.plugin.acp.ui.session.AcpSessionItem;
import dev.turboism.plugin.acp.ui.theme.AcpAgentIcons;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import java.awt.Color;
import java.awt.Window;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.JDialog;
import javax.swing.JPopupMenu;

final class AcpSessionPresenter {

    final AcpChatWindow window;
    private Predicate<AcpSessionItem> deleteSessionConfirmer;
    private TurboismProgressDialog sessionCreateProgress;
    private boolean creatingSession;

    AcpSessionPresenter(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
        this.deleteSessionConfirmer = this::showDeleteSessionConfirmDialog;
    }

    void setDeleteSessionConfirmerForTest(final Predicate<AcpSessionItem> confirmer) {
        this.deleteSessionConfirmer = confirmer == null ? this::showDeleteSessionConfirmDialog : confirmer;
    }

    boolean claimAutoConnect() {
        if (window.connected || window.connecting) return false;
        window.connecting = true;
        setConnectionButtonsEnabled(false);
        return true;
    }

    void showConnecting(final String agentLabel) {
        if (!window.acceptingEvents.get()) return;
        window.composerInput.showCommands(List.of(), false);
        window.connected = false;
        window.connecting = true;
        window.prompting = false;
        window.configUpdating = false;
        window.authenticate.setVisible(false);
        showLifecycleStatus("status.connecting", StatusTone.WORKING);
        updateConnectionButtons("button.connecting", false);
        setConversationControls(false, false);
    }

    void showConnected(
            final AcpClient.AcpAgentInfo agentInfo,
            final List<AcpConfigOption> options,
            final boolean durableSessions,
            final AcpClient.McpAttachment mcpAttachment) {
        if (!window.acceptingEvents.get()) return;
        window.connected = true;
        window.connecting = false;
        window.durableSessionsAvailable = durableSessions;
        window.prompting = false;
        window.configUpdating = false;
        window.authenticate.setVisible(false);
        showConfigOptions(options);
        final String statusText = window.localization.text("status.connected");
        window.currentStatusTone = StatusTone.CONNECTED;
        setStatusText(statusText, AcpWindowThemeSupport.statusColor(StatusTone.CONNECTED));
        updateConnectionButtons("button.reconnect", true);
        window.agentLogout.setEnabled(true);
        setConversationControls(true, false);
        final String display = agentInfo.displayName();
        final String connectedMessage =
                display.isBlank() ? statusText : window.localization.format("transcript.agent-info", display);
        if (recordLifecycleMessage(window.lastLifecycleMessage, connectedMessage)) {
            window.lastLifecycleMessage = connectedMessage;
            window.transcriptRenderer.appendSystem(connectedMessage);
        }
        switch (mcpAttachment) {
            case STDIO -> {}
            case HTTP_READ_ONLY ->
                window.transcriptRenderer.appendSystem(window.localization.text("transcript.mcp-read-only"));
            case NONE -> window.transcriptRenderer.appendSystem(window.localization.text("transcript.mcp-unavailable"));
        }
        window.prompt.requestFocusInWindow();
    }

    void showAuthRequired(final List<AcpAuthMethod> methods) {
        if (!window.acceptingEvents.get()) return;
        window.connected = false;
        window.connecting = false;
        window.prompting = false;
        window.configUpdating = false;
        window.authMethods = List.copyOf(Objects.requireNonNullElse(methods, List.of()));
        window.authenticate.setText(window.localization.text("button.sign-in"));
        window.authenticate.setVisible(!window.authMethods.isEmpty());
        showLifecycleStatus("status.auth-required", StatusTone.WORKING);
        updateConnectionButtons("button.reconnect", true);
        window.agentLogout.setEnabled(false);
        setConversationControls(false, false);
        window.transcriptRenderer.appendSystem(window.localization.text("transcript.auth-required"));
    }

    void showConfigOptions(final List<AcpConfigOption> options) {
        if (!window.acceptingEvents.get()) return;
        window.currentConfigOptions = List.copyOf(Objects.requireNonNullElse(options, List.of()));
        window.configUpdating = false;
        window.applyingOptions = true;
        try {
            window.composerOptionsPresenter.rebuildComposerOptions(window.currentConfigOptions);
        } finally {
            window.applyingOptions = false;
        }
        window.composerOptionsPresenter.refreshDeepSeekModelsAsync();
        if (window.connected && !window.prompting && window.currentStatusTone == StatusTone.ERROR) {
            window.currentStatusTone = StatusTone.CONNECTED;
            setStatusText(
                    window.localization.text("status.connected"),
                    AcpWindowThemeSupport.statusColor(StatusTone.CONNECTED));
        }
    }

    void showConfigUpdating(final String optionId) {
        if (!window.acceptingEvents.get()) return;
        window.configUpdating = true;
        window.composerOptionButtons.values().forEach(button -> button.setEnabled(false));
    }

    void showConfigFailure(final String optionId, final List<AcpConfigOption> confirmedOptions, final String detail) {
        if (!window.acceptingEvents.get()) return;
        window.configUpdating = false;
        window.applyingOptions = false;
        showConfigOptions(confirmedOptions);
        final String summary = window.localization.text("status.config-failed");
        final String errorText = detail == null || detail.isBlank() ? summary : summary + "\n" + detail;
        window.transcriptRenderer.appendError(errorText);
        setConversationControls(window.connected, window.prompting);
    }

    void showSessions(
            final List<AcpSessionSummary> available, final String activeSessionId, final boolean durableSessions) {
        if (!window.acceptingEvents.get()) return;
        window.durableSessionsAvailable = durableSessions;
        window.activeSessionId = activeSessionId;
        final Map<String, AcpSessionSummary> unique = new LinkedHashMap<>();
        for (AcpSessionSummary summary : available) unique.putIfAbsent(summary.sessionId(), summary);
        if (activeSessionId != null && !unique.containsKey(activeSessionId)) {
            unique.put(activeSessionId, new AcpSessionSummary(activeSessionId, "unknown"));
        }
        window.allSessions.clear();
        int row = 0;
        for (AcpSessionSummary summary : unique.values()) {
            final AcpSessionItem previous = window.sessionDisplay.get(summary.sessionId());
            final String fallback = window.localization.format("session.label", row + 1);
            final String relative = window.themeSupport.relativeSessionTime(summary.updatedAt());
            final String date = relative.isBlank() && previous != null ? previous.dateTime() : relative;
            final String absolute = AcpWindowThemeSupport.sessionDateTime(summary.updatedAt(), ZoneId.systemDefault());
            final AcpSessionItem item = new AcpSessionItem(
                    summary.sessionId(),
                    summary.title().isBlank() ? fallback : summary.title(),
                    date,
                    summary.model(),
                    absolute,
                    summary.pinned());
            window.sessionDisplay.put(item.sessionId(), item);
            window.allSessions.add(item);
            row++;
        }
        window.sessionDisplay.keySet().retainAll(unique.keySet());
        applySessionFilter();
        setConversationControls(window.connected, window.prompting || window.dispatchingFollowUp);
    }

    void applySessionFilter() {
        window.applyingSessions = true;
        try {
            AcpSessionActions.applyFilter(
                    window.sessionSearch,
                    window.sessionList,
                    window.allSessions,
                    window.sessions,
                    window.activeSessionId,
                    window.sessionListCards,
                    window.sessionListContainer,
                    SESSION_CARD_LIST,
                    SESSION_CARD_EMPTY);
        } finally {
            window.applyingSessions = false;
        }
    }

    void showDetectionResults(final Map<String, AgentAvailability.Detection> results) {
        if (window.acceptingEvents.get()) window.detectionResults = Map.copyOf(results);
    }

    void showDetectedAgents(final Map<String, String> detected) {
        if (!window.acceptingEvents.get()) return;
        window.detectedPaths = Map.copyOf(Objects.requireNonNullElse(detected, Map.of()));
        final String previous = window.agentId();
        window.applyingAgents = true;
        try {
            window.agentSelector.removeAllItems();
            for (AgentProfile profile : AgentCatalog.profiles()) {
                if (!window.detectedPaths.getOrDefault(profile.id(), "").isBlank()
                        || (window.detectionResults.containsKey(profile.id())
                                && window.detectionResults.get(profile.id()).executable() != null))
                    window.agentSelector.addItem(new AgentItem(profile.id(), null));
            }
            window.agentSelector.addItem(CUSTOM_ITEM);
            selectAgentItem(previous);
        } finally {
            window.applyingAgents = false;
        }
        window.agentSelector.repaint();
        updateAgentDetail();
        final String completed = window.localization.text("status.detection-complete");
        window.settingsStatus.setText(completed);
        window.settingsStatus.setToolTipText(completed);
    }

    void showAgentSelected(final String agentId) {
        if (!window.acceptingEvents.get() || window.userSelectionDirty) return;
        selectAgentItem(agentId);
        updateAgentDetail();
    }

    void showHistory(List<ConversationHistory.Message> rows, String agent) {
        if (!window.acceptingEvents.get()) return;
        window.localHistory = true;
        window.replyAgent = agent;
        if (rows.isEmpty()) return;
        window.replayingHistory = true;
        try {
            for (var row : rows) {
                switch (row.role()) {
                    case ConversationHistory.TOOL ->
                        window.transcriptRenderer.appendTool(row.call(), row.text(), row.kind(), row.status());
                    case ConversationHistory.UPDATE ->
                        window.transcriptRenderer.updateTool(row.call(), row.status(), row.text());
                    case ConversationHistory.SWITCH -> {
                        final var entry = new AcpTranscriptRenderer.TranscriptEntry(
                                Sender.SYSTEM,
                                "",
                                "",
                                "",
                                new StringBuilder(window.localization.format(
                                        "transcript.harness-switched", row.text(), row.agent())),
                                AcpWindowThemeSupport.sessionDateTime(row.time(), ZoneId.systemDefault()));
                        window.transcriptEntries.add(entry);
                        window.transcriptChars += entry.weight();
                    }
                    case ConversationHistory.CHECKPOINT -> {
                        if (row.checkpointSteps() > 0) {
                            final var entry = new AcpTranscriptRenderer.TranscriptEntry(
                                    Sender.SYSTEM,
                                    "",
                                    "",
                                    "",
                                    new StringBuilder(),
                                    AcpWindowThemeSupport.sessionDateTime(row.time(), ZoneId.systemDefault()));
                            entry.checkpoint =
                                    TurnCheckpointState.historical(row.checkpointSteps(), row.checkpointLabels());
                            window.transcriptEntries.add(entry);
                            window.transcriptChars += entry.weight();
                        }
                    }
                    default -> {
                        if (ConversationHistory.ATTACHMENT.equals(row.role())
                                && AcpToolImageLabel.isToolImageLabel(row.text())) {
                            final String key = AcpToolImageLabel.toolId(row.text());
                            final var source = window.tools.get(row.call());
                            if (source != null) source.missingPreview = true;
                            else if (!key.isEmpty()) {
                                window.tools.values().stream()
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
                                attachment ? window.localization.format(ATTACHMENT_REFERENCE, row.text()) : row.text();
                        final String timestamp =
                                AcpWindowThemeSupport.sessionDateTime(row.time(), ZoneId.systemDefault());
                        final var entry = new AcpTranscriptRenderer.TranscriptEntry(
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
                        window.transcriptEntries.add(entry);
                        window.transcriptChars += entry.weight();
                    }
                }
            }
        } finally {
            window.replayingHistory = false;
        }
        window.transcriptRenderer.trimTranscript();
        window.transcriptRenderer.renderTranscript();
        window.transcriptRenderer.scheduleScrollToBottom(true, true);
    }

    void animateSessionSwitch() {
        if (window.acceptingEvents.get()) window.transcript.triggerPaneFade();
    }

    void showSessionCreating(final boolean creating) {
        if (!window.acceptingEvents.get()) return;
        creatingSession = creating;
        if (creating) {
            window.newSession.setEnabled(false);
            if (sessionCreateProgress == null && window.agentFrame.isShowing()) {
                sessionCreateProgress = new TurboismProgressDialog(
                        window.localization.text(NEW_SESSION_TITLE_KEY),
                        window.localization.text(SESSION_CREATING_STATUS_KEY));
                sessionCreateProgress.show(window.agentFrame);
            }
            return;
        }
        closeSessionCreateProgress();
        window.newSession.setEnabled(window.connected && !window.prompting);
    }

    void closeSessionCreateProgress() {
        final TurboismProgressDialog active = sessionCreateProgress;
        sessionCreateProgress = null;
        if (active != null) active.close();
    }

    void showPrompting() {
        if (!window.acceptingEvents.get()) return;
        if (window.dispatchingFollowUp) {
            window.followUps.removeFirst();
            window.dispatchingFollowUp = false;
        }
        window.stopIntent = StopIntent.NONE;
        if (!window.prompting) {
            window.taskStartedNanos = window.taskClock.getAsLong();
            window.taskElapsedSeconds = 0;
            window.turnMeter.startTurn();
        }
        window.prompting = true;
        window.taskState = WORKING_STATE;
        window.taskError = "";
        window.taskbarAttention.stop();
        if (window.submittedPrompt != null && window.prompt.getText().strip().equals(window.submittedPrompt)) {
            window.prompt.setText("");
        }
        if (window.submittedPrompt != null) {
            window.composerInput.resetPromptHistory();
        }
        if (window.submittedPrompt != null || window.composerInput.submittedAttachments) {
            window.pendingAttachments.clear();
            window.attachmentPreviews.clear();
            window.composerInput.refreshAttachmentStrip();
        }
        window.submittedPrompt = null;
        window.composerInput.submittedAttachments = false;
        refreshTaskStatus();
        setConversationControls(true, true);
    }

    void showPromptComplete(final String stopReason) {
        if (!window.acceptingEvents.get()) return;
        final long elapsedMillis = window.taskState.equals(WORKING_STATE) ? elapsedTaskMillis() : -1L;
        window.prompting = false;
        finishTask("complete", "");
        window.transcriptRenderer.stampLatestAgentTimestamp(elapsedMillis);
        final boolean resume =
                switch (window.stopIntent) {
                    case NONE -> NORMAL_TURN_END.equals(stopReason);
                    case STOP -> false;
                    case REPLACE -> CANCELLED_TURN.equals(stopReason) || NORMAL_TURN_END.equals(stopReason);
                };
        window.stopIntent = StopIntent.NONE;
        if (window.connected && resume && !window.followUps.isEmpty()) {
            window.dispatchingFollowUp = true;
            setConversationControls(true, true);
            window.onPrompt.accept(window.followUps.getFirst());
            return;
        }
        setConversationControls(window.connected, false);
        window.prompt.requestFocusInWindow();
        window.taskbarAttention.request(window.agentFrame);
    }

    void showFailure(final String localizationKey) {
        if (!window.acceptingEvents.get()) return;
        final boolean wasWorking = window.taskState.equals(WORKING_STATE);
        window.connected = false;
        window.connecting = false;
        window.durableSessionsAvailable = false;
        window.prompting = false;
        window.configUpdating = false;
        window.authMethods = List.of();
        window.authenticate.setVisible(false);
        final long elapsed = elapsedTaskSeconds();
        final String text = window.localization.text(localizationKey);
        window.currentStatusTone = StatusTone.ERROR;
        setStatusText(text, AcpWindowThemeSupport.statusColor(StatusTone.ERROR));
        if (recordLifecycleMessage(window.lastLifecycleMessage, text)) {
            window.lastLifecycleMessage = text;
            if ("status.disconnected".equals(localizationKey)) {
                window.transcriptRenderer.appendSystem(text);
            } else {
                window.transcriptRenderer.appendError(text);
            }
        }
        if (wasWorking) {
            window.taskElapsedSeconds = elapsed;
            finishTask("failed", "");
        }
        updateConnectionButtons("button.connect", true);
        window.agentLogout.setEnabled(false);
        setConversationControls(false, false);
    }

    void showSessionFailure(final String localizationKey) {
        if (!window.acceptingEvents.get()) return;
        showSessionFailure(localizationKey, "");
    }

    void showSessionFailure(final String localizationKey, final String details) {
        if (!window.acceptingEvents.get()) return;
        window.prompting = false;
        final String summary = window.localization.text(localizationKey);
        final String errorText = details == null || details.isBlank() ? summary : summary + "\n" + details;
        window.transcriptRenderer.appendError(errorText);
        if (!window.taskState.equals(WORKING_STATE)) window.taskElapsedSeconds = 0;
        finishTask("failed", "");
        setConnectionButtonsEnabled(true);
        setConversationControls(window.connected, false);
    }

    void showDisconnected() {
        if (!window.acceptingEvents.get()) return;
        window.connected = false;
        window.connecting = false;
        window.prompting = false;
        window.configUpdating = false;
        showLifecycleStatus("status.disconnected", StatusTone.WORKING);
        updateConnectionButtons("button.connect", true);
        window.agentLogout.setEnabled(false);
        setConversationControls(false, false);
    }

    void showSettingsSaved() {
        if (!window.acceptingEvents.get()) return;
        final String savedText = window.localization.text("status.settings-saved");
        window.settingsStatus.setText(savedText);
        window.settingsStatus.setToolTipText(savedText);
    }

    void showPlan(final List<AcpPlanTracker.Item> items) {
        if (!window.acceptingEvents.get()) return;
        if (window.planTracker.applyPlanEntries(Objects.requireNonNullElse(items, List.of()))) {
            window.composerOptionsPresenter.refreshTodoPill();
        }
    }

    void recordUsageTokens(final long outputTokens) {
        if (!window.acceptingEvents.get() || outputTokens <= 0L) return;
        window.turnMeter.recordUsageOutputTokens(outputTokens);
        refreshTaskStatus();
    }

    void onPermissionWaitChanged(final boolean waiting) {
        if (!window.acceptingEvents.get()) return;
        if (waiting) window.turnMeter.beginUserWait();
        else window.turnMeter.endUserWait();
        refreshTaskStatus();
    }

    void showPermissionMode(final AcpChatController.PermissionMode mode) {
        if (!window.acceptingEvents.get() || mode == null) return;
        window.permissionMode = mode;
        window.composerOptionsPresenter.updatePermissionModeSelector();
        window.composerOptionsPresenter.rebuildComposerOptions(window.currentConfigOptions);
    }

    void showTargetSdk(final AcpTargetSdk sdk) {
        showTargetSdk(sdk, window.targetSdkChoices);
    }

    void showTargetSdk(final AcpTargetSdk sdk, final List<AcpTargetSdk> availableChoices) {
        if (!window.acceptingEvents.get() || sdk == null) return;
        final List<AcpTargetSdk> nextChoices = availableChoices == null || availableChoices.isEmpty()
                ? List.of(AcpTargetSdk.values())
                : List.copyOf(availableChoices);
        if (sdk == window.targetSdk && Objects.equals(nextChoices, window.targetSdkChoices)) {
            return;
        }
        window.targetSdk = sdk;
        window.targetSdkChoices = nextChoices;
        window.composerOptionsPresenter.updateTargetSdkSelector();
        window.composerOptionsPresenter.rebuildComposerOptions(window.currentConfigOptions);
    }

    void performDeleteSession(final String sessionId) {
        if (!window.acceptingEvents.get() || window.prompting || sessionId == null || sessionId.isBlank()) return;
        window.onDeleteSession.accept(sessionId);
    }

    void requestDeleteSessionFromSwipe(final AcpSessionItem item) {
        confirmDeleteSession(item, true);
    }

    void requestDeleteSession(final String sessionId) {
        if (!window.acceptingEvents.get() || window.prompting || sessionId == null || sessionId.isBlank()) return;
        final AcpSessionItem item = findSessionItem(sessionId);
        if (item == null) return;
        confirmDeleteSession(item, false);
    }

    private void confirmDeleteSession(final AcpSessionItem item, final boolean fromSwipe) {
        if (!window.acceptingEvents.get() || window.prompting || item == null) return;
        final boolean confirmed = deleteSessionConfirmer.test(item);
        if (!window.acceptingEvents.get()) return;
        if (confirmed && !window.prompting) {
            window.sessionList.animateDeleteSession(item.sessionId());
        } else if (fromSwipe) {
            window.sessionList.animateSwipeSnapBack();
        }
    }

    private AcpSessionItem findSessionItem(final String sessionId) {
        final AcpSessionItem cached = window.sessionDisplay.get(sessionId);
        if (cached != null) return cached;
        for (AcpSessionItem item : window.allSessions) {
            if (sessionId.equals(item.sessionId())) return item;
        }
        return new AcpSessionItem(sessionId, sessionId, "");
    }

    private boolean showDeleteSessionConfirmDialog(final AcpSessionItem item) {
        if (!window.acceptingEvents.get() || item == null || window.prompting) return false;
        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final JDialog dialog = createDeleteSessionDialog(window.agentFrame, item, () -> confirmed.set(true));
        window.dialogs.trackActiveDialog(dialog);
        try {
            dialog.setVisible(true);
            return confirmed.get();
        } finally {
            window.dialogs.untrackActiveDialog(dialog);
            dialog.dispose();
        }
    }

    JDialog createDeleteSessionDialog(final Window owner, final AcpSessionItem item, final Runnable onConfirm) {
        return AcpSessionActions.createDeleteSessionDialog(
                owner, window.localization, item, AcpWindowThemeSupport::applyThemeTree, onConfirm);
    }

    private boolean showExportOverwriteConfirmDialog(final Path target) {
        if (!window.acceptingEvents.get() || target == null) return false;
        final String fileName = target.getFileName() == null
                ? target.toString()
                : target.getFileName().toString();
        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final JDialog dialog = createExportOverwriteDialog(window.agentFrame, fileName, () -> confirmed.set(true));
        window.dialogs.trackActiveDialog(dialog);
        try {
            dialog.setVisible(true);
            return confirmed.get();
        } finally {
            window.dialogs.untrackActiveDialog(dialog);
            dialog.dispose();
        }
    }

    JDialog createExportOverwriteDialog(final Window owner, final String fileName, final Runnable onConfirm) {
        return AcpSessionActions.createExportOverwriteDialog(
                owner, window.localization, fileName, AcpWindowThemeSupport::applyThemeTree, onConfirm);
    }

    void showSessionContextMenu(final java.awt.event.MouseEvent event, final AcpSessionItem item) {
        if (!window.acceptingEvents.get() || item == null) return;
        final JPopupMenu menu = buildSessionContextMenu(item);
        menu.show(event.getComponent(), event.getX(), event.getY());
    }

    JPopupMenu buildSessionContextMenu(final AcpSessionItem item) {
        return AcpSessionActions.buildContextMenu(
                window.localization,
                item,
                window.sessionList.isEnabled() && !window.prompting,
                window.prompting,
                this::showRenameSessionDialog,
                (sessionId, pinned) -> {
                    if (window.acceptingEvents.get() && !window.prompting)
                        window.onPinSession.accept(sessionId, pinned);
                },
                this::copySessionMarkdown,
                this::exportSessionMarkdownFile,
                ignored -> confirmDeleteSession(item, false));
    }

    void showExportPopup() {
        if (!window.acceptingEvents.get() || !window.exportSession.isEnabled()) return;
        final String targetId = window.activeSessionId;
        if (targetId == null || targetId.isBlank()) return;
        AcpSessionActions.showExportPopup(
                window.exportSession,
                window.localization,
                targetId,
                this::copySessionMarkdown,
                this::exportSessionMarkdownFile);
    }

    void showRenameSessionDialog(final AcpSessionItem item) {
        if (!window.acceptingEvents.get() || item == null || window.prompting) return;
        final JDialog dialog = createRenameSessionDialog(window.agentFrame, item, title -> {
            if (window.acceptingEvents.get() && !window.prompting) {
                window.onRenameSession.accept(item.sessionId(), title);
            }
        });
        window.dialogs.trackActiveDialog(dialog);
        try {
            dialog.setVisible(true);
        } finally {
            window.dialogs.untrackActiveDialog(dialog);
            dialog.dispose();
        }
    }

    JDialog createRenameSessionDialog(final Window owner, final AcpSessionItem item, final Consumer<String> onConfirm) {
        return AcpSessionActions.createRenameDialog(
                owner, window.localization, item, AcpWindowThemeSupport::applyThemeTree, onConfirm);
    }

    void copySessionMarkdown(final String sessionId) {
        if (!window.acceptingEvents.get() || window.prompting) return;
        AcpSessionActions.copyMarkdown(
                sessionId,
                window.acceptingEvents::get,
                window.localization,
                window.onExportSession,
                this::showSessionActionStatus);
    }

    void exportSessionMarkdownFile(final String sessionId) {
        if (!window.acceptingEvents.get() || window.prompting) return;
        AcpSessionActions.exportMarkdownFile(
                window.agentFrame,
                sessionId,
                window.acceptingEvents::get,
                window.localization,
                window.onExportSession,
                this::showExportOverwriteConfirmDialog,
                this::showSessionActionStatus);
    }

    void showSessionActionStatus(final String message) {
        window.agentStatus.setText(message);
        window.agentStatus.setToolTipText(message);
    }

    void updateExportButtonEnabled() {
        window.exportSession.setEnabled(!window.prompting
                && window.activeSessionId != null
                && !window.activeSessionId.isBlank()
                && hasExportableTranscript());
    }

    private boolean hasExportableTranscript() {
        for (AcpTranscriptRenderer.TranscriptEntry entry : window.transcriptEntries) {
            if (entry.sender == Sender.USER || entry.sender == Sender.AGENT || entry.sender == Sender.TOOL) {
                return true;
            }
        }
        return false;
    }

    void selectAgentItem(final String agentId) {
        window.applyingAgents = true;
        try {
            for (int index = 0; index < window.agentSelector.getItemCount(); index++) {
                if (window.agentSelector.getItemAt(index).id().equals(agentId)) {
                    window.agentSelector.setSelectedIndex(index);
                    return;
                }
            }
            window.agentSelector.setSelectedIndex(0);
        } finally {
            window.applyingAgents = false;
        }
    }

    /** Resolves the display name shared by the agent menu, the combo rows, and the composer button. */
    String agentName(final AgentItem item) {
        if (AgentCatalog.CUSTOM_AGENT_ID.equals(item.id())) {
            return window.localization.text("agent.custom");
        }
        final AgentProfile profile = AgentCatalog.profile(item.id()).orElse(null);
        return profile == null
                ? item.id()
                : profile.displayName().replace(" (ACP)", "").replace(" (agy-acp)", "");
    }

    /** Reports an executable on PATH; the detection glyph is painted instead of typed into the name. */
    boolean isDetectedAgent(final AgentItem item) {
        return !window.detectedPaths.getOrDefault(item.id(), "").isBlank();
    }

    void updateAgentDetail() {
        final String selected = window.agentId();
        window.composerAgent.setIcon(AcpAgentIcons.icon(selected));
        window.composerAgent.setText(agentName((AgentItem) window.agentSelector.getSelectedItem()));
        window.composerAgent.setToolTipText(window.localization.text("label.agent"));
        window.composerAgent
                .getAccessibleContext()
                .setAccessibleName(window.localization.text("label.agent") + ": " + window.composerAgent.getText());
        final AcpThemeControls.ThemedPopupMenu agentMenu =
                new AcpThemeControls.ThemedPopupMenu(window.localization.text("composer.filter-options"));
        for (int index = 0; index < window.agentSelector.getItemCount(); index++) {
            final AgentItem item = window.agentSelector.getItemAt(index);
            if (window.detectedPaths.getOrDefault(item.id(), "").isBlank()) continue;
            // Every entry here is detected, and the menu paints its own selection check.
            agentMenu.addChoice(agentName(item), item.id().equals(selected), AcpAgentIcons.icon(item.id()), () -> {
                if (window.prompting
                        || window.applyingOptions
                        || window.configUpdating
                        || ((window.connected || window.connecting) && item.id().equals(window.agentId()))) return;
                window.agentSelector.setSelectedItem(item);
                if (AgentCatalog.CUSTOM_AGENT_ID.equals(item.id())
                        && window.customCommand().isBlank()) window.layout.showAgentManager();
                else window.onConnect.run();
            });
        }
        agentMenu.addFooterAction(
                "turboism-acp.manage-agents",
                window.localization.text("button.manage-agents"),
                window.layout::showAgentManager);
        AcpThemeControls.attachPopup(window.composerAgent, agentMenu.finish());
        window.composerOptionsPresenter.refreshDeepSeekModelsAsync();
        final boolean custom = AgentCatalog.CUSTOM_AGENT_ID.equals(selected);
        window.customCommand.setEnabled(custom);
        final AgentProfile profile = AgentCatalog.profile(selected).orElse(null);
        if (custom) {
            window.agentDetection.setText(window.localization.text("status.agent-custom"));
            window.agentHint.setText(window.localization.text("label.custom-command-detail"));
            window.agentLogin.setEnabled(false);
            return;
        }
        if (profile == null) {
            window.agentDetection.setText(window.localization.text("status.agent-unknown"));
            window.agentHint.setText("");
            window.agentLogin.setEnabled(false);
            return;
        }
        final String detected = window.detectedPaths.get(profile.id());
        if (detected == null) {
            window.agentDetection.setText(window.localization.text("status.agent-undetected"));
        } else if (detected.isEmpty()) {
            final AgentAvailability.Detection result = window.detectionResults.get(profile.id());
            if (result != null && result.executable() != null) {
                final String key = "native-mode-not-advertised".equals(result.reason())
                        ? "status.agent-unsupported"
                        : "status.agent-probe-failed";
                window.agentDetection.setText(
                        window.localization.format(key, result.executable().toString(), result.version()));
            } else {
                window.agentDetection.setText(window.localization.format(
                        "status.agent-not-found", profile.executableCandidates().get(0)));
            }
        } else {
            final AgentAvailability.Detection result = window.detectionResults.get(profile.id());
            final String version = result == null ? "" : result.version();
            window.agentDetection.setText(
                    version.isBlank()
                            ? window.localization.format("status.agent-found", detected)
                            : window.localization.format("status.agent-found-version", detected, version));
        }
        window.agentHint.setText(
                profile.installHint().isEmpty()
                        ? profile.homepage()
                        : window.localization.format("label.agent-install-hint", profile.installHint()));
        final boolean canTerminalLogin = detected != null && !detected.isBlank()
                ? !profile.loginArgumentsFor(java.nio.file.Path.of(detected)).isEmpty()
                : !profile.loginArguments().isEmpty();
        window.agentLogin.setEnabled(canTerminalLogin);
    }

    void triggerConnect() {
        if (AgentCatalog.CUSTOM_AGENT_ID.equals(window.agentId())
                && window.customCommand().isBlank()) {
            window.layout.showAgentManager();
            return;
        }
        window.onConnect.run();
    }

    void updateConnectionButtons(final String textKey, final boolean enabled) {
        window.quickConnecting.setVisible(window.connecting);
        window.settingsConnecting.setVisible(window.connecting);
        window.connect.setVisible(!window.connecting);
        window.quickConnect.setVisible(!window.connecting);
        final String label = window.localization.text(textKey);
        window.connect.setText(label);
        window.connect.setEnabled(enabled);
        window.quickConnect.setText(label);
        window.quickConnect.setEnabled(enabled);
    }

    void setConnectionButtonsEnabled(final boolean enabled) {
        window.connect.setEnabled(enabled);
        window.quickConnect.setEnabled(enabled);
    }

    void restoreFollowUps() {
        window.stopIntent = StopIntent.NONE;
        window.dispatchingFollowUp = false;
        if (window.followUps.isEmpty()) return;
        final String draft = window.prompt.getText();
        if (!draft.isEmpty()) window.followUps.addLast(draft);
        window.prompt.setText(String.join(DRAFT_SEPARATOR, window.followUps));
        window.followUps.clear();
    }

    void setConversationControls(final boolean connectionReady, final boolean busy) {
        if (!connectionReady) window.slashCommands.hide();
        if (!busy) restoreFollowUps();
        updateSendEnabled();
        window.attach.setEnabled(!busy && window.attachmentLoads == 0);
        window.composerAgent.setEnabled(!busy);
        window.composerPermissionMode.setEnabled(true);
        window.newSession.setEnabled(connectionReady && !busy && !creatingSession);
        window.reloadSession.setEnabled(connectionReady && !busy && window.durableSessionsAvailable);
        updateExportButtonEnabled();
        window.sessionList.setEnabled(!window.connecting
                && !busy
                && (window.localHistory || connectionReady && window.durableSessionsAvailable));
        window.composerOptionButtons
                .values()
                .forEach(button -> button.setEnabled(connectionReady && !window.configUpdating));
    }

    void updateSendEnabled() {
        final boolean ready = window.connected && !window.dispatchingFollowUp && window.stopIntent == StopIntent.NONE;
        final boolean hasText = !window.prompt.getText().isBlank();
        final boolean offerFollowUp = ready
                && window.prompting
                && hasText
                && window.attachmentLoads == 0
                && window.pendingAttachments.isEmpty();
        window.waitToSend.setVisible(offerFollowUp);
        window.sendNow.setVisible(offerFollowUp);
        window.cancel.setEnabled(ready && window.prompting);
        window.send.setEnabled(ready
                && !window.prompting
                && window.attachmentLoads == 0
                && (hasText || !window.pendingAttachments.isEmpty()));
        window.submitSlot.setStopMode(window.dispatchingFollowUp || window.prompting);
    }

    /**
     * Updates the compact connection state and mirrors each state transition into the transcript.
     * Repeating the same callback is ignored so reconnect races cannot flood the conversation.
     */
    void showLifecycleStatus(final String localizationKey, final StatusTone tone) {
        final String text = window.localization.text(localizationKey);
        window.currentStatusTone = tone;
        setStatusText(text, AcpWindowThemeSupport.statusColor(tone));
        if (recordLifecycleMessage(window.lastLifecycleMessage, text)) {
            window.lastLifecycleMessage = text;
            window.transcriptRenderer.appendSystem(text);
        }
    }

    static boolean recordLifecycleMessage(final String previous, final String next) {
        return next != null && !next.isEmpty() && !next.equals(previous);
    }

    void setStatusText(final String text, final Color color) {
        window.taskState = "";
        window.connectionDot.setPulsing(false);
        window.connectionDot.setText("●");
        window.settingsConnectionDot.setPulsing(false);
        window.settingsConnectionDot.setText("●");
        window.agentStatus.setToolTipText(null);
        window.agentStatus.setText(text);
        window.settingsStatus.setToolTipText(text);
        window.settingsStatus.setText(text);
        window.connectionDot.setForeground(color);
        window.settingsConnectionDot.setForeground(color);
    }

    long elapsedTaskMillis() {
        return Math.max(0L, (window.taskClock.getAsLong() - window.taskStartedNanos) / NANOS_PER_MILLI);
    }

    long elapsedTaskSeconds() {
        return window.taskState.equals(WORKING_STATE)
                ? Math.max(0, (window.taskClock.getAsLong() - window.taskStartedNanos) / 1_000_000_000L)
                : window.taskElapsedSeconds;
    }

    void finishTask(final String state, final String error) {
        window.taskElapsedSeconds = elapsedTaskSeconds();
        window.turnMeter.finishTurn();
        window.taskState = state;
        window.taskError = error.replaceAll("[\\r\\n\\t]+", " ").strip();
        refreshTaskStatus();
    }

    void refreshTaskStatus() {
        if (!window.acceptingEvents.get()) return;
        window.composerOptionsPresenter.refreshTpsPill();
        if (window.taskState.isEmpty()) return;
        final long seconds = elapsedTaskSeconds();
        final String duration = seconds >= 60 ? seconds / 60 + "m" + seconds % 60 + "s" : seconds + "s";
        final boolean working = window.taskState.equals(WORKING_STATE);
        final String statusKey = TASK_PREFIX + window.taskState;
        final String text = working && window.stopIntent == StopIntent.REPLACE
                ? window.localization.text(INTERRUPTING_STATUS)
                : working && !window.followUps.isEmpty()
                        ? window.localization.format(QUEUED_STATUS, duration, window.followUps.size())
                        : window.localization
                                .format(statusKey, duration, window.taskError)
                                .strip();
        window.agentStatus.setText(text);
        window.agentStatus.setToolTipText(text);
        window.settingsStatus.setText(text);
        window.settingsStatus.setToolTipText(text);
        final Color dotColor = window.taskState.equals("failed") ? AcpChatTheme.error() : AcpChatTheme.success();
        window.connectionDot.setForeground(dotColor);
        window.connectionDot.setPulsing(working);
        window.settingsConnectionDot.setForeground(dotColor);
        window.settingsConnectionDot.setPulsing(working);
        window.connectionDot.setText("●");
        window.settingsConnectionDot.setText("●");
    }
}
