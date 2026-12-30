package dev.turboism.plugin.protectedexport.ui;

import dev.turboism.sdk.cubism.export.RuntimeExportPreflightDecision;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightIssue;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightSeverity;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStage;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStageStatus;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStageSummary;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Event-driven Swing window displaying multi-stage Cubism runtime export preflight results.
 *
 * <p>All updates are pushed from task completions on the UI thread; no timers or background polling
 * loops are used. Clicking or double-clicking an issue invokes the object-locate callback to select
 * the offending object in the active Cubism model without mutating model data.</p>
 */
public final class ExportPreflightWindow {

    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";
    private static final String CARD_TABLE = "table";
    private static final String CARD_EMPTY = "empty";

    private enum DecisionBadgeState {
        IDLE,
        RUNNING,
        READY,
        BLOCKED,
        ERROR
    }

    private enum StagePillTone {
        IDLE,
        PASSED,
        WARNING,
        BLOCKED,
        SKIPPED
    }

    private final JFrame frame;
    private final JPanel rootPanel;
    private final JPanel toolbarPanel;
    private final JLabel formatLabel;
    private final JComboBox<FormatChoice> formatCombo;
    private final JCheckBox mocTrialCheck;
    private final JLabel filterLabel;
    private final JComboBox<StageFilterChoice> stageFilterCombo;
    private final JButton runButton;
    private final JButton cancelButton;
    private final JPanel summaryPanel;
    private final JLabel decisionBadge;
    private final JLabel summaryLabel;
    private final Map<RuntimeExportPreflightStage, JButton> stagePills =
            new EnumMap<>(RuntimeExportPreflightStage.class);
    private final Map<RuntimeExportPreflightStage, StagePillTone> stagePillTones =
            new EnumMap<>(RuntimeExportPreflightStage.class);
    private final CardLayout centerCardLayout;
    private final JPanel centerCardsPanel;
    private final JScrollPane tableScroll;
    private final JPanel emptyStatePanel;
    private final JLabel emptyStateTitleLabel;
    private final JLabel emptyStateHintLabel;
    private final JButton resetFilterButton;
    private final IssuesTableModel tableModel;
    private final JTable issuesTable;
    private final JPanel bottomPanel;
    private final JScrollPane detailScroll;
    private final JTextArea detailArea;
    private final JButton locateButton;
    private final JLabel statusLabel;
    private final Consumer<RuntimeExportPreflightOptions> onRun;
    private final Runnable onCancel;
    private final Consumer<RuntimeExportPreflightIssue> onLocate;
    private final Runnable onClosed;
    private final PluginLocalization localization;
    private final PropertyChangeListener lookAndFeelListener;

    private boolean listenerRegistered;
    private DecisionBadgeState decisionBadgeState = DecisionBadgeState.IDLE;
    private RuntimeExportPreflightReport latestReport;

