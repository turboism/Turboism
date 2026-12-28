package dev.turboism.plugin.parametersync.ui;

import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;

/**
 * Unified single dialog for parameter synchronization.
 *
 * <p>Top controls whether synchronization is enabled and displays the synchronized parameter count.
 * The central table allows each parameter to be independently checked into synchronization without
 * separate source, mode, or count columns.</p>
 */
public class ParameterSyncDialog extends JDialog {

    /** Model. */
    private final CubismModel model;
    /** Rule set. */
    private final SyncRuleSet ruleSet;
    /** On save rules. */
    private final RuleSaveCallback onSaveRules;
    /** I18n. */
    private final PluginLocalization i18n;

    /** Global enabled check. */
    private final JCheckBox globalEnabledCheck;
    /** Count label. */
    private final JLabel countLabel;
    /** Search field. */
    private final JTextField searchField;

    /** All rows. */
    private final List<ParamRow> allRows = new ArrayList<>();
    /** Filtered rows. */
    private final List<ParamRow> filteredRows = new ArrayList<>();
    /** Table model. */
    private final ParamTableModel tableModel;
    /** Table. */
    private final JTable table;
    /** Parameter value subscription. */
    private volatile Registration parameterValueSubscription;

    /**
     * Creates a new {@code ParameterSyncDialog} instance.
     *
     * @param model the model
     * @param focusedParamId the focused param id
     * @param ruleSet the rule set
     * @param onSaveRules the on save rules
     * @param i18n the i18n
     */
    public ParameterSyncDialog(
            final CubismModel model,
            final String focusedParamId,
            final SyncRuleSet ruleSet,
            final RuleSaveCallback onSaveRules,
            final PluginLocalization i18n) {
        this(model, focusedParamId, ruleSet, onSaveRules, i18n, null);
    }

