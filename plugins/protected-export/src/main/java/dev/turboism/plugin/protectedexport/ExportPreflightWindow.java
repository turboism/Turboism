package dev.turboism.plugin.protectedexport;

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
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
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
final class ExportPreflightWindow {

    private static final Color BG_SURFACE = new Color(0x1E2228);
    private static final Color BG_PANEL = new Color(0x262B33);
    private static final Color BG_HEADER = new Color(0x2F3540);
    private static final Color BORDER_SUBTLE = new Color(0x3B4350);
    private static final Color FG_PRIMARY = new Color(0xECEFF4);
    private static final Color FG_MUTED = new Color(0x9AA5B4);
    private static final Color COLOR_READY = new Color(0x2E7D32);
    private static final Color COLOR_BLOCKED = new Color(0xC62828);
    private static final Color COLOR_WARNING = new Color(0xC88719);
    private static final Color COLOR_RUNNING = new Color(0x1565C0);
    private static final Color COLOR_SKIPPED = new Color(0x4B5563);

    private final JFrame frame;
    private final JComboBox<FormatChoice> formatCombo;
    private final JCheckBox mocTrialCheck;
    private final JComboBox<StageFilterChoice> stageFilterCombo;
    private final JButton runButton;
    private final JButton cancelButton;
    private final JLabel decisionBadge;
    private final JLabel summaryLabel;
    private final Map<RuntimeExportPreflightStage, JButton> stagePills =
            new EnumMap<>(RuntimeExportPreflightStage.class);
    private final IssuesTableModel tableModel;
    private final JTable issuesTable;
    private final JTextArea detailArea;
    private final JButton locateButton;
    private final JLabel statusLabel;
    private final Consumer<RuntimeExportPreflightOptions> onRun;
    private final Runnable onCancel;
    private final Consumer<RuntimeExportPreflightIssue> onLocate;
    private final Runnable onClosed;
    private final PluginLocalization localization;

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
                onClosed.run();
            }
        });

        final JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(BG_SURFACE);
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        // --- Top toolbar + stage summary ---
        final JPanel topContainer = new JPanel(new BorderLayout(8, 8));
        topContainer.setOpaque(false);

        final JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        toolbar.setBackground(BG_PANEL);
        toolbar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SUBTLE), BorderFactory.createEmptyBorder(4, 8, 4, 8)));

        final JLabel formatLabel = label(text("preflight.target-format", "Target:"), FG_MUTED, Font.PLAIN);
        this.formatCombo = new JComboBox<>(new FormatChoice[] {
            new FormatChoice(Optional.empty(), text("preflight.format.auto", "Auto (Model / Host)")),
            new FormatChoice(Optional.of(CubismMocFormat.V5_03_00), "Cubism 5.3 (V5_03_00)"),
            new FormatChoice(Optional.of(CubismMocFormat.V5_00_00), "Cubism 5.0 (V5_00_00)"),
            new FormatChoice(Optional.of(CubismMocFormat.V4_02_00), "Cubism 4.2 (V4_02_00)"),
            new FormatChoice(Optional.of(CubismMocFormat.V4_00_00), "Cubism 4.0 (V4_00_00)")
        });
        this.mocTrialCheck = new JCheckBox(text("preflight.moc-trial", "In-memory MOC3 trial"), false);
        this.mocTrialCheck.setOpaque(false);
        this.mocTrialCheck.setForeground(FG_PRIMARY);

        final JLabel filterLabel = label(text("preflight.stage-filter", "Stage:"), FG_MUTED, Font.PLAIN);
        final List<StageFilterChoice> filterChoices = new ArrayList<>();
        filterChoices.add(new StageFilterChoice(null, text("preflight.stage.all", "All Stages")));
        for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
            filterChoices.add(new StageFilterChoice(stage, stage.id()));
        }
        this.stageFilterCombo = new JComboBox<>(filterChoices.toArray(new StageFilterChoice[0]));
        this.stageFilterCombo.addActionListener(e -> applyStageFilter());

        this.runButton = new JButton(text("preflight.run", "Run Preflight"));
        this.runButton.addActionListener(e -> this.onRun.accept(currentOptions()));

        this.cancelButton = new JButton(text("preflight.cancel", "Cancel"));
        this.cancelButton.setEnabled(false);
        this.cancelButton.addActionListener(e -> this.onCancel.run());

        toolbar.add(formatLabel);
        toolbar.add(formatCombo);
        toolbar.add(mocTrialCheck);
        toolbar.add(filterLabel);
        toolbar.add(stageFilterCombo);
        toolbar.add(runButton);
        toolbar.add(cancelButton);

        // --- Decision banner + 10-stage pill grid ---
        final JPanel summaryPanel = new JPanel(new BorderLayout(8, 8));
        summaryPanel.setBackground(BG_PANEL);
        summaryPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SUBTLE), BorderFactory.createEmptyBorder(8, 10, 8, 10)));

        final JPanel bannerRow = new JPanel(new BorderLayout(10, 0));
        bannerRow.setOpaque(false);

        this.decisionBadge = new JLabel(text("preflight.status.idle", "IDLE"), SwingConstants.CENTER);
        this.decisionBadge.setOpaque(true);
        this.decisionBadge.setBackground(COLOR_SKIPPED);
        this.decisionBadge.setForeground(Color.WHITE);
        this.decisionBadge.setFont(decisionBadge.getFont().deriveFont(Font.BOLD, 12f));
        this.decisionBadge.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        this.decisionBadge.setPreferredSize(new Dimension(110, 26));

        this.summaryLabel = label(
                text("preflight.summary.idle", "Click Run Preflight to inspect the active model without side effects."),
                FG_PRIMARY,
                Font.PLAIN);

        bannerRow.add(decisionBadge, BorderLayout.WEST);
        bannerRow.add(summaryLabel, BorderLayout.CENTER);

        final JPanel stageGrid = new JPanel(new GridLayout(2, 5, 6, 6));
        stageGrid.setOpaque(false);
        for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
            final JButton pill = new JButton(stage.id() + " : -");
            pill.setOpaque(true);
            pill.setFocusPainted(false);
            pill.setBackground(BG_HEADER);
            pill.setForeground(FG_PRIMARY);
            pill.setFont(pill.getFont().deriveFont(Font.BOLD, 11f));
            pill.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(BORDER_SUBTLE), BorderFactory.createEmptyBorder(4, 6, 4, 6)));
            pill.addActionListener(e -> selectStageFilter(stage));
            stagePills.put(stage, pill);
            stageGrid.add(pill);
        }

        summaryPanel.add(bannerRow, BorderLayout.NORTH);
        summaryPanel.add(stageGrid, BorderLayout.CENTER);

        topContainer.add(toolbar, BorderLayout.NORTH);
        topContainer.add(summaryPanel, BorderLayout.CENTER);

        // --- Center issues table ---
        this.tableModel = new IssuesTableModel(localization);
        this.issuesTable = new JTable(tableModel);
        this.issuesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        this.issuesTable.setRowHeight(24);
        this.issuesTable.setFillsViewportHeight(true);
        this.issuesTable.setBackground(BG_PANEL);
        this.issuesTable.setForeground(FG_PRIMARY);
        this.issuesTable.setGridColor(BORDER_SUBTLE);
        this.issuesTable.getTableHeader().setBackground(BG_HEADER);
        this.issuesTable.getTableHeader().setForeground(FG_PRIMARY);
        this.issuesTable.getColumnModel().getColumn(0).setPreferredWidth(80);
        this.issuesTable.getColumnModel().getColumn(1).setPreferredWidth(90);
        this.issuesTable.getColumnModel().getColumn(2).setPreferredWidth(160);
        this.issuesTable.getColumnModel().getColumn(3).setPreferredWidth(210);
        this.issuesTable.getColumnModel().getColumn(4).setPreferredWidth(380);
        this.issuesTable.getColumnModel().getColumn(0).setCellRenderer(new SeverityCellRenderer());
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

        final JScrollPane tableScroll = new JScrollPane(issuesTable);
        tableScroll.getViewport().setBackground(BG_PANEL);
        tableScroll.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE));

        // --- Bottom detail + locate action ---
        final JPanel bottomPanel = new JPanel(new BorderLayout(8, 6));
        bottomPanel.setBackground(BG_PANEL);
        bottomPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SUBTLE), BorderFactory.createEmptyBorder(8, 10, 8, 10)));

        this.detailArea = new JTextArea(4, 60);
        this.detailArea.setEditable(false);
        this.detailArea.setLineWrap(true);
        this.detailArea.setWrapStyleWord(true);
        this.detailArea.setBackground(BG_SURFACE);
        this.detailArea.setForeground(FG_PRIMARY);
        this.detailArea.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        this.detailArea.setText(text("preflight.detail.empty", "Select an issue to inspect remediation details."));

        final JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        this.statusLabel = label(
                text("preflight.status.ready-to-run", "Zero side effects: read-only inspection."),
                FG_MUTED,
                Font.PLAIN);
        this.locateButton = new JButton(text("preflight.locate", "Locate in Model"));
        this.locateButton.setEnabled(false);
        this.locateButton.addActionListener(e -> locateSelectedIssue());

        actionRow.add(statusLabel, BorderLayout.CENTER);
        actionRow.add(locateButton, BorderLayout.EAST);

        bottomPanel.add(new JScrollPane(detailArea), BorderLayout.CENTER);
        bottomPanel.add(actionRow, BorderLayout.SOUTH);

        root.add(topContainer, BorderLayout.NORTH);
        root.add(tableScroll, BorderLayout.CENTER);
        root.add(bottomPanel, BorderLayout.SOUTH);

        this.frame.setContentPane(root);
        this.frame.pack();
    }

    /**
     * Creates a new preflight window using {@link TurboismWindowFactory}, returning {@code null}
     * in headless environments where AWT frames cannot be created.
     */
    static ExportPreflightWindow createOrNull(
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

    JFrame frame() {
        return frame;
    }

    void showAndFocus() {
        if (!frame.isVisible()) {
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        }
        frame.toFront();
        frame.requestFocus();
    }

    void dispose() {
        frame.dispose();
    }

    RuntimeExportPreflightOptions currentOptions() {
        final FormatChoice formatChoice = (FormatChoice) formatCombo.getSelectedItem();
        final Optional<CubismMocFormat> targetFormat = formatChoice == null ? Optional.empty() : formatChoice.format();
        return RuntimeExportPreflightOptions.defaults()
                .withTargetFormat(targetFormat)
                .withRunInMemoryMocTrial(mocTrialCheck.isSelected());
    }

    void setRunningState(final boolean running) {
        runButton.setEnabled(!running);
        cancelButton.setEnabled(running);
        if (running) {
            decisionBadge.setText(text("preflight.status.running", "RUNNING"));
            decisionBadge.setBackground(COLOR_RUNNING);
            summaryLabel.setText(text("preflight.summary.running", "Evaluating 10 runtime export stages..."));
            statusLabel.setText(text("preflight.status.running-detail", "Running read-only preflight check..."));
        }
    }

    void setErrorState(final String message) {
        runButton.setEnabled(true);
        cancelButton.setEnabled(false);
        decisionBadge.setText(text("preflight.status.error", "ERROR"));
        decisionBadge.setBackground(COLOR_BLOCKED);
        summaryLabel.setText(message == null ? "" : message);
        statusLabel.setText(message == null ? "" : message);
    }

    void setStatusMessage(final String message) {
        statusLabel.setText(message == null ? "" : message);
    }

    void applyReport(final RuntimeExportPreflightReport report) {
        Objects.requireNonNull(report, "report");
        this.latestReport = report;
        runButton.setEnabled(true);
        cancelButton.setEnabled(false);

        final boolean ready = report.decision() == RuntimeExportPreflightDecision.READY;
        decisionBadge.setText(
                ready ? text("preflight.decision.ready", "READY") : text("preflight.decision.blocked", "BLOCKED"));
        decisionBadge.setBackground(ready ? COLOR_READY : COLOR_BLOCKED);

        final String truncatedSuffix = report.truncated()
                ? " (showing " + report.issues().size() + " of " + report.totalIssueCount() + ")"
                : "";
        summaryLabel.setText(String.format(
                "Target: %s  |  Errors: %d  |  Warnings: %d  |  Snapshot: %s%s",
                report.targetFormat().name(),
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
            final Color bg;
            if (summary.status() == RuntimeExportPreflightStageStatus.BLOCKED) {
                statusTag = summary.errorCount() + " err";
                bg = COLOR_BLOCKED;
            } else if (summary.status() == RuntimeExportPreflightStageStatus.SKIPPED) {
                statusTag = "skip";
                bg = COLOR_SKIPPED;
            } else if (summary.warningCount() > 0) {
                statusTag = summary.warningCount() + " warn";
                bg = COLOR_WARNING;
            } else {
                statusTag = "OK";
                bg = COLOR_READY;
            }
            pill.setText(summary.stage().id() + " : " + statusTag);
            pill.setBackground(bg);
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
            issuesTable.setRowSelectionInterval(0, 0);
        }
        updateSelectedIssueDetail();
    }

    private void updateSelectedIssueDetail() {
        final int row = issuesTable.getSelectedRow();
        if (row < 0 || row >= tableModel.getRowCount()) {
            detailArea.setText(text("preflight.detail.empty", "Select an issue to inspect remediation details."));
            locateButton.setEnabled(false);
            return;
        }
        final RuntimeExportPreflightIssue issue = tableModel.issueAt(row);
        final StringBuilder sb = new StringBuilder();
        sb.append("[")
                .append(issue.severity().name())
                .append("] ")
                .append(issue.code())
                .append(" (")
                .append(issue.stage().id())
                .append(")\n");
        sb.append("Object: ").append(issue.objectKind()).append(" ").append(issue.objectId());
        if (!issue.objectName().isBlank() && !issue.objectName().equals(issue.objectId())) {
            sb.append(" (").append(issue.objectName()).append(")");
        }
        sb.append("\nMessage: ").append(issue.message());
        if (!issue.suggestion().isBlank()) {
            sb.append("\nSuggestion: ").append(issue.suggestion());
        }
        detailArea.setText(sb.toString());
        detailArea.setCaretPosition(0);
        locateButton.setEnabled(isLocatable(issue));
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

    static boolean isLocatable(final RuntimeExportPreflightIssue issue) {
        if (issue == null) {
            return false;
        }
        return "art_mesh".equals(issue.objectKind()) && !issue.objectId().isBlank();
    }

    private String text(final String key, final String fallback) {
        if (localization == null) {
            return fallback;
        }
        final String resolved = localization.text(key);
        return resolved == null || resolved.isBlank() || resolved.equals(key) ? fallback : resolved;
    }

    private static JLabel label(final String text, final Color color, final int style) {
        final JLabel l = new JLabel(text);
        l.setForeground(color);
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
        private final String[] columns;
        private List<RuntimeExportPreflightIssue> rows = List.of();

        IssuesTableModel(final PluginLocalization localization) {
            this.columns = new String[] {
                col(localization, "preflight.col.severity", "Severity"),
                col(localization, "preflight.col.stage", "Stage"),
                col(localization, "preflight.col.object", "Object"),
                col(localization, "preflight.col.code", "Code"),
                col(localization, "preflight.col.message", "Message")
            };
        }

        private static String col(final PluginLocalization loc, final String key, final String fallback) {
            if (loc == null) {
                return fallback;
            }
            final String v = loc.text(key);
            return v == null || v.isBlank() || v.equals(key) ? fallback : v;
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
                case 1 -> issue.stage().id();
                case 2 -> issue.objectId().isBlank() ? issue.objectName() : issue.objectId();
                case 3 -> issue.code();
                case 4 -> issue.message();
                default -> "";
            };
        }
    }

    private static final class SeverityCellRenderer extends DefaultTableCellRenderer {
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
            if (!isSelected && value instanceof RuntimeExportPreflightSeverity sev) {
                setText(sev.name());
                setForeground(Color.WHITE);
                setBackground(
                        switch (sev) {
                            case ERROR -> COLOR_BLOCKED;
                            case WARNING -> COLOR_WARNING;
                            case INFO -> COLOR_SKIPPED;
                        });
            }
            return c;
        }
    }
}
