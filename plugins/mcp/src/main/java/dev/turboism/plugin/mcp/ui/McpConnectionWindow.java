package dev.turboism.plugin.mcp.ui;

import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpConnectionHistory;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ItemEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/** User-controlled view of the current local MCP endpoint, client configs, credentials, and connection history. */
public final class McpConnectionWindow {

    /** Callback that rotates the active MCP bearer access token in place. */
    @FunctionalInterface
    public interface TokenRotator {
        /**
         * Rotates the active access token and returns the newly active value.
         *
         * @return the newly active bearer token
         * @throws IOException if persisting the rotated token fails or the token file is untrusted
         */
        String rotate() throws IOException;
    }

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    // The prompt wraps onto several lines, so the viewport reserves three text rows plus its border.
    private static final int PROMPT_ROWS = 3;
    private static final int PROMPT_COLUMNS = 20;
    private static final int PROMPT_FIELD_WIDTH = 480;
    private static final int CLIENT_CONFIG_ROWS = 7;
    private static final int CLIENT_CONFIG_COLUMNS = 52;
    private static final String CARD_TABLE = "table";
    private static final String CARD_EMPTY = "empty";
    private static final McpClientConfigGenerator.ClientType[] CLIENT_TYPES =
            McpClientConfigGenerator.ClientType.values();

    private static final Color MUTED_LIGHT = new Color(0x5F6368);
    private static final Color MUTED_DARK = new Color(0x9AA0A6);
    private static final Color SUCCESS_LIGHT = new Color(0x1A7F37);
    private static final Color SUCCESS_DARK = new Color(0x93D69A);
    private static final Color WARNING_LIGHT = new Color(0x8A5A00);
    private static final Color WARNING_DARK = new Color(0xFFD166);
    private static final Color ERROR_LIGHT = new Color(0xB00020);
    private static final Color ERROR_DARK = new Color(0xFFB4AB);

    private final PluginLocalization localization;
    private final PluginLogger logger;
    private final Consumer<String> clipboardWriter;
    private final Clock clock;
    private final JFrame frame;
    private final JLabel unavailableBanner = new JLabel();
    private final JLabel portFallbackBanner = new JLabel();
    private final JTextField endpoint = new JTextField();
    private final JTextField tokenField = new JTextField();
    private final JButton toggleTokenVisibility = new JButton();
    private final JButton copyToken = new JButton();
    private final JButton regenerateToken = new JButton();
    private final JComboBox<McpToolShape> toolShapeCombo =
            new JComboBox<>(new McpToolShape[] {McpToolShape.FLAT, McpToolShape.GROUPED, McpToolShape.MINIMAL});
    private final JComboBox<McpCapabilityScope> toolScopeCombo = new JComboBox<>(new McpCapabilityScope[] {
        McpCapabilityScope.ALL,
        McpCapabilityScope.READ_ONLY,
        McpCapabilityScope.MODELING,
        McpCapabilityScope.ANIMATION,
        McpCapabilityScope.AUTHORING
    });
    private final JCheckBox strictScopeCheck = new JCheckBox();
    private final JButton resetPolicyDefaults = new JButton();
    private final JLabel policyScopeHint = new JLabel();
    private final JComboBox<McpClientConfigGenerator.ClientType> clientSelector = new JComboBox<>(CLIENT_TYPES);
    private final JLabel clientConfigHint = new JLabel();
    private final JTextArea clientConfigArea = new JTextArea(CLIENT_CONFIG_ROWS, CLIENT_CONFIG_COLUMNS);
    private final JScrollPane clientConfigScroll = new JScrollPane(clientConfigArea);
    private final JButton copyClientConfig = new JButton();
    private final JTextArea agentPrompt = new JTextArea(PROMPT_ROWS, PROMPT_COLUMNS);
    private final JButton copyEndpoint = new JButton();
    private final JButton copyAgentPrompt = new JButton();
    private final JLabel copyFeedbackLabel = new JLabel(" ");
    private final McpConnectionHistoryModel history;
    private final JTable historyTable;
    private final CardLayout historyCardLayout = new CardLayout();
    private final JPanel historyCards = new JPanel(historyCardLayout);
    private final JLabel lastRefreshedLabel = new JLabel(" ");
    private final JButton refresh = new JButton();
    private java.util.function.Supplier<McpConnectionSnapshot> snapshot =
            () -> new McpConnectionSnapshot(null, null, List.of());
    private TokenRotator tokenRotator;
    private BooleanSupplier regenerateConfirmer;
    private McpConnectionSnapshot lastSnapshot = new McpConnectionSnapshot(null, null, List.of());
    private boolean tokenRevealed;
    private boolean policyInitialized;
    private boolean policyCustomizedByUser;
    private boolean updatingPolicyControls;