    /**
     * Creates a parameter synchronization settings dialog subscribed to live parameter value events.
     *
     * @param model active Cubism model whose parameters are displayed
     * @param focusedParamId optional parameter ID to pre-select in the table
     * @param ruleSet synchronization rule set edited by this dialog
     * @param onSaveRules optional callback invoked when rules are modified
     * @param i18n localization bundle for dialog labels
     * @param eventBus optional event bus for live {@link ParameterValueEvent.On} updates
     */
    public ParameterSyncDialog(
            final CubismModel model,
            final String focusedParamId,
            final SyncRuleSet ruleSet,
            final RuleSaveCallback onSaveRules,
            final PluginLocalization i18n,
            final EventBus eventBus) {
        super((Frame) null, Objects.requireNonNull(i18n, "i18n").text("dialog.sync.title"), false);
        TurboismWindowFactory.style(this);
        setAlwaysOnTop(true);
        this.model = model;
        this.ruleSet = ruleSet;
        this.onSaveRules = onSaveRules;
        this.i18n = i18n;

        final JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        // ── Top Panel: Global Enable Toggle & Parameter Count ──
        final JPanel topPanel = new JPanel(new GridBagLayout());
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Row 0: Global Switch & Synchronized Count Label
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0.0;
        globalEnabledCheck =
                new JCheckBox(i18n.text("dialog.top.enable"), ruleSet != null && ruleSet.isGlobalEnabled());
        // The right-hand count and buttons keep the default look-and-feel size; match it.
        globalEnabledCheck.setFont(globalEnabledCheck.getFont().deriveFont(Font.PLAIN));
        globalEnabledCheck.addActionListener(e -> {
            if (ruleSet != null) {
                ruleSet.setGlobalEnabled(globalEnabledCheck.isSelected());
                persist();
            }
        });
        topPanel.add(globalEnabledCheck, gbc);

        gbc.gridx = 1;
        gbc.gridy = 0;
        gbc.weightx = 1.0;
        countLabel = new JLabel();
        countLabel.setFont(countLabel.getFont().deriveFont(Font.PLAIN));
        final JPanel countPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        countPanel.add(countLabel);
        final JButton clearBtn = new JButton(i18n.text("dialog.btn.clear"));
        clearBtn.addActionListener(e -> clearSelection());
        countPanel.add(clearBtn);
        topPanel.add(countPanel, gbc);

        // Row 1: Search Filter Field
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        final JLabel searchLabel = new JLabel(i18n.text("dialog.search.label"));
        topPanel.add(searchLabel, gbc);

        gbc.gridx = 1;
        gbc.gridy = 1;
        gbc.weightx = 1.0;
        searchField = new JTextField();
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                applyFilter();
            }
        });
        topPanel.add(searchField, gbc);

        content.add(topPanel, BorderLayout.NORTH);

        // ── Center Table: Checkbox, Parameter, Range, Current Value ──
        tableModel = new ParamTableModel();
        initRows(model, focusedParamId);
        table = new JTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(26);
        table.getColumnModel().getColumn(0).setMaxWidth(65);
        table.getColumnModel().getColumn(2).setMaxWidth(130);
        table.getColumnModel().getColumn(3).setMaxWidth(110);

        final JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(680, 280));
        content.add(tableScroll, BorderLayout.CENTER);

        // Every checkbox and the global switch persist immediately, so the dialog has no
        // confirm/close footer: the window close control is the only way out.
        updateCountLabel();

        setContentPane(content);
        pack();
        setMinimumSize(new Dimension(640, 420));
        setLocationRelativeTo(null);

        // The dialog is non-modal: keep the Current column in step with editor parameter changes
        // via typed ParameterValueEvent.On notifications instead of timer polling.
        if (eventBus != null) {
            parameterValueSubscription =
                    eventBus.subscribe(ParameterValueEvent.On.class, this::onParameterValueChanged);
        }
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(final java.awt.event.WindowEvent e) {
                closeSubscription();
            }
        });
    }

    @Override
    public void dispose() {
        closeSubscription();
        super.dispose();
    }

    private void closeSubscription() {
        final Registration active = parameterValueSubscription;
        parameterValueSubscription = null;
        if (active != null) {
            active.close();
        }
    }

    private void onParameterValueChanged(final ParameterValueEvent.On event) {
        if (event == null || event.parameter() == null) {
            return;
        }
        final String paramId = event.parameter().id().value();
        final Runnable refresh = () -> {
            for (int i = 0; i < filteredRows.size(); i++) {
                if (filteredRows.get(i).id.equals(paramId)) {
                    tableModel.fireTableCellUpdated(i, 3);
                    return;
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            refresh.run();
        } else {
            SwingUtilities.invokeLater(refresh);
        }
    }

    private void initRows(final CubismModel model, final String focusedId) {
        allRows.clear();
        boolean autoSelected = false;
        if (model != null) {
            try {
                for (final Parameter p : model.parameters().all()) {
                    final String id = p.id().value();
                    final String name = p.name().filter(s -> !s.isBlank()).orElse(null);
                    boolean sync = ruleSet != null && ruleSet.synchronizedIds().contains(id.strip());
                    if (focusedId != null && focusedId.equals(id) && ruleSet != null && ruleSet.isEmpty()) {
                        sync = true;
                        ruleSet.setSynchronized(id, true);
                        autoSelected = true;
                    }
                    allRows.add(new ParamRow(sync, id, name, p.getMinimumValue(), p.getMaximumValue(), p));
                }
            } catch (RuntimeException ignored) {
            }
        }
        applyFilter();
        // The initial auto-selection of the focused parameter is a real change: persist it so the
        // choice survives a restart even when the operator closes the dialog without touching it.
        if (autoSelected) {
            persist();
        }
    }

    private void applyFilter() {
        final String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        filteredRows.clear();
        for (final ParamRow row : allRows) {
            if (query.isEmpty()
                    || row.id.toLowerCase(Locale.ROOT).contains(query)
                    || (row.name != null && row.name.toLowerCase(Locale.ROOT).contains(query))) {
                filteredRows.add(row);
            }
        }
        tableModel.fireTableDataChanged();
    }

    private void updateCountLabel() {
        final int count = (int) allRows.stream().filter(r -> r.sync).count();
        countLabel.setText(String.format(i18n.text("dialog.top.count"), count));
    }

    private void clearSelection() {
        for (final ParamRow r : allRows) {
            r.sync = false;
        }
        if (ruleSet != null) {
            ruleSet.clear();
            persist();
        }
        tableModel.fireTableDataChanged();
        updateCountLabel();
    }

    private void persist() {
        if (ruleSet != null) {
            ruleSet.clear();
            for (final ParamRow r : allRows) {
                if (r.sync) {
                    ruleSet.setSynchronized(r.id, true);
                }
            }
        }
        if (onSaveRules != null && model != null) {
            onSaveRules.saveRules(model.id().value());
        }
    }

    /**
     * Returns the parameter selection table.
     *
     * @return the table
     */
    public JTable table() {
        return table;
    }

    /**
     * Returns the model-wide synchronization checkbox.
     *
     * @return the global enabled check
     */
    public JCheckBox globalEnabledCheck() {
        return globalEnabledCheck;
    }

    /**
     * Returns the selected parameter count label.
     *
     * @return the count label
     */
    public JLabel countLabel() {
        return countLabel;
    }

    private static final class ParamRow {
        boolean sync;
        final String id;
        final String name;
        final float min;
        final float max;
        final Parameter parameter;

        ParamRow(
                final boolean sync,
                final String id,
                final String name,
                final float min,
                final float max,
                final Parameter parameter) {
            this.sync = sync;
            this.id = id;
            this.name = name;
            this.min = min;
            this.max = max;
            this.parameter = parameter;
        }

        float current() {
            try {
                return parameter.getValue();
            } catch (RuntimeException failure) {
                return Float.NaN;
            }
        }

        String displayName() {
            return name != null ? id + " (" + name + ")" : id;
        }
    }

    private final class ParamTableModel extends AbstractTableModel {
        private final String[] columns = new String[] {
            i18n.text("dialog.table.col.sync"),
            i18n.text("dialog.table.col.parameter"),
            i18n.text("dialog.table.col.range"),
            i18n.text("dialog.table.col.current")
        };

        @Override
        public int getRowCount() {
            return filteredRows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int col) {
            return columns[col];
        }

        @Override
        public Class<?> getColumnClass(final int col) {
            return col == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            return columnIndex == 0;
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            if (rowIndex < 0 || rowIndex >= filteredRows.size()) {
                return null;
            }
            final ParamRow row = filteredRows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> row.sync;
                case 1 -> row.displayName();
                case 2 -> String.format("[%.1f, %.1f]", row.min, row.max);
                case 3 -> String.format(Locale.ROOT, "%.2f", row.current());
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
            if (rowIndex < 0 || rowIndex >= filteredRows.size()) {
                return;
            }
            final ParamRow row = filteredRows.get(rowIndex);
            if (columnIndex == 0 && aValue instanceof Boolean b) {
                row.sync = b;
                if (ruleSet != null) {
                    ruleSet.setSynchronized(row.id, b);
                    persist();
                }
                fireTableCellUpdated(rowIndex, columnIndex);
                updateCountLabel();
            }
        }
    }
}
