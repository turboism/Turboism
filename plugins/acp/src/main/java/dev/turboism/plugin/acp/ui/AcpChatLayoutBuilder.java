package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.plugin.acp.ui.render.AcpFonts;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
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
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.text.DefaultEditorKit;

final class AcpChatLayoutBuilder {
    private static final String TOOL_CARDS_LABEL = "settings.tool-cards";

    final AcpChatWindow window;

    AcpChatLayoutBuilder(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    void finishWindowSetup() {
        window.projectAccess.setToolTipText(window.localization.text(ACCESS_HINT));
        window.projectAccess.setName("turboism-acp.project-access");
        configureFrames();
        bindComponentEvents();
        window.sessionPresenter.showFailure("status.disconnected");
        window.composerOptionsPresenter.rebuildComposerOptions(List.of());
        window.themeSupport.refreshTheme();
        UIManager.addPropertyChangeListener(window.uiDefaultsListener);
        window.themeReady = true;
    }

    void bindActions(
            final Runnable connectAction,
            final java.util.function.Consumer<String> promptAction,
            final Runnable cancelAction,
            final java.util.function.BiConsumer<String, String> configAction,
            final Runnable newSessionAction,
            final java.util.function.Consumer<String> selectSessionAction,
            final Runnable refreshSessionsAction,
            final Runnable detectAgentsAction,
            final java.util.function.Consumer<String> authenticateAction,
            final Runnable agentLoginAction,
            final Runnable agentLogoutAction,
            final Runnable saveSettingsAction) {
        window.onConnect = Objects.requireNonNull(connectAction, "connectAction");
        window.onPrompt = Objects.requireNonNull(promptAction, "promptAction");
        window.onCancel = Objects.requireNonNull(cancelAction, "cancelAction");
        window.onConfig = Objects.requireNonNull(configAction, "configAction");
        window.onNewSession = Objects.requireNonNull(newSessionAction, "newSessionAction");
        window.onSelectSession = Objects.requireNonNull(selectSessionAction, "selectSessionAction");
        Objects.requireNonNull(refreshSessionsAction, "refreshSessionsAction");
        window.onDetectAgents = Objects.requireNonNull(detectAgentsAction, "detectAgentsAction");
        window.onAuthenticate = Objects.requireNonNull(authenticateAction, "authenticateAction");
        window.onAgentLogin = Objects.requireNonNull(agentLoginAction, "agentLoginAction");
        window.onAgentLogout = Objects.requireNonNull(agentLogoutAction, "agentLogoutAction");
        window.onSaveSettings = Objects.requireNonNull(saveSettingsAction, "saveSettingsAction");
    }

    static final class PaperPanel extends JPanel {
        PaperPanel(final BorderLayout layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        public boolean isOptimizedDrawingEnabled() {
            return false;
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

    void configureComponents(
            final String selectedAgentId,
            final String savedCustomCommand,
            final String savedInitialPrompt,
            final String savedProxyAddress) {
        window.agentSelector.setName("turboism-acp.agent-selector");
        window.customCommand.setName("turboism-acp.custom-command");
        window.proxyAddress.setName("turboism-acp.proxy-address");
        window.connect.setName("turboism-acp.connect");
        window.quickConnect.setName("turboism-acp.quick-connect");
        window.detectAgents.setName("turboism-acp.detect-agents");
        window.agentLogin.setName("turboism-acp.agent-login");
        window.agentLogout.setName("turboism-acp.agent-logout");
        window.agentDetection.setName("turboism-acp.agent-detection");
        window.agentHint.setName("turboism-acp.agent-hint");
        window.authenticate.setName("turboism-acp.authenticate");
        window.initialPrompt.setName("turboism-acp.initial-prompt");
        window.settingsGuide.setName(NAME_SETTINGS_GUIDE);
        window.saveSettings.setName("turboism-acp.save-settings");
        window.settingsStatus.setName("turboism-acp.settings-status");
        window.sessionList.setName("turboism-acp.sessions");
        AcpSessionActions.configureSearchField(window.sessionSearch, window.localization);
        window.newSession.setName("turboism-acp.new-session");
        window.openGuide.setName(NAME_OPEN_GUIDE);
        window.openSettings.setName("turboism-acp.open-settings");
        window.transcript.setName("turboism-acp.transcript");
        window.prompt.setName("turboism-acp.prompt");
        window.send.setName("turboism-acp.send");
        window.cancel.setName("turboism-acp.cancel");
        window.agentStatus.setName("turboism-acp.status");
        window.attach.setName("turboism-acp.attach");
        window.attach.setIcon(AcpIcons.icon(AcpIcons.Kind.ATTACH));
        configureCompactButton(window.attach);
        window.attach.setToolTipText(window.localization.text("button.attach"));
        window.attach.getAccessibleContext().setAccessibleName(window.localization.text("button.attach"));
        window.attachmentStrip.setOpaque(false);
        window.attachmentStrip.setVisible(false);
        window.attachmentStrip.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(final java.awt.event.ComponentEvent event) {
                window.attachmentStrip.revalidate();
            }
        });

        for (AgentProfile profile : AgentCatalog.profiles()) {
            window.agentSelector.addItem(new AgentItem(profile.id(), null));
        }
        window.agentSelector.addItem(CUSTOM_ITEM);
        window.agentSelector.setRenderer(new DefaultListCellRenderer() {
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
                    setText(window.sessionPresenter.agentName(item));
                    setIcon(AcpAgentIcons.icon(item.id()));
                    // The closed combo shows the status label instead, so only list rows carry the mark.
                    detected = index >= 0 && window.sessionPresenter.isDetectedAgent(item);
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
        window.sessionPresenter.selectAgentItem(Objects.requireNonNullElse(selectedAgentId, ""));

        window.connect.setText(window.localization.text("button.connect"));
        window.quickConnect.setText(window.localization.text("button.connect"));
        for (final JLabel status : List.of(window.quickConnecting, window.settingsConnecting)) {
            status.setText(window.localization.text("button.connecting"));
            AcpThemeControls.styleMutedLabel(status);
            status.setVisible(false);
        }
        window.detectAgents.setText(window.localization.text("button.detect-agents"));
        window.agentLogin.setText(window.localization.text("button.agent-login"));
        window.agentLogout.setText(window.localization.text("button.agent-logout"));
        window.authenticate.setText(window.localization.text("button.sign-in"));
        window.authenticate.setVisible(false);
        for (JButton button : List.of(window.send, window.cancel)) {
            button.setText("");
            button.setBorder(BorderFactory.createEmptyBorder());
            button.setContentAreaFilled(false);
            button.setPreferredSize(new Dimension(36, 36));
        }
        window.send.setIcon(AcpComposerPanel.submitIcon(false));
        configureCompactButton(window.waitToSend);
        configureCompactButton(window.sendNow);
        window.waitToSend.setText(window.localization.text(WAIT_LABEL));
        window.sendNow.setText(window.localization.text(IMMEDIATE_LABEL));
        window.sendNow.setToolTipText(window.localization.text(IMMEDIATE_HINT));
        window.waitToSend.setVisible(false);
        window.sendNow.setVisible(false);
        window.cancel.setIcon(AcpComposerPanel.submitIcon(true));
        window.send.setToolTipText(window.localization.text("button.send"));
        window.cancel.setToolTipText(window.localization.text("button.stop"));
        window.send.getAccessibleContext().setAccessibleName(window.localization.text("button.send"));
        window.cancel.getAccessibleContext().setAccessibleName(window.localization.text("button.stop"));
        window.composerAgent.setName("turboism-acp.composer-agent");
        window.composerAgent.putClientProperty(AcpComposerPanel.CARET_PROPERTY, Boolean.TRUE);
        configureCompactButton(window.composerAgent);
        window.composerPermissionMode.setName("turboism-acp.composer-permission-mode");
        window.composerPermissionMode.putClientProperty(AcpComposerPanel.CARET_PROPERTY, Boolean.TRUE);
        configureCompactButton(window.composerPermissionMode);
        window.composerTargetSdk.setName("turboism-acp.composer-target-sdk");
        window.composerTargetSdk.putClientProperty(AcpComposerPanel.CARET_PROPERTY, Boolean.TRUE);
        configureCompactButton(window.composerTargetSdk);
        window.todoPill.setName("turboism-acp.todo-pill");
        window.todoPill.setIcon(AcpIcons.compactIcon(AcpIcons.Kind.PLAN));
        configureCompactButton(window.todoPill);
        window.todoPill.setVisible(false);
        window.tpsPill.setName("turboism-acp.tps-pill");
        window.tpsPill.setIcon(AcpIcons.compactIcon(AcpIcons.Kind.FAST));
        configureCompactButton(window.tpsPill);
        window.tpsPill.setVisible(false);
        window.composerTrack.setOpaque(false);
        window.composerTrack.setVisible(false);
        window.composerTrack.add(window.todoPill);
        window.composerTrack.add(window.tpsPill);
        window.composerOptions.setOpaque(false);
        window.composerOptions.setMinimumSize(new Dimension(0, 32));
        window.composerOptions.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(final java.awt.event.ComponentEvent event) {
                window.composerOptions.revalidate();
            }
        });
        window.newSession.setText("");
        window.newSession.setIcon(AcpIcons.toolbarIcon(AcpIcons.Kind.ATTACH));
        window.newSession.setToolTipText(window.localization.text("button.new-session"));
        window.newSession.getAccessibleContext().setAccessibleName(window.localization.text("button.new-session"));
        window.newSession.setPreferredSize(new Dimension(AcpTitleBar.CONTROL, AcpTitleBar.CONTROL));
        window.exportSession.setName("turboism-acp.export-session");
        window.exportSession.setToolTipText(window.localization.text(EXPORT_LABEL));
        window.exportSession.getAccessibleContext().setAccessibleName(window.localization.text(EXPORT_LABEL));
        window.exportSession.setIcon(AcpIcons.export());
        window.exportSession.setEnabled(false);
        window.reloadSession.setName("turboism-acp.reload-session");
        window.reloadSession.setToolTipText(window.localization.text(RELOAD_LABEL));
        window.reloadSession.getAccessibleContext().setAccessibleName(window.localization.text(RELOAD_LABEL));
        window.reloadSession.setIcon(AcpIcons.reload());
        window.reloadSession.setEnabled(false);
        window.openGuide.setText(window.localization.text(BUTTON_GUIDE_KEY));
        window.openGuide.setForeground(AcpChatTheme.muted());
        window.openGuide.setToolTipText(window.localization.text(GUIDE_WINDOW_TITLE_KEY));
        window.openGuide.getAccessibleContext().setAccessibleName(window.localization.text(GUIDE_WINDOW_TITLE_KEY));
        window.openSettings.setText("");
        window.openSettings.setIcon(AcpIcons.icon(AcpIcons.Kind.SETTINGS));
        window.openSettings.setForeground(AcpChatTheme.muted());
        window.openSettings.setToolTipText(window.localization.text("button.settings"));
        window.openSettings.getAccessibleContext().setAccessibleName(window.localization.text("button.settings"));
        window.settingsGuide.setText(window.localization.text(BUTTON_GUIDE_KEY));
        window.settingsGuide.setToolTipText(window.localization.text(GUIDE_WINDOW_TITLE_KEY));
        window.settingsGuide.getAccessibleContext().setAccessibleName(window.localization.text(GUIDE_WINDOW_TITLE_KEY));
        window.saveSettings.setText(window.localization.text("button.save-settings"));
        AcpThemeControls.styleButton(window.connect, AcpThemeControls.ButtonVariant.PRIMARY);
        for (JButton secondary : List.of(
                window.settingsGuide,
                window.saveSettings,
                window.detectAgents,
                window.agentLogin,
                window.agentLogout,
                window.authenticate)) {
            AcpThemeControls.styleButton(secondary, AcpThemeControls.ButtonVariant.SECONDARY);
        }
        for (JButton ghost : List.of(
                window.newSession,
                window.exportSession,
                window.reloadSession,
                window.quickConnect,
                window.openGuide,
                window.openSettings)) {
            AcpThemeControls.styleButton(ghost, AcpThemeControls.ButtonVariant.GHOST);
        }
        AcpThemeControls.styleMutedLabel(window.agentDetection);
        AcpThemeControls.styleMutedLabel(window.agentHint);
        AcpThemeControls.styleMutedLabel(window.proxyHint);
        AcpThemeControls.styleMutedLabel(window.settingsStatus);
        AcpThemeControls.styleTextField(window.sessionSearch);
        AcpThemeControls.styleTextField(window.customCommand);
        AcpThemeControls.styleTextField(window.proxyAddress);
        AcpThemeControls.styleComboBox(window.agentSelector);
        window.customCommand.setText(Objects.requireNonNullElse(savedCustomCommand, ""));
        window.proxyAddress.setText(Objects.requireNonNullElse(savedProxyAddress, ""));
        window.proxyAddress.putClientProperty("JTextField.placeholderText", "http://127.0.0.1:7897");
        window.proxyHint.setText(window.localization.text("label.proxy-detail"));
        window.initialPrompt.setText(savedInitialPrompt);
        window.initialPrompt.putClientProperty(
                AcpComposerPanel.PLACEHOLDER_PROPERTY, window.localization.text("settings.initial-prompt-placeholder"));
        window.send.setEnabled(false);
        window.cancel.setEnabled(false);
        window.newSession.setEnabled(false);
        window.sessionList.setEnabled(false);
        window.sessionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        window.sessionList.setCellRenderer(
                new AcpChatWindow.SessionRenderer(window.localization.text("session.pinned-badge")));
        window.sessionList.setFixedCellHeight(SESSION_CELL_HEIGHT);
        window.sessionList.setFixedCellWidth(0);
        window.sessionList.setBorder(BorderFactory.createEmptyBorder(0, SESSION_PADDING, 0, SESSION_PADDING));
        window.agentLogout.setEnabled(false);
        window.transcript.setEditorKit(new AcpTranscriptEditorKit(window.activityRenderer::activitySpinnerPhase));
        window.transcript.setEditable(false);
        if (window.transcript.getCaret() instanceof javax.swing.text.DefaultCaret caret) {
            caret.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        final Font messageFont = UIManager.getFont("Label.font");
        window.transcript.setFont(
                AcpFonts.messageFont(messageFont, Math.max(MESSAGE_FONT_SIZE, messageFont.getSize2D())));
        window.transcript.setBackground(AcpWindowThemeSupport.color("TextArea.background", Color.WHITE));
        window.transcript.setForeground(AcpWindowThemeSupport.color("TextArea.foreground", Color.BLACK));
        window.transcript.setMargin(new Insets(16, 24, 52, 24));
        window.prompt.setFont(window.transcript.getFont());
        window.prompt.putClientProperty(AcpComposerPanel.PLACEHOLDER_PROPERTY, window.localization.text(PROMPT_HINT));
        window.prompt.setMargin(new Insets(10, 12, 10, 12));
        window.prompt.setRows(3);
        window.prompt.setEditable(true);
        window.prompt.setFocusable(true);
        window.prompt.setEnabled(true);
        window.prompt.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        window.agentStatus.setForeground(AcpWindowThemeSupport.secondaryForeground());
        window.prompt.setLineWrap(true);
        window.prompt.setWrapStyleWord(true);
        window.initialPrompt.setLineWrap(true);
        window.initialPrompt.setWrapStyleWord(true);
        window.sessionPresenter.updateAgentDetail();
        window.composerOptionsPresenter.updatePermissionModeSelector();
        final AtomicBoolean composing =
                AcpComposerInputController.configurePromptKeys(window.prompt, window.composerInput::submitOrComplete);
        window.slashCommands.bind(composing, window.localization, window.composerTrack);
        window.composerInput.bindPromptHistory(KeyEvent.VK_UP, DefaultEditorKit.upAction, composing);
        window.composerInput.bindPromptHistory(KeyEvent.VK_DOWN, DefaultEditorKit.downAction, composing);
        window.interactions.configureDisclosures();
        window.composerInput.configureAttachments();
    }

    void configureFrames() {
        window.agentFrame.setUndecorated(true);
        window.agentFrame.getRootPane().setWindowDecorationStyle(javax.swing.JRootPane.NONE);
        window.agentFrame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        window.agentFrame.setMinimumSize(new Dimension(900, 640));
        window.agentFrame.setPreferredSize(new Dimension(1040, 720));
        final JPanel content = agentContent();
        final AcpWindowShadow shell = AcpWindowShadow.install(window.agentFrame, content);
        window.agentFrame.setContentPane(shell);
        window.titleBar.install(window.agentFrame, content, shell, window.sessionHeaderPanel, window.sessionTitleLabel);
        window.agentFrame.pack();
        window.agentFrame.setLocationByPlatform(true);
        window.settingsFrame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        window.settingsFrame.setMinimumSize(new Dimension(SETTINGS_WINDOW_MIN_WIDTH, SETTINGS_WINDOW_MIN_HEIGHT));
        window.settingsFrame.setPreferredSize(new Dimension(SETTINGS_WINDOW_PREF_WIDTH, SETTINGS_WINDOW_PREF_HEIGHT));
        window.settingsFrame.setContentPane(settingsContent());
        window.settingsFrame.pack();
        window.settingsFrame.setLocationByPlatform(true);
    }

    void bindComponentEvents() {
        window.connect.addActionListener(ignored -> window.onConnect.run());
        window.quickConnect.addActionListener(ignored -> window.sessionPresenter.triggerConnect());
        window.settingsGuide.addActionListener(ignored -> window.dialogs.showGuide(window.settingsFrame));
        window.saveSettings.addActionListener(ignored -> window.onSaveSettings.run());
        window.detectAgents.addActionListener(ignored -> {
            window.detectAgents.setEnabled(false);
            final String detecting = window.localization.text("status.detecting");
            window.settingsStatus.setText(detecting);
            window.settingsStatus.setToolTipText(detecting);
            window.onDetectAgents.run();
            window.detectAgents.setEnabled(true);
        });
        window.agentLogin.addActionListener(ignored -> window.onAgentLogin.run());
        window.agentLogout.addActionListener(ignored -> window.onAgentLogout.run());
        window.authenticate.addActionListener(ignored -> window.dialogs.offerAuthMethods());
        window.agentSelector.addActionListener(ignored -> {
            if (window.applyingAgents) return;
            window.userSelectionDirty = true;
            window.sessionPresenter.updateAgentDetail();
        });
        window.composerAgent.addActionListener(ignored -> {
            final JPopupMenu menu = AcpThemeControls.attachedPopup(window.composerAgent);
            if (menu != null) AcpThemeControls.showPopup(window.composerAgent, menu);
        });
        window.composerPermissionMode.addActionListener(ignored -> {
            final JPopupMenu menu = AcpThemeControls.attachedPopup(window.composerPermissionMode);
            if (menu != null) AcpThemeControls.showPopup(window.composerPermissionMode, menu);
        });
        window.composerTargetSdk.addActionListener(ignored -> {
            if (window.targetSdkControlBound) window.onRefreshTargetSdk.run();
            final JPopupMenu menu = AcpThemeControls.attachedPopup(window.composerTargetSdk);
            if (menu != null) AcpThemeControls.showPopup(window.composerTargetSdk, menu);
        });
        window.agentFrame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowActivated(final java.awt.event.WindowEvent event) {
                if (window.acceptingEvents.get() && window.targetSdkControlBound) {
                    window.onRefreshTargetSdk.run();
                }
            }
        });
        window.todoPill.addActionListener(ignored ->
                AcpThemeControls.showPopup(window.todoPill, window.composerOptionsPresenter.buildTodoPopover()));
        window.tpsPill.addActionListener(ignored ->
                AcpThemeControls.showPopup(window.tpsPill, window.composerOptionsPresenter.buildTpsPopover()));
        window.prompt.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                window.sessionPresenter.updateSendEnabled();
                window.slashCommands.refresh();
            }

            @Override
            public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                window.sessionPresenter.updateSendEnabled();
                window.slashCommands.refresh();
            }