    /**
     * Creates a new {@code McpConnectionWindow} instance.
     *
     * @param localization the localization
     * @param logger the logger
     */
    public McpConnectionWindow(final PluginLocalization localization, final PluginLogger logger) {
        this(
                localization,
                logger,
                text -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null),
                Clock.systemDefaultZone());
    }

    /**
     * Creates a new {@code McpConnectionWindow} instance.
     *
     * @param localization the localization
     * @param logger the logger
     * @param clipboardWriter the clipboard writer
     * @param clock the clock
     */
    public McpConnectionWindow(
            final PluginLocalization localization,
            final PluginLogger logger,
            final Consumer<String> clipboardWriter,
            final Clock clock) {
        this.localization = Objects.requireNonNull(localization, "localization");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.clipboardWriter = Objects.requireNonNull(clipboardWriter, "clipboardWriter");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.history = new McpConnectionHistoryModel(this.localization, TIME);
        // JTable reads localized column names synchronously during construction.
        historyTable = new JTable(history);
        frame = TurboismWindowFactory.frame(localization.text("window.connection-title", "MCP Connection"));
        if (frame == null) throw new IllegalStateException("Swing is unavailable in a headless JVM");
        frame.setName("turboism-mcp.connection");
        regenerateConfirmer = this::confirmRegenerateDialog;
        configure();
    }

    /**
     * Binds the connection snapshot supplier used whenever the window opens or refreshes.
     *
     * @param source snapshot supplier
     */
    public void bind(final java.util.function.Supplier<McpConnectionSnapshot> source) {
        snapshot = Objects.requireNonNull(source, "source");
    }

    /**
     * Binds the in-place token rotation callback. Passing {@code null} disables the Regenerate action.
     *
     * @param rotator token rotator callback, or {@code null}
     */
    public void bindTokenRotator(final TokenRotator rotator) {
        this.tokenRotator = rotator;
    }

    /** Test seam: replaces the modal confirmation dialog used before rotating the bearer token. */
    void setRegenerateConfirmer(final BooleanSupplier confirmer) {
        this.regenerateConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /** Shows and focuses the connection window, refreshing its state immediately. */
    public void showAndFront() {
        refresh();
        frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
        SwingUtilities.invokeLater(() -> {
            if (!frame.isVisible()) return;
            frame.toFront();
            frame.requestFocus();
        });
    }

    /** Clears inline copy feedback and disposes the window frame. */
    public void dispose() {
        clearCopyFeedback();
        frame.dispose();
    }

    private void configure() {
        frame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        frame.setMinimumSize(new Dimension(820, 640));
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(final WindowEvent event) {
                clearCopyFeedback();
            }

            @Override
            public void windowClosing(final WindowEvent event) {
                clearCopyFeedback();
                policyCustomizedByUser = false;
                updateResetPolicyButtonState();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                clearCopyFeedback();
            }
        });
        frame.setContentPane(content());
        frame.pack();
        frame.setLocationByPlatform(true);

        endpoint.setEditable(false);
        tokenField.setEditable(false);
        clientConfigArea.setEditable(false);
        clientConfigArea.setLineWrap(true);
        clientConfigArea.setWrapStyleWord(false);
        agentPrompt.setName("turboism-mcp.agent-prompt");
        agentPrompt.setEditable(false);
        agentPrompt.setLineWrap(true);
        agentPrompt.setWrapStyleWord(true);

        final Font mono =
                new Font(Font.MONOSPACED, Font.PLAIN, endpoint.getFont().getSize());
        endpoint.setFont(mono);
        tokenField.setFont(mono);
        clientConfigArea.setFont(mono);

        historyTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyTable.setFillsViewportHeight(true);
        historyTable.getTableHeader().setReorderingAllowed(false);

        refresh.setText(localization.text("button.refresh", "Refresh"));
        refresh.addActionListener(ignored -> refresh());
    }

    private JPanel content() {
        final JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        final JPanel credentials = new JPanel(new GridBagLayout());
        credentials.setBorder(BorderFactory.createTitledBorder(localization.text("section.connection", "Connection")));
        final boolean dark = TurboismThemeTokens.isDark(credentials);
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(4, 4, 4, 4);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.fill = GridBagConstraints.HORIZONTAL;

        unavailableBanner.setName("turboism-mcp.unavailable-banner");
        unavailableBanner.setText(localization.text(
                "status.server-unavailable",
                "MCP server is currently unavailable. Restart or re-enable the MCP plugin, then click Refresh."));
        unavailableBanner.setFont(unavailableBanner.getFont().deriveFont(Font.BOLD));
        unavailableBanner.setForeground(dark ? WARNING_DARK : WARNING_LIGHT);
        unavailableBanner.setVisible(false);
        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        credentials.add(unavailableBanner, constraints);

        constraints.gridy++;
        portFallbackBanner.setName("turboism-mcp.port-fallback-banner");
        portFallbackBanner.setFont(portFallbackBanner.getFont().deriveFont(Font.BOLD));
        portFallbackBanner.setForeground(dark ? WARNING_DARK : WARNING_LIGHT);
        portFallbackBanner.setVisible(false);
        credentials.add(portFallbackBanner, constraints);

        // Row: Endpoint
        constraints.gridy++;
        configureCopyButton(
                copyEndpoint,
                "turboism-mcp.copy-endpoint",
                localization.text("button.copy-endpoint", "Copy address"),
                () -> copy(endpoint.getText(), "status.endpoint-copied"));
        addRow(credentials, constraints, localization.text("label.endpoint", "Address"), endpoint, copyEndpoint);

        // Row: Access Token (masked by default + Show/Hide + Copy + Regenerate)
        constraints.gridy++;
        tokenField.setName("turboism-mcp.access-token");
        toggleTokenVisibility.setName("turboism-mcp.toggle-token-visibility");
        toggleTokenVisibility.setText(localization.text("button.show-token", "Show"));
        toggleTokenVisibility.setEnabled(false);
        toggleTokenVisibility.addActionListener(ignored -> toggleTokenVisibility());

        configureCopyButton(
                copyToken,
                "turboism-mcp.copy-token",
                localization.text("button.copy-token", "Copy token"),
                () -> copy(lastSnapshot.accessToken(), "status.token-copied"));

        regenerateToken.setName("turboism-mcp.regenerate-token");
        regenerateToken.setText(localization.text("button.regenerate-token", "Regenerate"));
        regenerateToken.setEnabled(false);
        regenerateToken.addActionListener(ignored -> regenerateAccessToken());

        final JPanel tokenActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tokenActions.setOpaque(false);
        tokenActions.add(toggleTokenVisibility);
        tokenActions.add(copyToken);
        tokenActions.add(regenerateToken);

        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        credentials.add(new JLabel(localization.text("label.access-token", "Access token")), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        credentials.add(tokenField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        credentials.add(tokenActions, constraints);

        // Row: Tool Policy selectors
        constraints.gridy++;
        configurePolicyControls();
        final JPanel policyBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        policyBar.setOpaque(false);
        policyBar.add(new JLabel(localization.text("label.policy-shape", "Shape")));
        policyBar.add(toolShapeCombo);
        policyBar.add(new JLabel(localization.text("label.policy-scope", "Scope")));
        policyBar.add(toolScopeCombo);
        policyBar.add(strictScopeCheck);

        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        credentials.add(new JLabel(localization.text("label.tool-policy", "Tool policy")), constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        credentials.add(policyBar, constraints);

        // Row: Tool Policy scope hint + Reset to defaults
        constraints.gridy++;
        policyScopeHint.setName("turboism-mcp.policy-scope-hint");
        policyScopeHint.setText(localization.text(
                "hint.tool-policy-scope",
                "Applies only to generated snippets in this window; does not change plugin defaults."));
        policyScopeHint.setForeground(dark ? MUTED_DARK : MUTED_LIGHT);
        policyScopeHint.setFont(policyScopeHint
                .getFont()
                .deriveFont(Math.max(10f, policyScopeHint.getFont().getSize2D() - 1f)));
        final JPanel policyFooter = new JPanel(new BorderLayout(8, 0));
        policyFooter.setOpaque(false);
        policyFooter.add(policyScopeHint, BorderLayout.CENTER);
        policyFooter.add(resetPolicyDefaults, BorderLayout.EAST);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        constraints.insets = new Insets(0, 4, 4, 4);
        credentials.add(policyFooter, constraints);
        constraints.insets = new Insets(4, 4, 4, 4);

        // Row: Client Config Selector + guidance hint + snippet preview + single context-aware copy button
        constraints.gridy++;
        clientConfigArea.setName("turboism-mcp.client-config");
        clientConfigScroll.setName("turboism-mcp.client-config-scroll");
        final Dimension configSize = new Dimension(PROMPT_FIELD_WIDTH, clientConfigScroll.getPreferredSize().height);
        clientConfigScroll.setPreferredSize(configSize);
        clientConfigScroll.setMinimumSize(new Dimension(PROMPT_FIELD_WIDTH, 110));
        configureClientSelector(dark);

        final JPanel clientConfigHeader = new JPanel(new BorderLayout(8, 0));
        clientConfigHeader.setOpaque(false);
        clientConfigHeader.add(clientSelector, BorderLayout.WEST);
        clientConfigHeader.add(clientConfigHint, BorderLayout.CENTER);

        final JPanel clientConfigPanel = new JPanel(new BorderLayout(0, 6));
        clientConfigPanel.setOpaque(false);
        clientConfigPanel.add(clientConfigHeader, BorderLayout.NORTH);
        clientConfigPanel.add(clientConfigScroll, BorderLayout.CENTER);

        configureCopyButton(
                copyClientConfig,
                "turboism-mcp.copy-client-config",
                localization.text("button.copy-client-config", "Copy config"),
                () -> copy(currentClientConfigForCopy(), "status.client-config-copied"));

        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        constraints.anchor = GridBagConstraints.NORTHWEST;
        credentials.add(new JLabel(localization.text("label.client-config", "Client config")), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        credentials.add(clientConfigPanel, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        credentials.add(copyClientConfig, constraints);
        constraints.anchor = GridBagConstraints.WEST;

        // Row: Agent Prompt (preserves exact 3-row minimum height floor)
        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        credentials.add(new JLabel(localization.text("label.agent-prompt", "Agent prompt")), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        final JScrollPane promptScroll = new JScrollPane(agentPrompt);
        promptScroll.setName("turboism-mcp.agent-prompt-scroll");
        // A scroll pane minimums at one row, so GridBagLayout would squeeze the prompt to a
        // single line whenever the window is shorter than its preferred height.
        final Dimension promptSize = new Dimension(PROMPT_FIELD_WIDTH, promptScroll.getPreferredSize().height);
        promptScroll.setPreferredSize(promptSize);
        promptScroll.setMinimumSize(promptSize);
        credentials.add(promptScroll, constraints);
        configureCopyButton(
                copyAgentPrompt,
                "turboism-mcp.copy-agent-prompt",
                localization.text("button.copy-agent-prompt", "Copy agent prompt"),
                () -> copy(agentPrompt.getText(), "status.agent-prompt-copied"));
        constraints.gridx = 2;
        constraints.weightx = 0;
        credentials.add(copyAgentPrompt, constraints);

        // Row: Copy / Rotation inline feedback
        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        copyFeedbackLabel.setName("turboism-mcp.copy-feedback");
        credentials.add(copyFeedbackLabel, constraints);

        final JPanel historyPanel = new JPanel(new BorderLayout(6, 6));
        historyPanel.setBorder(
                BorderFactory.createTitledBorder(localization.text("section.history", "Connection history")));
        final JScrollPane historyScroll = new JScrollPane(historyTable);
        historyScroll.setName("turboism-mcp.history-scroll");
        historyCards.setName("turboism-mcp.history-cards");
        historyCards.add(historyScroll, CARD_TABLE);
        historyCards.add(
                McpConnectionUiSupport.createHistoryEmptyState(localization, dark ? MUTED_DARK : MUTED_LIGHT),
                CARD_EMPTY);
        historyCardLayout.show(historyCards, CARD_EMPTY);
        historyPanel.add(historyCards, BorderLayout.CENTER);

        lastRefreshedLabel.setName("turboism-mcp.last-refreshed");
        lastRefreshedLabel.setForeground(dark ? MUTED_DARK : MUTED_LIGHT);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.add(lastRefreshedLabel);
        actions.add(refresh);
        historyPanel.add(actions, BorderLayout.SOUTH);

        root.add(credentials, BorderLayout.NORTH);
        root.add(historyPanel, BorderLayout.CENTER);
        return root;
    }

    private void configurePolicyControls() {
        toolShapeCombo.setName("turboism-mcp.policy-shape");
        toolShapeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof McpToolShape shape) {
                    setText(McpConnectionUiSupport.shapeLabel(localization, shape));
                }
                return this;
            }
        });
        toolShapeCombo.addItemListener(event -> {
            if (!updatingPolicyControls && event.getStateChange() == ItemEvent.SELECTED) {
                clearCopyFeedback();
                policyCustomizedByUser = true;
                updateGeneratedConfigViews();
            }
        });

        toolScopeCombo.setName("turboism-mcp.policy-scope");
        toolScopeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof McpCapabilityScope scope) {
                    setText(McpConnectionUiSupport.scopeLabel(localization, scope));
                }
                return this;
            }
        });
        toolScopeCombo.addItemListener(event -> {
            if (!updatingPolicyControls && event.getStateChange() == ItemEvent.SELECTED) {
                clearCopyFeedback();
                policyCustomizedByUser = true;
                updateGeneratedConfigViews();
            }
        });

        strictScopeCheck.setName("turboism-mcp.policy-strict");
        strictScopeCheck.setText(localization.text("label.policy-strict", "Strict scope"));
        strictScopeCheck.setOpaque(false);
        strictScopeCheck.addActionListener(ignored -> {
            if (!updatingPolicyControls) {
                clearCopyFeedback();
                policyCustomizedByUser = true;
                updateGeneratedConfigViews();
            }
        });

        resetPolicyDefaults.setName("turboism-mcp.reset-policy-defaults");
        resetPolicyDefaults.setText(localization.text("button.reset-policy-defaults", "Reset to defaults"));
        resetPolicyDefaults.setEnabled(false);
        resetPolicyDefaults.addActionListener(ignored -> {
            clearCopyFeedback();
            policyCustomizedByUser = false;
            applyPolicyToControls(lastSnapshot.defaultPolicy());
            updateGeneratedConfigViews();
        });
    }

    private void configureClientSelector(final boolean dark) {
        clientSelector.setName("turboism-mcp.client-selector");
        clientSelector.setMaximumRowCount(12);
        clientSelector.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof McpClientConfigGenerator.ClientType type) {
                    setText(McpConnectionUiSupport.clientTabLabel(localization, type));
                }
                return this;
            }
        });
        clientSelector.addItemListener(event -> {
            if (event.getStateChange() == ItemEvent.SELECTED) {
                clearCopyFeedback();
                updateClientConfigView();
            }
        });

        clientConfigHint.setName("turboism-mcp.client-config-hint");
        clientConfigHint.setForeground(dark ? MUTED_DARK : MUTED_LIGHT);
        clientConfigHint.setFont(clientConfigHint
                .getFont()
                .deriveFont(Math.max(10f, clientConfigHint.getFont().getSize2D() - 1f)));
    }

    private static void configureCopyButton(
            final JButton button, final String name, final String text, final Runnable copy) {
        button.setName(name);
        button.setText(text);
        button.setEnabled(false);
        button.addActionListener(ignored -> copy.run());
    }

    private static void addRow(
            final JPanel panel,
            final GridBagConstraints constraints,
            final String label,
            final JTextField value,
            final JButton button) {
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel(label), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(value, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(button, constraints);
    }

    private void refresh() {
        clearCopyFeedback();
        final McpConnectionSnapshot current = snapshot.get();
        this.lastSnapshot = current;
        if (!policyInitialized || !policyCustomizedByUser) {
            applyPolicyToControls(current.defaultPolicy());
            policyInitialized = true;
        }

        final String endpointText =
                current.endpoint() == null ? "" : current.endpoint().toString();
        final String stdioText = current.stdioConfig() == null ? "" : current.stdioConfig();
        endpoint.setText(endpointText);
        endpoint.setCaretPosition(0);

        final boolean unavailable = endpointText.isBlank() || stdioText.isBlank();
        unavailableBanner.setVisible(unavailable);
        final int actualPort =
                current.endpoint() == null ? -1 : current.endpoint().getPort();
        final boolean showPortFallback =
                !unavailable && current.portFallback() && current.preferredPort() > 0 && actualPort > 0;
        if (showPortFallback) {
            portFallbackBanner.setText(McpConnectionUiSupport.formatMessage(
                    localization,
                    "status.port-fallback",
                    "Preferred port {0} was already in use; listening on port {1} instead.",
                    String.valueOf(current.preferredPort()),
                    String.valueOf(actualPort)));
        }
        portFallbackBanner.setVisible(showPortFallback);
        copyEndpoint.setEnabled(!endpointText.isBlank());

        updateTokenView(unavailable);
        updateGeneratedConfigViews();

        history.replace(current.history());
        historyCardLayout.show(historyCards, current.history().isEmpty() ? CARD_EMPTY : CARD_TABLE);
        lastRefreshedLabel.setText(McpConnectionUiSupport.formatMessage(
                localization, "status.last-refreshed", "Last refreshed: {0}", TIME.format(clock.instant())));
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
    }

    private void applyPolicyToControls(final McpSessionToolPolicy policy) {
        final McpSessionToolPolicy effective = policy != null ? policy : McpSessionToolPolicy.DEFAULT;
        updatingPolicyControls = true;
        try {
            toolShapeCombo.setSelectedItem(effective.shape());
            toolScopeCombo.setSelectedItem(effective.scope());
            strictScopeCheck.setSelected(effective.strictScope());
        } finally {
            updatingPolicyControls = false;
        }
    }

    private McpSessionToolPolicy selectedPolicy() {
        final McpToolShape shape = (McpToolShape) toolShapeCombo.getSelectedItem();
        final McpCapabilityScope scope = (McpCapabilityScope) toolScopeCombo.getSelectedItem();
        return new McpSessionToolPolicy(
                shape != null ? shape : McpToolShape.FLAT,
                scope != null ? scope : McpCapabilityScope.ALL,
                strictScopeCheck.isSelected());
    }

    private McpClientConfigGenerator.ClientType selectedClient() {
        final Object selected = clientSelector.getSelectedItem();
        if (selected instanceof McpClientConfigGenerator.ClientType type) {
            return type;
        }
        return CLIENT_TYPES[0];
    }

    private void toggleTokenVisibility() {
        clearCopyFeedback();
        tokenRevealed = !tokenRevealed;
        final String endpointText =
                lastSnapshot.endpoint() == null ? "" : lastSnapshot.endpoint().toString();
        final String stdioText = lastSnapshot.stdioConfig() == null ? "" : lastSnapshot.stdioConfig();
        updateTokenView(endpointText.isBlank() || stdioText.isBlank());
        updateClientConfigView();
    }

    private void updateTokenView(final boolean unavailable) {
        final String token = lastSnapshot.accessToken();
        final boolean hasToken = !unavailable && token != null && !token.isBlank();
        if (!hasToken) {
            tokenField.setText("");
        } else {
            tokenField.setText(tokenRevealed ? token : McpClientConfigGenerator.TOKEN_MASK);
        }
        tokenField.setCaretPosition(0);
        toggleTokenVisibility.setText(
                tokenRevealed
                        ? localization.text("button.hide-token", "Hide")
                        : localization.text("button.show-token", "Show"));
        toggleTokenVisibility.setEnabled(hasToken);
        copyToken.setEnabled(hasToken);
        regenerateToken.setEnabled(hasToken && tokenRotator != null);
    }

    private void updateGeneratedConfigViews() {
        updateClientConfigView();
        updateAgentPromptView();
        updateResetPolicyButtonState();
    }

    private void updateResetPolicyButtonState() {
        resetPolicyDefaults.setEnabled(policyCustomizedByUser);
    }

    private void updateAgentPromptView() {
        final String promptText = agentPrompt(localization, lastSnapshot, selectedPolicy());
        agentPrompt.setText(promptText);
        agentPrompt.setCaretPosition(0);
        copyAgentPrompt.setEnabled(!promptText.isBlank());
    }

    private void updateClientConfigView() {
        final McpClientConfigGenerator.ClientType selected = selectedClient();
        final String hint = McpConnectionUiSupport.clientConfigHint(localization, selected);
        clientConfigHint.setText(hint);
        clientConfigHint.setToolTipText(hint);
        final String preview = McpClientConfigGenerator.generate(
                selected,
                lastSnapshot.endpoint(),
                lastSnapshot.stateDir(),
                lastSnapshot.stdioConfig(),
                lastSnapshot.accessToken(),
                selectedPolicy(),
                !tokenRevealed);
        clientConfigArea.setText(preview);
        clientConfigArea.setCaretPosition(0);
        copyClientConfig.setEnabled(!currentClientConfigForCopy().isBlank());
    }

    private String currentClientConfigForCopy() {
        return McpClientConfigGenerator.generate(
                selectedClient(),
                lastSnapshot.endpoint(),
                lastSnapshot.stateDir(),
                lastSnapshot.stdioConfig(),
                lastSnapshot.accessToken(),
                selectedPolicy(),
                false);
    }

    private void regenerateAccessToken() {
        final TokenRotator rotator = tokenRotator;
        if (rotator == null) {
            return;
        }
        if (!regenerateConfirmer.getAsBoolean()) {
            return;
        }
        try {
            rotator.rotate();
            refresh();
            showCopyFeedback(
                    localization.text(
                            "status.token-regenerated",
                            "Access token regenerated. Update the Bearer token in any connected HTTP clients."),
                    false);
        } catch (IOException | RuntimeException failure) {
            logger.warn("MCP access token rotation failed safely");
            showCopyFeedback(
                    localization.text(
                            "status.token-regenerate-failed",
                            "Could not regenerate access token. Check that mcp.token is writable and not a symlink."),
                    true);
        }
    }

    private boolean confirmRegenerateDialog() {
        final int choice = JOptionPane.showConfirmDialog(
                frame,
                localization.text(
                        "confirm.regenerate-token.message",
                        "Regenerating the access token immediately invalidates the current Bearer token for"
                                + " HTTP clients. Continue?"),
                localization.text("confirm.regenerate-token.title", "Regenerate MCP Access Token"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
        return choice == JOptionPane.YES_OPTION;
    }

    private void copy(final String value, final String statusKey) {
        if (value == null || value.isBlank()) return;
        try {
            clipboardWriter.accept(value);
            logger.info(McpConnectionUiSupport.copyAuditMessage(statusKey));
            showCopyFeedback(McpConnectionUiSupport.copyStatus(localization, statusKey), false);
        } catch (RuntimeException failure) {
            logger.warn("MCP connection copy failed safely");
            showCopyFeedback(
                    localization.text(
                            "status.copy-failed",
                            "Could not copy to the clipboard. Select and copy the value manually."),
                    true);
        }
    }

    private void showCopyFeedback(final String message, final boolean error) {
        final boolean dark = TurboismThemeTokens.isDark(copyFeedbackLabel);
        copyFeedbackLabel.setForeground(
                error ? (dark ? ERROR_DARK : ERROR_LIGHT) : (dark ? SUCCESS_DARK : SUCCESS_LIGHT));
        copyFeedbackLabel.setText(message);
    }

    private void clearCopyFeedback() {
        copyFeedbackLabel.setText(" ");
    }

    static String agentPrompt(final PluginLocalization localization, final McpConnectionSnapshot snapshot) {
        return McpConnectionUiSupport.agentPrompt(localization, snapshot);
    }

    static String agentPrompt(
            final PluginLocalization localization,
            final McpConnectionSnapshot snapshot,
            final McpSessionToolPolicy policy) {
        return McpConnectionUiSupport.agentPrompt(localization, snapshot, policy);
    }

    /**
     * Immutable connection metadata snapshot rendered by {@link McpConnectionWindow}.
     *
     * @param endpoint active loopback MCP HTTP endpoint URI
     * @param stdioConfig single-line stdio client config JSON
     * @param history recent connection history entries
     * @param preferredPort configured preferred loopback port
     * @param portFallback whether binding fell back from the preferred port
     * @param accessToken active bearer access token (never emitted by {@link #toString()})
     * @param stateDir persistent MCP state directory
     * @param defaultPolicy persisted default session tool policy
     */
    public record McpConnectionSnapshot(
            URI endpoint,
            String stdioConfig,
            List<McpConnectionHistory.Entry> history,
            int preferredPort,
            boolean portFallback,
            String accessToken,
            Path stateDir,
            McpSessionToolPolicy defaultPolicy) {
        /**
         * Validates and normalizes snapshot fields.
         *
         * @param endpoint the endpoint
         * @param stdioConfig the stdio config
         * @param history the history
         * @param preferredPort the configured preferred port
         * @param portFallback whether binding fell back from the preferred port
         * @param accessToken the active bearer access token
         * @param stateDir the MCP state directory
         * @param defaultPolicy the persisted default session tool policy
         */
        public McpConnectionSnapshot {
            history = List.copyOf(Objects.requireNonNull(history, "history"));
            defaultPolicy = defaultPolicy != null ? defaultPolicy : McpSessionToolPolicy.DEFAULT;
        }

        /**
         * Creates a new {@code McpConnectionSnapshot} instance without token, state directory, or policy metadata.
         *
         * @param endpoint the endpoint
         * @param stdioConfig the stdio config
         * @param history the history
         * @param preferredPort the configured preferred port
         * @param portFallback whether binding fell back from the preferred port
         */
        public McpConnectionSnapshot(
                final URI endpoint,
                final String stdioConfig,
                final List<McpConnectionHistory.Entry> history,
                final int preferredPort,
                final boolean portFallback) {
            this(endpoint, stdioConfig, history, preferredPort, portFallback, null, null, McpSessionToolPolicy.DEFAULT);
        }

        /**
         * Creates a new {@code McpConnectionSnapshot} instance without port fallback or credential metadata.
         *
         * @param endpoint the endpoint
         * @param stdioConfig the stdio config
         * @param history the history
         */
        public McpConnectionSnapshot(
                final URI endpoint, final String stdioConfig, final List<McpConnectionHistory.Entry> history) {
            this(
                    endpoint,
                    stdioConfig,
                    history,
                    endpoint == null ? 0 : Math.max(0, endpoint.getPort()),
                    false,
                    null,
                    null,
                    McpSessionToolPolicy.DEFAULT);
        }

        /** Redacts {@code accessToken} so plaintext credentials never appear in logs or exception messages. */
        @Override
        public String toString() {
            final String redactedToken =
                    accessToken == null || accessToken.isBlank() ? "<absent>" : McpClientConfigGenerator.TOKEN_MASK;
            return "McpConnectionSnapshot["
                    + "endpoint=" + endpoint
                    + ", preferredPort=" + preferredPort
                    + ", portFallback=" + portFallback
                    + ", accessToken=" + redactedToken
                    + ", stateDir=" + stateDir
                    + ", defaultPolicy=" + defaultPolicy
                    + ", historySize=" + history.size()
                    + ']';
        }
    }
}
