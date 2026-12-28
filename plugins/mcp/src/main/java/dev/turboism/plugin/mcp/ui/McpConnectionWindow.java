package dev.turboism.plugin.mcp.ui;

import dev.turboism.plugin.mcp.transport.McpConnectionHistory;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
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
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URI;
import java.text.MessageFormat;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.table.AbstractTableModel;

/** User-controlled view of the current local MCP endpoint and connection history. */
public final class McpConnectionWindow {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    // The prompt wraps onto several lines, so the viewport reserves three text rows plus its border.
    private static final int PROMPT_ROWS = 3;
    private static final int PROMPT_COLUMNS = 20;
    private static final int PROMPT_FIELD_WIDTH = 480;
    private static final int COPY_FEEDBACK_DURATION_MS = 3_000;
    private static final int EMPTY_MESSAGE_WRAP_WIDTH_PX = 360;
    private static final String CARD_TABLE = "table";
    private static final String CARD_EMPTY = "empty";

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
    private final JTextField stdioConfig = new JTextField();
    private final JTextArea agentPrompt = new JTextArea(PROMPT_ROWS, PROMPT_COLUMNS);
    private final JButton copyEndpoint = new JButton();
    private final JButton copyStdioConfig = new JButton();
    private final JButton copyAgentPrompt = new JButton();
    private final JLabel copyFeedbackLabel = new JLabel(" ");
    private final HistoryModel history = new HistoryModel();
    private final JTable historyTable;
    private final CardLayout historyCardLayout = new CardLayout();
    private final JPanel historyCards = new JPanel(historyCardLayout);
    private final JLabel lastRefreshedLabel = new JLabel(" ");
    private final JButton refresh = new JButton();
    private volatile Timer copyFeedbackTimer;
    private java.util.function.Supplier<McpConnectionSnapshot> snapshot =
            () -> new McpConnectionSnapshot(null, null, List.of());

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
        // JTable reads localized column names synchronously during construction.
        historyTable = new JTable(history);
        frame = TurboismWindowFactory.frame(localization.text("window.connection-title", "MCP Connection"));
        if (frame == null) throw new IllegalStateException("Swing is unavailable in a headless JVM");
        frame.setName("turboism-mcp.connection");
        configure();
    }

    /**
     * Handles bind.
     *
     * @param source the source
     */
    public void bind(final java.util.function.Supplier<McpConnectionSnapshot> source) {
        snapshot = Objects.requireNonNull(source, "source");
    }

    /** Handles show and front. */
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

    /** Handles dispose. */
    public void dispose() {
        stopCopyFeedbackTimer();
        frame.dispose();
    }

    /** Test seam: reports whether the copy-feedback clear timer is currently scheduled. */
    boolean copyFeedbackTimerRunning() {
        final Timer timer = copyFeedbackTimer;
        return timer != null && timer.isRunning();
    }

    private void configure() {
        frame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        frame.setMinimumSize(new Dimension(760, 480));
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                stopCopyFeedbackTimer();
                copyFeedbackLabel.setText(" ");
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                stopCopyFeedbackTimer();
            }
        });
        frame.setContentPane(content());
        frame.pack();
        frame.setLocationByPlatform(true);
        endpoint.setEditable(false);
        stdioConfig.setEditable(false);
        agentPrompt.setName("turboism-mcp.agent-prompt");
        agentPrompt.setEditable(false);
        agentPrompt.setLineWrap(true);
        agentPrompt.setWrapStyleWord(true);
        endpoint.setFont(
                new Font(Font.MONOSPACED, Font.PLAIN, endpoint.getFont().getSize()));
        stdioConfig.setFont(
                new Font(Font.MONOSPACED, Font.PLAIN, stdioConfig.getFont().getSize()));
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

        constraints.gridy++;
        configureCopyButton(
                copyEndpoint,
                "turboism-mcp.copy-endpoint",
                localization.text("button.copy-endpoint", "Copy address"),
                () -> copy(endpoint.getText(), "status.endpoint-copied"));
        addRow(credentials, constraints, localization.text("label.endpoint", "Address"), endpoint, copyEndpoint);

        constraints.gridy++;
        configureCopyButton(
                copyStdioConfig,
                "turboism-mcp.copy-stdio-config",
                localization.text("button.copy-stdio-config", "Copy stdio config"),
                () -> copy(stdioConfig.getText(), "status.stdio-config-copied"));
        addRow(
                credentials,
                constraints,
                localization.text("label.stdio-config", "Stdio client config"),
                stdioConfig,
                copyStdioConfig);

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
        historyCards.add(createHistoryEmptyState(dark), CARD_EMPTY);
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

    private JPanel createHistoryEmptyState(final boolean dark) {
        final JLabel title = new JLabel(
                wrapCentered(localization.text("history.empty.title", "No MCP connections yet")),
                SwingConstants.CENTER);
        title.setName("turboism-mcp.history-empty-title");
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 13f));
        title.setForeground(dark ? MUTED_DARK : MUTED_LIGHT);

        final JLabel guidance = new JLabel(
                wrapCentered(localization.text(
                        "history.empty.guidance",
                        "Copy the stdio client config or agent prompt above to connect an MCP client, then click"
                                + " Refresh.")),
                SwingConstants.CENTER);
        guidance.setName("turboism-mcp.history-empty-guidance");
        guidance.setAlignmentX(Component.CENTER_ALIGNMENT);
        guidance.setForeground(dark ? MUTED_DARK : MUTED_LIGHT);

        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        stack.add(title);
        stack.add(Box.createVerticalStrut(6));
        stack.add(guidance);

        final JPanel emptyCard = new JPanel(new GridBagLayout());
        emptyCard.setName("turboism-mcp.history-empty");
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.insets = new Insets(12, 12, 12, 12);
        emptyCard.add(stack, gbc);
        return emptyCard;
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
        final McpConnectionSnapshot current = snapshot.get();
        final String endpointText =
                current.endpoint() == null ? "" : current.endpoint().toString();
        final String stdioText = current.stdioConfig() == null ? "" : current.stdioConfig();
        final String promptText = agentPrompt(localization, current);
        endpoint.setText(endpointText);
        stdioConfig.setText(stdioText);
        agentPrompt.setText(promptText);
        endpoint.setCaretPosition(0);
        stdioConfig.setCaretPosition(0);
        agentPrompt.setCaretPosition(0);

        final boolean unavailable = endpointText.isBlank() || stdioText.isBlank();
        unavailableBanner.setVisible(unavailable);
        final int actualPort =
                current.endpoint() == null ? -1 : current.endpoint().getPort();
        final boolean showPortFallback =
                !unavailable && current.portFallback() && current.preferredPort() > 0 && actualPort > 0;
        if (showPortFallback) {
            portFallbackBanner.setText(formatMessage(
                    localization,
                    "status.port-fallback",
                    "Preferred port {0} was already in use; listening on port {1} instead.",
                    String.valueOf(current.preferredPort()),
                    String.valueOf(actualPort)));
        }
        portFallbackBanner.setVisible(showPortFallback);
        copyEndpoint.setEnabled(!endpointText.isBlank());
        copyStdioConfig.setEnabled(!stdioText.isBlank());
        copyAgentPrompt.setEnabled(!promptText.isBlank());

        history.replace(current.history());
        historyCardLayout.show(historyCards, current.history().isEmpty() ? CARD_EMPTY : CARD_TABLE);
        lastRefreshedLabel.setText(formatMessage(
                localization, "status.last-refreshed", "Last refreshed: {0}", TIME.format(clock.instant())));
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
    }

    private void copy(final String value, final String statusKey) {
        if (value == null || value.isBlank()) return;
        try {
            clipboardWriter.accept(value);
            final String status = copyStatus(statusKey);
            logger.info(status);
            showCopyFeedback(status, false);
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
        Timer timer = copyFeedbackTimer;
        if (timer == null) {
            timer = new Timer(COPY_FEEDBACK_DURATION_MS, ignored -> copyFeedbackLabel.setText(" "));
            timer.setRepeats(false);
            copyFeedbackTimer = timer;
        }
        timer.restart();
    }

    private void stopCopyFeedbackTimer() {
        final Timer timer = copyFeedbackTimer;
        if (timer != null) {
            timer.stop();
        }
    }

    private String copyStatus(final String key) {
        return localization.text(
                key,
                switch (key) {
                    case "status.agent-prompt-copied" -> "MCP agent prompt copied by explicit user action";
                    case "status.endpoint-copied" -> "MCP address copied by explicit user action";
                    case "status.stdio-config-copied" -> "MCP stdio client config copied by explicit user action";
                    default -> "MCP connection value copied by explicit user action";
                });
    }

    static String agentPrompt(final PluginLocalization localization, final McpConnectionSnapshot snapshot) {
        final PluginLocalization messages = Objects.requireNonNull(localization, "localization");
        final McpConnectionSnapshot current = Objects.requireNonNull(snapshot, "snapshot");
        final String address =
                current.endpoint() == null ? "" : current.endpoint().toString();
        final String stdio = current.stdioConfig() == null ? "" : current.stdioConfig();
        if (address.isBlank() || stdio.isBlank()) {
            return "";
        }
        return formatMessage(
                messages,
                "prompt.agent",
                "This is the Turboism MCP server. Recommended client config (stdio, token auto-supplied): "
                        + "{1}. Direct HTTP endpoint: {0} — mutating tools and session close require "
                        + "Authorization: Bearer <mcp.token contents>; read-only calls need no credentials.",
                address,
                stdio);
    }

    private static String formatMessage(
            final PluginLocalization messages,
            final String key,
            final String fallbackPattern,
            final Object... arguments) {
        if (messages.isAvailable() && messages.contains(key)) {
            final String value = messages.format(key, arguments);
            if (value != null && !value.isBlank() && !key.equals(value) && !("⟦" + key + "⟧").equals(value)) {
                return value;
            }
        }
        return MessageFormat.format(fallbackPattern, arguments);
    }

    private static String wrapCentered(final String text) {
        return "<html><div style='text-align:center;width:" + EMPTY_MESSAGE_WRAP_WIDTH_PX + "px;'>"
                + TurboismCardPageView.escapeHtml(text)
                + "</div></html>";
    }

    /** Cross-package type {@code McpConnectionSnapshot}. */
    public record McpConnectionSnapshot(
            URI endpoint,
            String stdioConfig,
            List<McpConnectionHistory.Entry> history,
            int preferredPort,
            boolean portFallback) {
        /**
         * Creates a new {@code McpConnectionSnapshot} instance.
         *
         * @param endpoint the endpoint
         * @param stdioConfig the stdio config
         * @param history the history
         * @param preferredPort the configured preferred port
         * @param portFallback whether binding fell back from the preferred port
         */
        public McpConnectionSnapshot {
            history = List.copyOf(Objects.requireNonNull(history, "history"));
        }

        /**
         * Creates a new {@code McpConnectionSnapshot} instance without port fallback metadata.
         *
         * @param endpoint the endpoint
         * @param stdioConfig the stdio config
         * @param history the history
         */
        public McpConnectionSnapshot(
                final URI endpoint, final String stdioConfig, final List<McpConnectionHistory.Entry> history) {
            this(endpoint, stdioConfig, history, endpoint == null ? 0 : Math.max(0, endpoint.getPort()), false);
        }
    }

    private final class HistoryModel extends AbstractTableModel {
        private final ArrayList<McpConnectionHistory.Entry> rows = new ArrayList<>();

        void replace(final List<McpConnectionHistory.Entry> values) {
            rows.clear();
            for (int index = values.size() - 1; index >= 0; index--) {
                rows.add(values.get(index));
            }
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(final int column) {
            return switch (column) {
                case 0 -> localization.text("history.time", "Time");
                case 1 -> localization.text("history.event", "Event");
                case 2 -> localization.text("history.client", "Client");
                default -> localization.text("history.detail", "Detail");
            };
        }

        @Override
        public Object getValueAt(final int row, final int column) {
            final McpConnectionHistory.Entry entry = rows.get(row);
            return switch (column) {
                case 0 -> TIME.format(entry.timestamp());
                case 1 -> eventText(entry.event());
                case 2 -> entry.client();
                default -> entry.detail();
            };
        }

        private String eventText(final McpConnectionHistory.Event event) {
            return localization.text(
                    "history.event."
                            + event.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                    event.name().replace('_', ' '));
        }
    }
}