            @Override
            public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                window.sessionPresenter.updateSendEnabled();
            }
        });
        window.customCommand.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                window.userSelectionDirty = true;
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                window.userSelectionDirty = true;
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                window.userSelectionDirty = true;
            }
        });
        window.send.addActionListener(ignored -> window.composerInput.submitPrompt());
        window.waitToSend.addActionListener(ignored -> window.composerInput.submitPrompt(false));
        window.sendNow.addActionListener(ignored -> window.composerInput.submitPrompt(true));
        window.cancel.addActionListener(ignored -> {
            window.stopIntent = StopIntent.STOP;
            window.sessionPresenter.updateSendEnabled();
            window.onCancel.run();
        });
        window.newSession.addActionListener(ignored -> {
            window.showAgentWorkspace();
            window.sessionPresenter.showSessionCreating(true);
            window.onNewSession.run();
        });
        window.exportSession.addActionListener(ignored -> window.sessionPresenter.showExportPopup());
        AcpSessionActions.bindSidebarControls(
                window.sessionSearch,
                window.sessionList,
                window.sessionPresenter::applySessionFilter,
                () -> window.acceptingEvents.get() && window.sessionList.isEnabled() && !window.prompting,
                window.sessionPresenter::showRenameSessionDialog);
        window.openGuide.addActionListener(ignored -> window.dialogs.showGuide(window.agentFrame));
        window.openSettings.addActionListener(ignored -> window.showSettingsAndFront());
        window.sessionList.addListSelectionListener(ignored -> {
            if (ignored.getValueIsAdjusting() || window.applyingSessions) return;
            if (window.sessionList.consumeSuppressedSelection()) return;
            final SessionItem selected = window.sessionList.getSelectedValue();
            if (selected != null) {
                window.showAgentWorkspace();
                window.onSelectSession.accept(selected.sessionId());
            }
        });
        window.sessionList.configureDeleteInteractions(
                window.localization.text("session.delete-short"),
                () -> window.sessionList.isEnabled() && !window.prompting,
                window.sessionPresenter::requestDeleteSessionFromSwipe,
                window.sessionPresenter::performDeleteSession,
                window.sessionPresenter::showSessionContextMenu,
                previousIndex -> {
                    window.applyingSessions = true;
                    try {
                        if (previousIndex >= 0 && previousIndex < window.sessions.size()) {
                            window.sessionList.setSelectedIndex(previousIndex);
                        } else {
                            window.sessionList.clearSelection();
                        }
                    } finally {
                        window.applyingSessions = false;
                    }
                });
    }

    JPanel agentContent() {
        final JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (window.themeReady) SwingUtilities.invokeLater(window::refreshTheme);
            }
        };

        final JPanel sessionHeader = new JPanel(new BorderLayout(4, 0));
        sessionHeader.setPreferredSize(new Dimension(0, AcpTitleBar.HEIGHT));
        sessionHeader.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 6));
        final JLabel sessionTitle = new JLabel(window.localization.text("label.sessions"));
        sessionTitle.setFont(sessionTitle.getFont().deriveFont(Font.BOLD));
        final JPanel sessionActions =
                new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, (AcpTitleBar.HEIGHT - AcpTitleBar.CONTROL) / 2));
        sessionActions.add(window.newSession);
        sessionHeader.add(sessionTitle, BorderLayout.WEST);
        sessionHeader.add(sessionActions, BorderLayout.EAST);
        window.sessionHeaderPanel = sessionHeader;
        window.sessionTitleLabel = sessionTitle;
        final JPanel sessionPanel = AcpSessionActions.buildSidebarPanel(
                sessionHeader,
                window.sessionSearch,
                window.sessionList,
                window.sessionListCards,
                window.sessionListContainer,
                SESSION_CARD_LIST,
                SESSION_CARD_EMPTY,
                SESSION_PADDING,
                window.localization);

        window.conversation.setBorder(BorderFactory.createEmptyBorder(
                CONVERSATION_INSET, CONVERSATION_INSET, CONVERSATION_INSET, CONVERSATION_INSET));
        window.transcriptScroll.setName("turboism-acp.transcript-scroll");
        window.transcriptScroll.setBorder(BorderFactory.createEmptyBorder());
        AcpThemeControls.configureScrollPane(window.transcriptScroll, false);
        window.messageRail.install();
        window.transcriptScroll.addMouseWheelListener(event -> {
            window.messageRail.stopScrollAnimation();
            window.transcriptRenderer.cancelAutoScroll();
            if (event.getPreciseWheelRotation() < 0) window.readingHistory = true;
        });
        window.transcriptScroll.getVerticalScrollBar().addAdjustmentListener(event -> {
            final var bar = event.getAdjustable();
            if (event.getValueIsAdjusting()) {
                window.messageRail.stopScrollAnimation();
                window.transcriptRenderer.cancelAutoScroll();
                window.readingHistory = true;
            }
            if (bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum()) window.readingHistory = false;
        });
        final JPanel composerPanel = composer();
        window.conversation.setLayout(new java.awt.LayoutManager() {
            @Override
            public void addLayoutComponent(final String name, final Component comp) {}

            @Override
            public void removeLayoutComponent(final Component comp) {}

            @Override
            public Dimension preferredLayoutSize(final java.awt.Container parent) {
                final Insets insets = parent.getInsets();
                final Dimension transcriptPref = window.transcriptScroll.getPreferredSize();
                final Dimension composerPref = composerPanel.getPreferredSize();
                return new Dimension(
                        Math.max(transcriptPref.width, composerPref.width) + insets.left + insets.right,
                        transcriptPref.height + composerPref.height + insets.top + insets.bottom);
            }

            @Override
            public Dimension minimumLayoutSize(final java.awt.Container parent) {
                final Insets insets = parent.getInsets();
                final Dimension composerMin = composerPanel.getMinimumSize();
                return new Dimension(
                        composerMin.width + insets.left + insets.right,
                        composerMin.height + insets.top + insets.bottom);
            }

            @Override
            public void layoutContainer(final java.awt.Container parent) {
                final Insets insets = parent.getInsets();
                final int contentWidth = Math.max(0, parent.getWidth() - insets.left - insets.right);
                final int contentHeight = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
                final int composerHeight = Math.min(contentHeight, composerPanel.getPreferredSize().height);
                final int composerY = insets.top + contentHeight - composerHeight;
                composerPanel.setBounds(insets.left, composerY, contentWidth, composerHeight);
                composerPanel.doLayout();
                if (window.composerCard != null) window.composerCard.doLayout();
                final int overlap = window.composerCard == null ? 0 : window.composerCard.tabOverlapHeight();
                final int transcriptHeight =
                        Math.min(contentHeight, Math.max(0, contentHeight - composerHeight + overlap));
                window.transcriptScroll.setBounds(insets.left, insets.top, contentWidth, transcriptHeight);
            }
        });
        // Add composer before transcriptScroll so Swing paints the composer tab on top of the scrolling transcript.
        window.conversation.add(composerPanel);
        window.conversation.add(window.transcriptScroll);

        window.workspacePages.setOpaque(false);
        window.workspacePages.add(window.conversation, WORKSPACE_AGENT);
        final JPanel workspacePanel = new JPanel(new BorderLayout());
        workspacePanel.add(window.titleBar, BorderLayout.NORTH);
        workspacePanel.add(window.workspacePages, BorderLayout.CENTER);

        final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sessionPanel, workspacePanel);
        split.setName("turboism-acp.split");
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setDividerSize(1);
        split.setContinuousLayout(true);
        if (split.getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI ui) {
            ui.getDivider().setBorder(BorderFactory.createEmptyBorder());
            ui.getDivider().setBackground(AcpWindowThemeSupport.outlineColor());
        }
        split.setResizeWeight(0.2);
        split.setDividerLocation(SESSION_WIDTH);
        root.add(split, BorderLayout.CENTER);
        return root;
    }

    JPanel composer() {
        final JPanel prompt = promptPanel();
        final JPanel strip = statusStrip();
        final JPanel composer = new JPanel(new BorderLayout(0, 6)) {
            @Override
            public boolean contains(final int x, final int y) {
                if (prompt.getBounds().contains(x, y)) {
                    return prompt.contains(x - prompt.getX(), y - prompt.getY());
                }
                return strip.getBounds().contains(x, y);
            }
        };
        composer.setOpaque(false);
        composer.setBorder(BorderFactory.createEmptyBorder(0, 16, 12, 16));
        composer.add(prompt, BorderLayout.CENTER);
        composer.add(strip, BorderLayout.SOUTH);
        return composer;
    }

    JPanel statusStrip() {
        final JPanel strip = new JPanel(new BorderLayout(8, 0));
        strip.setOpaque(false);
        strip.setBorder(BorderFactory.createEmptyBorder(6, 0, 2, 0));
        final JPanel state = new JPanel(new BorderLayout(6, 0));
        state.setOpaque(false);
        window.connectionDot.setPreferredSize(
                new Dimension(STATUS_DOT_WIDTH, window.connectionDot.getPreferredSize().height));
        window.connectionDot.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        state.add(window.connectionDot, BorderLayout.WEST);
        state.add(window.agentStatus, BorderLayout.CENTER);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.setOpaque(false);
        actions.add(window.authenticate);
        actions.add(window.quickConnect);
        actions.add(window.quickConnecting);
        actions.add(window.openGuide);
        strip.add(state, BorderLayout.CENTER);
        strip.add(actions, BorderLayout.EAST);
        return strip;
    }

    JPanel settingsContent() {
        final JPanel root = new JPanel(new BorderLayout(0, SETTINGS_SECTION_GAP)) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (window.themeReady) SwingUtilities.invokeLater(window::refreshTheme);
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
        window.toolCards.setText(window.localization.text(TOOL_CARDS_LABEL));
        window.toolCards.setOpaque(false);
        body.add(window.toolCards, gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, SETTINGS_HEADER_GAP, 0);
        body.add(sectionHeading("settings.initial-prompt"), gc);

        gc.gridy++;
        gc.weighty = 1;
        gc.fill = GridBagConstraints.BOTH;
        gc.insets = new Insets(0, 0, 0, 0);
        window.initialPrompt.setMargin(new Insets(6, 8, 6, 8));
        window.initialPrompt.setOpaque(false);
        final JScrollPane initialPromptScroll = new JScrollPane(window.initialPrompt);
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
        window.settingsConnectionDot.setPreferredSize(
                new Dimension(STATUS_DOT_WIDTH, window.settingsConnectionDot.getPreferredSize().height));
        window.settingsConnectionDot.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        statusPanel.add(window.settingsConnectionDot, BorderLayout.WEST);
        statusPanel.add(window.settingsStatus, BorderLayout.CENTER);
        final JPanel footerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footerActions.add(window.settingsGuide);
        footerActions.add(window.saveSettings);
        footerActions.add(window.connect);
        footerActions.add(window.settingsConnecting);
        footer.add(statusPanel, BorderLayout.CENTER);
        footer.add(footerActions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    /** Brings the unified Settings window to the front and focuses the active agent control. */
    void showAgentManager() {
        if (!window.acceptingEvents.get()) return;
        final Component focusTarget =
                AgentCatalog.CUSTOM_AGENT_ID.equals(window.agentId()) ? window.customCommand : window.agentSelector;
        showAndFront(window.settingsFrame, focusTarget);
    }

    JPanel agentSection() {
        final JPanel panel = AcpThemeControls.createSectionCard(new GridBagLayout());
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        final GridBagConstraints constraints = formConstraints();
        add(panel, constraints, window.localization.text("label.agent"), window.agentSelector);
        constraints.gridx = 2;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(window.detectAgents, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(window.agentDetection, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(window.localization.text("label.custom-command")), constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        panel.add(window.customCommand, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(window.agentHint, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(window.localization.text("label.proxy")), constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        panel.add(window.proxyAddress, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(window.proxyHint, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        final JPanel authButtons = new JPanel();
        authButtons.setLayout(new javax.swing.BoxLayout(authButtons, javax.swing.BoxLayout.X_AXIS));
        authButtons.setOpaque(false);
        authButtons.add(window.agentLogin);
        authButtons.add(javax.swing.Box.createHorizontalStrut(6));
        authButtons.add(window.agentLogout);
        panel.add(authButtons, constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(
                AcpThemeControls.styleMutedLabel(
                        new JLabel("<html>" + window.localization.text("label.agent-login-detail") + "</html>")),
                constraints);

        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        panel.add(
                AcpThemeControls.styleMutedLabel(
                        new JLabel("<html>" + window.localization.text("label.agent-external-detail") + "</html>")),
                constraints);
        return panel;
    }

    JLabel sectionHeading(final String titleKey) {
        final JLabel heading = new JLabel(window.localization.text(titleKey));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        return heading;
    }

    JPanel promptPanel() {
        final AcpComposerPanel panel = new AcpComposerPanel();
        window.composerCard = panel;
        panel.setLayout(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        final JScrollPane promptScroll = new JScrollPane(
                window.prompt, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        promptScroll.setBorder(BorderFactory.createEmptyBorder());
        promptScroll.setOpaque(false);
        promptScroll.getViewport().setOpaque(false);
        promptScroll.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        promptScroll.getViewport().setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        AcpThemeControls.configureScrollPane(promptScroll, true);
        window.prompt.setOpaque(false);
        AcpComposerInputController.installComposerFocusBridge(panel, promptScroll, window.prompt);
        panel.add(promptScroll, BorderLayout.CENTER);
        final JPanel header = new JPanel(new BorderLayout(TAB_GAP, TAB_BOTTOM_GAP));
        header.setOpaque(false);
        final JPanel tab = new JPanel(new BorderLayout());
        tab.setOpaque(false);
        tab.setBorder(BorderFactory.createEmptyBorder(0, 0, TAB_BOTTOM_GAP, 0));
        final JPanel accessRow = new JPanel(new BorderLayout(TAB_BOTTOM_GAP, 0));
        accessRow.setOpaque(false);
        window.approvalOptions.setOpaque(false);
        accessRow.add(window.projectAccess, BorderLayout.WEST);
        accessRow.add(window.approvalOptions, BorderLayout.CENTER);
        tab.add(accessRow, BorderLayout.NORTH);
        header.add(tab, BorderLayout.WEST);
        header.add(window.composerTrack, BorderLayout.CENTER);
        final JPanel strips = new JPanel();
        strips.setOpaque(false);
        strips.setLayout(new javax.swing.BoxLayout(strips, javax.swing.BoxLayout.Y_AXIS));
        strips.add(window.composerInput.selectionStrip());
        strips.add(window.attachmentStrip);
        header.add(strips, BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.setAccessTab(accessRow);
        window.submitSlot.setOpaque(false);
        window.submitSlot.add(window.send, "send");
        window.submitSlot.add(window.cancel, "stop");
        final JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.setOpaque(false);
        toolbar.add(window.composerOptions, BorderLayout.CENTER);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        actions.setOpaque(false);
        actions.add(window.waitToSend);
        actions.add(window.sendNow);
        actions.add(window.submitSlot);
        toolbar.add(actions, BorderLayout.EAST);
        panel.add(toolbar, BorderLayout.SOUTH);
        return panel;
    }

    static void configureCompactButton(final JButton button) {
        button.setFont(button.getFont().deriveFont(Font.PLAIN));
        button.setContentAreaFilled(false);
        button.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
        button.putClientProperty("html.disable", true);
    }

    JFrame frame(final String titleKey) {
        final JFrame frame = TurboismWindowFactory.frame(window.localization.text(titleKey), true);
        if (frame == null) throw new IllegalStateException("Swing is unavailable in a headless JVM");
        return frame;
    }

    static void showAndFront(final JFrame frame, final Component preferredFocus) {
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

    static GridBagConstraints formConstraints() {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(5, 5, 5, 5);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.gridy = 0;
        return constraints;
    }

    static void add(
            final JPanel panel, final GridBagConstraints constraints, final String label, final Component component) {
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(label), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(component, constraints);
    }

    void disposeWindow() {
        if (!window.acceptingEvents.compareAndSet(true, false)) return;
        window.composerOptionsPresenter.dispose();
        UIManager.removePropertyChangeListener(window.uiDefaultsListener);
        window.runningToolCount = 0;
        window.activitySpinnerStep = 0;
        window.taskbarAttention.stop();
        window.submitSlot.stopAnimations();
        window.connectionDot.setPulsing(false);
        window.settingsConnectionDot.setPulsing(false);
        window.sessionList.stopAnimations();
        window.transcript.stopAnimations();
        window.messageRail.resetHover();
        window.composerInput.selectionStrip().stopAnimations();
        window.attachmentStrip.stopAnimations();
        window.composerTrack.stopAnimations();
        window.scrollTrack.stop();
        if (window.composerCard != null) window.composerCard.stopAnimations();
        window.dialogs.disposeGuideWindow();
        window.agentFrame.dispose();
        window.settingsFrame.dispose();
        window.sessionPresenter.closeSessionCreateProgress();
        window.dialogs.disposeActiveDialogs();
    }

    void bindProjectAccess(final dev.turboism.plugin.acp.support.AcpProjectAccess access, final Runnable reload) {
        window.projectAccess.setSelected(access.writable());
        window.projectAccess.addActionListener(event -> {
            try {
                access.save(window.projectAccess.isSelected());
            } catch (java.io.IOException | SecurityException failure) {
                window.projectAccess.setSelected(access.writable());
                window.transcriptRenderer.appendSystem(window.localization.text(ACCESS_SAVE_FAILED));
            }
        });
        window.reloadSession.addActionListener(event -> reload.run());
    }
}