    private ExportPreflightWindow(
            final JFrame frame,
            final PluginLocalization localization,
            final Consumer<RuntimeExportPreflightOptions> onRun,
            final Runnable onCancel,
            final Consumer<RuntimeExportPreflightIssue> onLocate,
            final Runnable onClosed) {
        this.frame = Objects.requireNonNull(frame, "frame");
        this.localization = localization;
        this.onRun = Objects.requireNonNull(onRun, "onRun");
        this.onCancel = Objects.requireNonNull(onCancel, "onCancel");
        this.onLocate = Objects.requireNonNull(onLocate, "onLocate");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");

        this.frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        this.frame.setMinimumSize(new Dimension(880, 620));
        this.frame.setPreferredSize(new Dimension(980, 680));
        this.frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent e) {
                unregisterLookAndFeelListener();
                onClosed.run();
            }
        });

        this.rootPanel = new JPanel(new BorderLayout(10, 10));
        this.rootPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        // --- Top toolbar + stage summary ---
        final JPanel topContainer = new JPanel(new BorderLayout(8, 8));
        topContainer.setOpaque(false);

        this.toolbarPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));

        this.formatLabel = label(text("preflight.target-format", "Target:"), Font.PLAIN);
        this.formatCombo = new JComboBox<>(new FormatChoice[] {
            new FormatChoice(Optional.empty(), text("preflight.format.auto", "Auto (Model / Host)")),
            new FormatChoice(Optional.of(CubismMocFormat.V5_03_00), formatDisplayName(CubismMocFormat.V5_03_00)),
            new FormatChoice(Optional.of(CubismMocFormat.V5_00_00), formatDisplayName(CubismMocFormat.V5_00_00)),
            new FormatChoice(Optional.of(CubismMocFormat.V4_02_00), formatDisplayName(CubismMocFormat.V4_02_00)),
            new FormatChoice(Optional.of(CubismMocFormat.V4_00_00), formatDisplayName(CubismMocFormat.V4_00_00))
        });
        this.mocTrialCheck = new JCheckBox(text("preflight.moc-trial", "In-memory MOC3 trial"), false);
        this.mocTrialCheck.setOpaque(false);

        this.filterLabel = label(text("preflight.stage-filter", "Stage:"), Font.PLAIN);
        final List<StageFilterChoice> filterChoices = new ArrayList<>();
        filterChoices.add(new StageFilterChoice(null, text("preflight.stage.all", "All Stages")));
        for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
            filterChoices.add(new StageFilterChoice(stage, stageDisplayName(stage)));
        }
        this.stageFilterCombo = new JComboBox<>(filterChoices.toArray(new StageFilterChoice[0]));
        this.stageFilterCombo.addActionListener(e -> applyStageFilter());

        this.runButton = new JButton(text("preflight.run", "Run Preflight"));
        this.runButton.addActionListener(e -> this.onRun.accept(currentOptions()));

        this.cancelButton = new JButton(text("preflight.cancel", "Cancel"));
        this.cancelButton.setEnabled(false);
        this.cancelButton.addActionListener(e -> this.onCancel.run());

        toolbarPanel.add(formatLabel);
        toolbarPanel.add(formatCombo);
        toolbarPanel.add(mocTrialCheck);
        toolbarPanel.add(filterLabel);
        toolbarPanel.add(stageFilterCombo);
        toolbarPanel.add(runButton);
        toolbarPanel.add(cancelButton);

        // --- Decision banner + 10-stage pill grid ---
        this.summaryPanel = new JPanel(new BorderLayout(8, 8));

        final JPanel bannerRow = new JPanel(new BorderLayout(10, 0));
        bannerRow.setOpaque(false);

        this.decisionBadge = new JLabel(text("preflight.status.idle", "IDLE"), SwingConstants.CENTER);
        this.decisionBadge.setOpaque(true);
        this.decisionBadge.setFont(decisionBadge.getFont().deriveFont(Font.BOLD, 12f));
        this.decisionBadge.setPreferredSize(new Dimension(110, 26));

        this.summaryLabel = label(
                text("preflight.summary.idle", "Click Run Preflight to inspect the active model without side effects."),
                Font.PLAIN);

        bannerRow.add(decisionBadge, BorderLayout.WEST);
        bannerRow.add(summaryLabel, BorderLayout.CENTER);

        final JPanel stageGrid = new JPanel(new GridLayout(2, 5, 6, 6));
        stageGrid.setOpaque(false);
        final String idleStatus = text("preflight.pill.idle", "-");
        for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
            final JButton pill = new JButton(formatPillText(stage, idleStatus));
            pill.setOpaque(true);
            pill.setFocusPainted(false);
            pill.setFont(pill.getFont().deriveFont(Font.BOLD, 11f));
            pill.addActionListener(e -> selectStageFilter(stage));
            stagePills.put(stage, pill);
            stagePillTones.put(stage, StagePillTone.IDLE);
            stageGrid.add(pill);
        }

        summaryPanel.add(bannerRow, BorderLayout.NORTH);
        summaryPanel.add(stageGrid, BorderLayout.CENTER);

        topContainer.add(toolbarPanel, BorderLayout.NORTH);
        topContainer.add(summaryPanel, BorderLayout.CENTER);

        // --- Center issues table + empty state card ---
        this.tableModel = new IssuesTableModel(this);
        this.issuesTable = new JTable(tableModel);
        this.issuesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        this.issuesTable.setRowHeight(24);
        this.issuesTable.setFillsViewportHeight(true);
        this.issuesTable.getColumnModel().getColumn(0).setPreferredWidth(84);
        this.issuesTable.getColumnModel().getColumn(1).setPreferredWidth(100);
        this.issuesTable.getColumnModel().getColumn(2).setPreferredWidth(160);
        this.issuesTable.getColumnModel().getColumn(3).setPreferredWidth(210);
        this.issuesTable.getColumnModel().getColumn(4).setPreferredWidth(380);
        this.issuesTable.getColumnModel().getColumn(0).setCellRenderer(new SeverityCellRenderer(this));
        this.issuesTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateSelectedIssueDetail();
            }
        });
        this.issuesTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent e) {
                if (e.getClickCount() == 2) {
                    locateSelectedIssue();
                }
            }
        });

        this.tableScroll = new JScrollPane(issuesTable);

        this.emptyStatePanel = new JPanel(new GridBagLayout());
        final JPanel emptyContent = new JPanel();
        emptyContent.setOpaque(false);
        emptyContent.setLayout(new BoxLayout(emptyContent, BoxLayout.Y_AXIS));

        this.emptyStateTitleLabel = new JLabel("", SwingConstants.CENTER);
        this.emptyStateTitleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        this.emptyStateTitleLabel.setFont(emptyStateTitleLabel.getFont().deriveFont(Font.BOLD, 14f));

        this.emptyStateHintLabel = new JLabel("", SwingConstants.CENTER);
        this.emptyStateHintLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        this.emptyStateHintLabel.setFont(emptyStateHintLabel.getFont().deriveFont(Font.PLAIN, 12f));

        this.resetFilterButton = new JButton(text("preflight.empty.show-all", "Show All Stages"));
        this.resetFilterButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        this.resetFilterButton.setVisible(false);
        this.resetFilterButton.addActionListener(e -> stageFilterCombo.setSelectedIndex(0));

        emptyContent.add(emptyStateTitleLabel);
        emptyContent.add(Box.createVerticalStrut(6));
        emptyContent.add(emptyStateHintLabel);
        emptyContent.add(Box.createVerticalStrut(12));
        emptyContent.add(resetFilterButton);
        this.emptyStatePanel.add(emptyContent);

        this.centerCardLayout = new CardLayout();
        this.centerCardsPanel = new JPanel(centerCardLayout);
        this.centerCardsPanel.setOpaque(false);
        this.centerCardsPanel.add(tableScroll, CARD_TABLE);
        this.centerCardsPanel.add(emptyStatePanel, CARD_EMPTY);

        // --- Bottom detail + locate action ---
        this.bottomPanel = new JPanel(new BorderLayout(8, 6));

        this.detailArea = new JTextArea(4, 60);
        this.detailArea.setEditable(false);
        this.detailArea.setLineWrap(true);
        this.detailArea.setWrapStyleWord(true);
        this.detailArea.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        this.detailArea.setText(text("preflight.detail.empty", "Select an issue to inspect remediation details."));

        this.detailScroll = new JScrollPane(detailArea);

        final JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        this.statusLabel =
                label(text("preflight.status.ready-to-run", "Zero side effects: read-only inspection."), Font.PLAIN);
        this.locateButton = new JButton(text("preflight.locate", "Locate in Model"));
        this.locateButton.setEnabled(false);
        this.locateButton.setToolTipText(
                text("preflight.locate.tooltip.no-selection", "Select an issue to locate its target in the model."));
        this.locateButton.addActionListener(e -> locateSelectedIssue());

        actionRow.add(statusLabel, BorderLayout.CENTER);
        actionRow.add(locateButton, BorderLayout.EAST);

        bottomPanel.add(detailScroll, BorderLayout.CENTER);
        bottomPanel.add(actionRow, BorderLayout.SOUTH);

        rootPanel.add(topContainer, BorderLayout.NORTH);
        rootPanel.add(centerCardsPanel, BorderLayout.CENTER);
        rootPanel.add(bottomPanel, BorderLayout.SOUTH);

        this.lookAndFeelListener = event -> {
            if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
                if (SwingUtilities.isEventDispatchThread()) {
                    applyTheme();
                } else {
                    SwingUtilities.invokeLater(this::applyTheme);
                }
            }
        };
        UIManager.addPropertyChangeListener(this.lookAndFeelListener);
        this.listenerRegistered = true;

        showEmptyState(
                text("preflight.empty.idle.title", "No preflight results yet"),
                text(
                        "preflight.empty.idle.hint",
                        "Click Run Preflight to inspect the active model without side effects."),
                false);
        applyTheme();

        this.frame.setContentPane(rootPanel);
        this.frame.pack();
    }

    /**
     * Creates a new preflight window using {@link TurboismWindowFactory}, returning {@code null}
     * in headless environments where AWT frames cannot be created.
     *
     * @param localization localization bundle for UI strings
     * @param onRun callback invoked when running preflight
     * @param onCancel callback invoked when canceling preflight
     * @param onLocate callback invoked when locating an issue
     * @param onClosed callback invoked when the window closes
     * @return the created window, or {@code null} when headless
     */
    public static ExportPreflightWindow createOrNull(
            final PluginLocalization localization,
            final Consumer<RuntimeExportPreflightOptions> onRun,
            final Runnable onCancel,
            final Consumer<RuntimeExportPreflightIssue> onLocate,
            final Runnable onClosed) {
        final String title =
                localization == null ? "Cubism Export Preflight" : localization.text("action.export-preflight.title");
        final JFrame frame = TurboismWindowFactory.frame(title);
        if (frame == null) {
            return null;
        }
        return new ExportPreflightWindow(frame, localization, onRun, onCancel, onLocate, onClosed);
    }

    /**
     * Returns the underlying Swing frame.
     * @return the window frame
     */
    public JFrame frame() {
        return frame;
    }

    /** Shows the window if hidden and brings it to the front. */
    public void showAndFocus() {
        if (!frame.isVisible()) {
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        }
        frame.toFront();
        frame.requestFocus();
    }

    /** Unregisters listeners and disposes the window frame. */
    public void dispose() {
        unregisterLookAndFeelListener();
        frame.dispose();
    }

    private void unregisterLookAndFeelListener() {
        if (listenerRegistered) {
            listenerRegistered = false;
            UIManager.removePropertyChangeListener(lookAndFeelListener);
        }
    }

    /** Reapplies theme colors to all window components. */
    public void applyTheme() {
        final boolean dark = TurboismThemeTokens.isDark();
        final Color surfaceBg = TurboismThemeTokens.surfaceBackground(dark);
        final Color cardBg = TurboismThemeTokens.cardBackground(dark);
        final Color cardSubtleBg = TurboismThemeTokens.cardSubtleBackground(dark);
        final Color inputBg = TurboismThemeTokens.inputBackground(dark);
        final Color border = TurboismThemeTokens.borderColor(dark);
        final Color textPrimary = TurboismThemeTokens.textPrimary(dark);
        final Color textMuted = TurboismThemeTokens.textMuted(dark);

        rootPanel.setBackground(surfaceBg);

        toolbarPanel.setBackground(cardBg);
        toolbarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(4, 8, 4, 8)));

        formatLabel.setForeground(textMuted);
        filterLabel.setForeground(textMuted);
        mocTrialCheck.setForeground(textPrimary);

        summaryPanel.setBackground(cardBg);
        summaryPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        summaryLabel.setForeground(textPrimary);

        applyDecisionBadgeTheme(dark);
        for (final Map.Entry<RuntimeExportPreflightStage, JButton> entry : stagePills.entrySet()) {
            final StagePillTone tone = stagePillTones.getOrDefault(entry.getKey(), StagePillTone.IDLE);
            applyStagePillTheme(entry.getValue(), tone, dark);
        }

        issuesTable.setBackground(cardBg);
        issuesTable.setForeground(textPrimary);
        issuesTable.setGridColor(border);
        if (issuesTable.getTableHeader() != null) {
            issuesTable.getTableHeader().setBackground(cardSubtleBg);
            issuesTable.getTableHeader().setForeground(textPrimary);
            issuesTable.getTableHeader().repaint();
        }
        tableScroll.getViewport().setBackground(cardBg);
        tableScroll.setBorder(BorderFactory.createLineBorder(border));

        emptyStatePanel.setBackground(cardBg);
        emptyStatePanel.setBorder(BorderFactory.createLineBorder(border));
        emptyStateTitleLabel.setForeground(textPrimary);
        emptyStateHintLabel.setForeground(textMuted);

        bottomPanel.setBackground(cardBg);
        bottomPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        detailArea.setBackground(inputBg);
        detailArea.setForeground(textPrimary);
        detailArea.setCaretColor(textPrimary);
        detailScroll.getViewport().setBackground(inputBg);
        detailScroll.setBorder(BorderFactory.createLineBorder(border));
        statusLabel.setForeground(textMuted);

        issuesTable.repaint();
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    private void applyDecisionBadgeTheme(final boolean dark) {
        switch (decisionBadgeState) {
            case RUNNING -> applyBannerStyle(decisionBadge, TurboismThemeTokens.infoBanner(dark), 3, 11);
            case READY -> applyBannerStyle(decisionBadge, TurboismThemeTokens.successBanner(dark), 3, 11);
            case BLOCKED, ERROR -> applyBannerStyle(decisionBadge, TurboismThemeTokens.errorBanner(dark), 3, 11);
            case IDLE -> {
                decisionBadge.setBackground(TurboismThemeTokens.cardSubtleBackground(dark));
                decisionBadge.setForeground(TurboismThemeTokens.textMuted(dark));
                decisionBadge.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(TurboismThemeTokens.borderColor(dark)),
                        BorderFactory.createEmptyBorder(3, 11, 3, 11)));
            }
        }
    }

    private static void applyStagePillTheme(final JButton pill, final StagePillTone tone, final boolean dark) {
        switch (tone) {
            case PASSED -> applyBannerStyle(pill, TurboismThemeTokens.successBanner(dark), 4, 6);
            case WARNING -> applyBannerStyle(pill, TurboismThemeTokens.warningBanner(dark), 4, 6);
            case BLOCKED -> applyBannerStyle(pill, TurboismThemeTokens.errorBanner(dark), 4, 6);
            case IDLE, SKIPPED -> {
                pill.setBackground(TurboismThemeTokens.cardSubtleBackground(dark));
                pill.setForeground(TurboismThemeTokens.textMuted(dark));
                pill.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(TurboismThemeTokens.borderColor(dark)),
                        BorderFactory.createEmptyBorder(4, 6, 4, 6)));
            }
        }
    }

    private static void applyBannerStyle(
            final javax.swing.JComponent component,
            final TurboismThemeTokens.BannerColors banner,
            final int verticalPadding,
            final int horizontalPadding) {
        component.setBackground(banner.background());
        component.setForeground(banner.foreground());
        component.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(banner.border()),
                BorderFactory.createEmptyBorder(
                        verticalPadding, horizontalPadding, verticalPadding, horizontalPadding)));
    }

    /**
     * Builds the currently selected preflight options from toolbar controls.
     * @return the selected preflight options
     */
    public RuntimeExportPreflightOptions currentOptions() {
        final FormatChoice formatChoice = (FormatChoice) formatCombo.getSelectedItem();
        final Optional<CubismMocFormat> targetFormat = formatChoice == null ? Optional.empty() : formatChoice.format();
        return RuntimeExportPreflightOptions.defaults()
                .withTargetFormat(targetFormat)
                .withRunInMemoryMocTrial(mocTrialCheck.isSelected());
    }

    /**
     * Updates controls and status indicators for running or idle state.
     * @param running {@code true} while a preflight run is active
     */
    public void setRunningState(final boolean running) {
        runButton.setEnabled(!running);
        cancelButton.setEnabled(running);
        if (running) {
            decisionBadgeState = DecisionBadgeState.RUNNING;
            decisionBadge.setText(text("preflight.status.running", "RUNNING"));
            applyDecisionBadgeTheme(TurboismThemeTokens.isDark());
            summaryLabel.setText(text("preflight.summary.running", "Evaluating 10 runtime export stages..."));
            statusLabel.setText(text("preflight.status.running-detail", "Running read-only preflight check..."));
        }
    }

    /**
     * Displays an error state with the given message.
     * @param message error message to display
     */
    public void setErrorState(final String message) {
        runButton.setEnabled(true);
        cancelButton.setEnabled(false);
        decisionBadgeState = DecisionBadgeState.ERROR;
        decisionBadge.setText(text("preflight.status.error", "ERROR"));
        applyDecisionBadgeTheme(TurboismThemeTokens.isDark());
        summaryLabel.setText(message == null ? "" : message);
        statusLabel.setText(message == null ? "" : message);
    }

    /**
     * Updates the footer status line message.
     * @param message status message to display
     */
    public void setStatusMessage(final String message) {
        statusLabel.setText(message == null ? "" : message);
    }

    /**
     * Renders a completed preflight report in the window.
     * @param report preflight report to display
     */
    public void applyReport(final RuntimeExportPreflightReport report) {
        Objects.requireNonNull(report, "report");
        this.latestReport = report;
        runButton.setEnabled(true);
        cancelButton.setEnabled(false);

        final boolean dark = TurboismThemeTokens.isDark();
        final boolean ready = report.decision() == RuntimeExportPreflightDecision.READY;
        decisionBadgeState = ready ? DecisionBadgeState.READY : DecisionBadgeState.BLOCKED;
        decisionBadge.setText(
                ready ? text("preflight.decision.ready", "READY") : text("preflight.decision.blocked", "BLOCKED"));
        applyDecisionBadgeTheme(dark);

        final String truncatedSuffix = report.truncated()
                ? " "
                        + format(
                                "preflight.summary.truncated",
                                "(showing {0} of {1})",
                                report.issues().size(),
                                report.totalIssueCount())
                : "";
        summaryLabel.setText(format(
                "preflight.summary.report",
                "Target: {0}  |  Errors: {1}  |  Warnings: {2}  |  Snapshot: {3}{4}",
                formatDisplayName(report.targetFormat()),
                report.errorCount(),
                report.warningCount(),
                report.sourceSnapshotId(),
                truncatedSuffix));

        for (final RuntimeExportPreflightStageSummary summary : report.stages()) {
            final JButton pill = stagePills.get(summary.stage());
            if (pill == null) {
                continue;
            }
            final String statusTag;
            final StagePillTone tone;
            if (summary.status() == RuntimeExportPreflightStageStatus.BLOCKED) {
                statusTag = format("preflight.pill.errors", "{0} err", summary.errorCount());
                tone = StagePillTone.BLOCKED;
            } else if (summary.status() == RuntimeExportPreflightStageStatus.SKIPPED) {
                statusTag = text("preflight.pill.skipped", "skip");
                tone = StagePillTone.SKIPPED;
            } else if (summary.warningCount() > 0) {
                statusTag = format("preflight.pill.warnings", "{0} warn", summary.warningCount());
                tone = StagePillTone.WARNING;
            } else {
                statusTag = text("preflight.pill.ok", "OK");
                tone = StagePillTone.PASSED;
            }
            stagePillTones.put(summary.stage(), tone);
            pill.setText(formatPillText(summary.stage(), statusTag));
            applyStagePillTheme(pill, tone, dark);
            pill.setToolTipText(summary.summary());
        }

        applyStageFilter();
        statusLabel.setText(
                ready
                        ? text("preflight.status.ready", "Preflight passed: model is ready for runtime export.")
                        : text("preflight.status.blocked", "Preflight blocked: resolve errors before exporting."));
    }

    private void selectStageFilter(final RuntimeExportPreflightStage stage) {
        for (int i = 0; i < stageFilterCombo.getItemCount(); i++) {
            final StageFilterChoice choice = stageFilterCombo.getItemAt(i);
            if (choice.stage() == stage) {
                stageFilterCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    private void applyStageFilter() {
        if (latestReport == null) {
            tableModel.setIssues(List.of());
            showEmptyState(
                    text("preflight.empty.idle.title", "No preflight results yet"),
                    text(
                            "preflight.empty.idle.hint",
                            "Click Run Preflight to inspect the active model without side effects."),
                    false);
            updateSelectedIssueDetail();
            return;
        }
        final StageFilterChoice selected = (StageFilterChoice) stageFilterCombo.getSelectedItem();
        final RuntimeExportPreflightStage filter = selected == null ? null : selected.stage();
        final List<RuntimeExportPreflightIssue> filtered = filter == null
                ? latestReport.issues()
                : latestReport.issues().stream()
                        .filter(i -> i.stage() == filter)
                        .toList();
        tableModel.setIssues(filtered);
        if (!filtered.isEmpty()) {
            centerCardLayout.show(centerCardsPanel, CARD_TABLE);
            issuesTable.setRowSelectionInterval(0, 0);
        } else if (latestReport.issues().isEmpty()) {
            showEmptyState(
                    text("preflight.empty.passed.title", "No export issues found"),
                    text(
                            "preflight.empty.passed.hint",
                            "All checked runtime export stages passed without errors or warnings."),
                    false);
        } else {
            final String stageLabel =
                    filter == null ? text("preflight.stage.all", "All Stages") : stageDisplayName(filter);
            showEmptyState(
                    text("preflight.empty.filtered.title", "No issues in this stage"),
                    format(
                            "preflight.empty.filtered.hint",
                            "No findings match the selected stage filter ({0}).",
                            stageLabel),
                    true);
        }
        updateSelectedIssueDetail();
    }

    private void showEmptyState(final String title, final String hint, final boolean showResetButton) {
        emptyStateTitleLabel.setText(title);
        emptyStateHintLabel.setText(hint);
        resetFilterButton.setVisible(showResetButton);
        centerCardLayout.show(centerCardsPanel, CARD_EMPTY);
    }

    private void updateSelectedIssueDetail() {
        final int row = issuesTable.getSelectedRow();
        if (row < 0 || row >= tableModel.getRowCount()) {
            detailArea.setText(text("preflight.detail.empty", "Select an issue to inspect remediation details."));
            locateButton.setEnabled(false);
            locateButton.setToolTipText(text(
                    "preflight.locate.tooltip.no-selection", "Select an issue to locate its target in the model."));
            return;
        }
        final RuntimeExportPreflightIssue issue = tableModel.issueAt(row);
        final StringBuilder objectDesc = new StringBuilder();
        final String kindLabel = objectKindDisplayName(issue.objectKind());
        if (!kindLabel.isBlank()) {
            objectDesc.append(kindLabel);
        }
        if (!issue.objectId().isBlank()) {
            if (!objectDesc.isEmpty()) {
                objectDesc.append(' ');
            }
            objectDesc.append(issue.objectId());
        }
        if (!issue.objectName().isBlank() && !issue.objectName().equals(issue.objectId())) {
            objectDesc.append(" (").append(issue.objectName()).append(')');
        }

        final StringBuilder sb = new StringBuilder();
        sb.append('[')
                .append(severityDisplayName(issue.severity()))
                .append("] ")
                .append(issue.code())
                .append(" (")
                .append(stageDisplayName(issue.stage()))
                .append(")\n");
        sb.append(format("preflight.detail.object", "Object: {0}", objectDesc.toString()));
        sb.append('\n').append(format("preflight.detail.message", "Message: {0}", issue.message()));
        if (!issue.suggestion().isBlank()) {
            sb.append('\n').append(format("preflight.detail.suggestion", "Suggestion: {0}", issue.suggestion()));
        }
        detailArea.setText(sb.toString());
        detailArea.setCaretPosition(0);

        final boolean locatable = isLocatable(issue);
        locateButton.setEnabled(locatable);
        if (locatable) {
            locateButton.setToolTipText(
                    text("preflight.locate.tooltip.ready", "Select this ArtMesh in the active Cubism model."));
        } else {
            locateButton.setToolTipText(format(
                    "preflight.locate.tooltip.not-locatable",
                    "Locating in the model is only supported for ArtMesh objects (current: {0}).",
                    kindLabel.isBlank() ? issue.objectKind() : kindLabel));
        }
    }

    private void locateSelectedIssue() {
        final int row = issuesTable.getSelectedRow();
        if (row >= 0 && row < tableModel.getRowCount()) {
            final RuntimeExportPreflightIssue issue = tableModel.issueAt(row);
            if (isLocatable(issue)) {
                onLocate.accept(issue);
            }
        }
    }

    /**
     * Checks whether the given issue can be located in the active model.
     * @param issue preflight issue to check
     * @return {@code true} if the issue references a locatable ArtMesh
     */
    public static boolean isLocatable(final RuntimeExportPreflightIssue issue) {
        if (issue == null) {
            return false;
        }
        return "art_mesh".equals(issue.objectKind()) && !issue.objectId().isBlank();
    }

    private String formatPillText(final RuntimeExportPreflightStage stage, final String statusTag) {
        return format("preflight.pill.format", "{0}: {1}", stageDisplayName(stage), statusTag);
    }

    /**
     * Returns the localized display label for a MOC format.
     * @param format target MOC format, or {@code null} for auto
     * @return display label
     */
    public String formatDisplayName(final CubismMocFormat format) {
        if (format == null) {
            return text("preflight.format.auto", "Auto (Model / Host)");
        }
        return switch (format) {
            case V3_00_00 -> text("preflight.format.v30", "Cubism 3.0");
            case V3_03_00 -> text("preflight.format.v33", "Cubism 3.3");
            case V4_00_00 -> text("preflight.format.v40", "Cubism 4.0");
            case V4_02_00 -> text("preflight.format.v42", "Cubism 4.2");
            case V5_00_00 -> text("preflight.format.v50", "Cubism 5.0");
            case V5_03_00 -> text("preflight.format.v53", "Cubism 5.3");
        };
    }

    /**
     * Returns the localized display label for a preflight stage.
     * @param stage preflight stage, or {@code null} for all stages
     * @return display label
     */
    public String stageDisplayName(final RuntimeExportPreflightStage stage) {
        if (stage == null) {
            return text("preflight.stage.all", "All Stages");
        }
        return switch (stage) {
            case MOC3 -> text("preflight.stage.moc3", "MOC3");
            case TEXTURES -> text("preflight.stage.textures", "Textures");
            case MOTION3 -> text("preflight.stage.motion3", "Motion");
            case EXP3 -> text("preflight.stage.exp3", "Expressions");
            case POSE3 -> text("preflight.stage.pose3", "Pose");
            case USERDATA3 -> text("preflight.stage.userdata3", "User Data");
            case FADE -> text("preflight.stage.fade", "Fade");
            case CDI3 -> text("preflight.stage.cdi3", "Display Info");
            case MODEL3 -> text("preflight.stage.model3", "Model3");
            case PHYSICS3 -> text("preflight.stage.physics3", "Physics");
        };
    }

    /**
     * Returns the localized display label for an issue severity.
     * @param severity issue severity
     * @return display label
     */
    public String severityDisplayName(final RuntimeExportPreflightSeverity severity) {
        if (severity == null) {
            return "";
        }
        return switch (severity) {
            case ERROR -> text("preflight.severity.error", "Error");
            case WARNING -> text("preflight.severity.warning", "Warning");
            case INFO -> text("preflight.severity.info", "Info");
        };
    }

    /**
     * Returns the localized display label for a model object kind.
     * @param objectKind raw object kind identifier
     * @return display label
     */
    public String objectKindDisplayName(final String objectKind) {
        if (objectKind == null || objectKind.isBlank()) {
            return "";
        }
        final String normalized = objectKind.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "art_mesh" -> text("preflight.object-kind.art_mesh", "ArtMesh");
            case "deformer" -> text("preflight.object-kind.deformer", "Deformer");
            case "part" -> text("preflight.object-kind.part", "Part");
            case "parameter" -> text("preflight.object-kind.parameter", "Parameter");
            case "parameter_group" -> text("preflight.object-kind.parameter_group", "Parameter Group");
            case "glue" -> text("preflight.object-kind.glue", "Glue");
            case "texture_atlas" -> text("preflight.object-kind.texture_atlas", "Texture Atlas");
            case "animation_scene" -> text("preflight.object-kind.animation_scene", "Motion Scene");
            case "animation_attribute" -> text("preflight.object-kind.animation_attribute", "Motion Attribute");
            case "expression" -> text("preflight.object-kind.expression", "Expression");
            case "pose_group" -> text("preflight.object-kind.pose_group", "Pose Group");
            case "userdata" -> text("preflight.object-kind.userdata", "User Data");
            case "hit_area" -> text("preflight.object-kind.hit_area", "Hit Area");
            case "model" -> text("preflight.object-kind.model", "Model");
            case "physics_group" -> text("preflight.object-kind.physics_group", "Physics Group");
            default -> objectKind;
        };
    }

    private String text(final String key, final String fallback) {
        if (localization == null || localization == PluginLocalization.unavailable()) {
            return fallback;
        }
        final String resolved = localization.text(key);
        return resolved == null || resolved.isBlank() || resolved.equals(key) || isMissingMarker(resolved, key)
                ? fallback
                : resolved;
    }

    private String format(final String key, final String fallbackPattern, final Object... args) {
        if (localization != null && localization != PluginLocalization.unavailable()) {
            final String resolved = localization.format(key, args);
            if (resolved != null && !resolved.isBlank() && !resolved.equals(key) && !isMissingMarker(resolved, key)) {
                return resolved;
            }
        }
        return MessageFormat.format(fallbackPattern, args);
    }

    private static boolean isMissingMarker(final String resolved, final String key) {
        return resolved.equals("??" + key + "??") || resolved.equals("!" + key + "!");
    }

    private static JLabel label(final String text, final int style) {
        final JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(style, 12f));
        return l;
    }

    private record FormatChoice(Optional<CubismMocFormat> format, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record StageFilterChoice(RuntimeExportPreflightStage stage, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class IssuesTableModel extends AbstractTableModel {
        private final ExportPreflightWindow owner;
        private final String[] columns;
        private List<RuntimeExportPreflightIssue> rows = List.of();

        IssuesTableModel(final ExportPreflightWindow owner) {
            this.owner = owner;
            this.columns = new String[] {
                owner.text("preflight.col.severity", "Severity"),
                owner.text("preflight.col.stage", "Stage"),
                owner.text("preflight.col.object", "Object"),
                owner.text("preflight.col.code", "Code"),
                owner.text("preflight.col.message", "Message")
            };
        }

        void setIssues(final List<RuntimeExportPreflightIssue> issues) {
            this.rows = List.copyOf(issues);
            fireTableDataChanged();
        }

        RuntimeExportPreflightIssue issueAt(final int row) {
            return rows.get(row);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final RuntimeExportPreflightIssue issue = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> issue.severity();
                case 1 -> owner.stageDisplayName(issue.stage());
                case 2 -> issue.objectId().isBlank() ? issue.objectName() : issue.objectId();
                case 3 -> issue.code();
                case 4 -> issue.message();
                default -> "";
            };
        }
    }

    private static final class SeverityCellRenderer extends DefaultTableCellRenderer {
        private final ExportPreflightWindow owner;

        SeverityCellRenderer(final ExportPreflightWindow owner) {
            this.owner = owner;
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable table,
                final Object value,
                final boolean isSelected,
                final boolean hasFocus,
                final int row,
                final int column) {
            final Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setHorizontalAlignment(SwingConstants.CENTER);
            if (value instanceof RuntimeExportPreflightSeverity sev) {
                setText(owner.severityDisplayName(sev));
                if (!isSelected) {
                    final boolean dark = TurboismThemeTokens.isDark();
                    final TurboismThemeTokens.BannerColors banner =
                            switch (sev) {
                                case ERROR -> TurboismThemeTokens.errorBanner(dark);
                                case WARNING -> TurboismThemeTokens.warningBanner(dark);
                                case INFO -> TurboismThemeTokens.infoBanner(dark);
                            };
                    setForeground(banner.foreground());
                    setBackground(banner.background());
                }
            }
            return c;
        }
    }
}
