package dev.turboism.plugin.parametersync.ui;

import dev.turboism.plugin.parametersync.domain.SyncGroupMember;
import dev.turboism.plugin.parametersync.domain.SyncMode;
import dev.turboism.plugin.parametersync.domain.SyncRule;
import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;

/**
 * Unified dialog for multi-group parameter synchronization.
 *
 * <p>Top controls manage global synchronization enablement, named synchronization groups
 * (create, switch, rename, delete, and per-group enable toggle), and live parameter filtering.
 * The central table manages membership in the selected group along with each member's
 * {@link SyncMode}, {@code ratio}, and {@code offset}.</p>
 */
public class ParameterSyncDialog extends JDialog {

    /** Column index for the membership checkbox. */
    public static final int COL_SYNC = 0;
    /** Column index for the parameter identifier and display name. */
    public static final int COL_PARAMETER = 1;
    /** Column index for the parameter value range. */
    public static final int COL_RANGE = 2;
    /** Column index for the live current value. */
    public static final int COL_CURRENT = 3;
    /** Column index for the member {@link SyncMode}. */
    public static final int COL_MODE = 4;
    /** Column index for the member ratio (editable in {@link SyncMode#RATIO}). */
    public static final int COL_RATIO = 5;
    /** Column index for the member offset (editable in {@link SyncMode#RATIO}). */
    public static final int COL_OFFSET = 6;

    /** Active Cubism model. */
    private final CubismModel model;
    /** Synchronization rule set edited by this dialog. */
    private final SyncRuleSet ruleSet;
    /** Persistence callback invoked on every rule edit. */
    private final RuleSaveCallback onSaveRules;
    /** Plugin localization bundle. */
    private final PluginLocalization i18n;

    /** Global enable checkbox. */
    private final JCheckBox globalEnabledCheck;
    /** Selected parameter count label. */
    private final JLabel countLabel;
    /** Named group selector combo box. */
    private final JComboBox<GroupOption> groupCombo;
    /** Active group enable checkbox. */
    private final JCheckBox groupEnabledCheck;
    /** New group button. */
    private final JButton newGroupButton;
    /** Rename group button. */
    private final JButton renameGroupButton;
    /** Delete group button. */
    private final JButton deleteGroupButton;
    /** Parameter search filter field. */
    private final JTextField searchField;

    /** Table model backing the parameter table. */
    private final ParameterSyncTableModel tableModel;
    /** Parameter selection and mapping table. */
    private final JTable table;
    /** Identifier of the currently selected group, if any. */
    private String selectedGroupId;
    /** Re-entrancy guard while synchronizing group UI controls. */
    private boolean refreshingGroupControls;
    /** EventBus subscription for live parameter value updates. */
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

        // ── Top Panel: Global Enable, Group Management Bar, and Search Filter ──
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

        // Row 1: Named Sync Group Management Bar
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        topPanel.add(new JLabel(i18n.text("dialog.group.label")), gbc);

        gbc.gridx = 1;
        gbc.gridy = 1;
        gbc.weightx = 1.0;
        final JPanel groupBar = new JPanel(new BorderLayout(8, 0));
        groupCombo = new JComboBox<>();
        groupCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof GroupOption option) {
                    setText(option.displayLabel());
                }
                return this;
            }
        });
        groupCombo.addActionListener(e -> {
            if (refreshingGroupControls) {
                return;
            }
            stopTableEditing();
            if (groupCombo.getSelectedItem() instanceof GroupOption option) {
                selectedGroupId = option.id();
                syncRowsFromSelectedGroup();
                updateGroupControls();
                updateCountLabel();
            }
        });
        groupBar.add(groupCombo, BorderLayout.CENTER);

        final JPanel groupActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        groupEnabledCheck = new JCheckBox(i18n.text("dialog.group.enable"));
        groupEnabledCheck.setFont(groupEnabledCheck.getFont().deriveFont(Font.PLAIN));
        groupEnabledCheck.addActionListener(e -> {
            if (refreshingGroupControls || ruleSet == null || selectedGroupId == null) {
                return;
            }
            stopTableEditing();
            ruleSet.setRuleEnabled(selectedGroupId, groupEnabledCheck.isSelected());
            refreshGroupCombo();
            persist();
        });
        groupActions.add(groupEnabledCheck);

        newGroupButton = new JButton(i18n.text("dialog.group.new"));
        newGroupButton.addActionListener(e -> promptAndCreateGroup());
        groupActions.add(newGroupButton);

        renameGroupButton = new JButton(i18n.text("dialog.group.rename"));
        renameGroupButton.addActionListener(e -> promptAndRenameGroup());
        groupActions.add(renameGroupButton);

        deleteGroupButton = new JButton(i18n.text("dialog.group.delete"));
        deleteGroupButton.addActionListener(e -> deleteSelectedGroup());
        groupActions.add(deleteGroupButton);

        groupBar.add(groupActions, BorderLayout.EAST);
        topPanel.add(groupBar, gbc);

        // Row 2: Search Filter Field
        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.weightx = 0.0;
        topPanel.add(new JLabel(i18n.text("dialog.search.label")), gbc);

        gbc.gridx = 1;
        gbc.gridy = 2;
        gbc.weightx = 1.0;
        searchField = new JTextField();
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                tableModel.applyFilter(searchField.getText());
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                tableModel.applyFilter(searchField.getText());
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                tableModel.applyFilter(searchField.getText());
            }
        });
        topPanel.add(searchField, gbc);
        content.add(topPanel, BorderLayout.NORTH);

        // ── Center Table: Sync, Parameter, Range, Current, Mode, Ratio, Offset ──
        tableModel = new ParameterSyncTableModel(i18n, new ParameterSyncTableModel.MemberEditListener() {
            @Override
            public void onMembershipToggled(final ParameterSyncTableModel.ParamRow row, final boolean checked) {
                if (ruleSet != null) {
                    if (checked) {
                        final SyncRule targetRule = ensureSelectedGroup();
                        if (targetRule != null) {
                            ruleSet.upsertRuleMember(targetRule.id(), row.toMember());
                        }
                    } else if (selectedGroupId != null) {
                        ruleSet.removeRuleMember(selectedGroupId, row.id);
                    }
                    refreshGroupCombo();
                    updateGroupControls();
                    persist();
                }
                updateCountLabel();
            }

            @Override
            public void onMemberConfigUpdated(final ParameterSyncTableModel.ParamRow row) {
                if (ruleSet != null && selectedGroupId != null) {
                    ruleSet.upsertRuleMember(selectedGroupId, row.toMember());
                    persist();
                }
            }
        });
        initRows(model, focusedParamId);
        table = new JTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(26);
        configureTableColumns();

        final JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(780, 300));
        content.add(tableScroll, BorderLayout.CENTER);

        refreshGroupCombo();
        updateGroupControls();
        updateCountLabel();

        setContentPane(content);
        pack();
        setMinimumSize(new Dimension(760, 440));
        setLocationRelativeTo(null);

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

    private void configureTableColumns() {
        table.getColumnModel().getColumn(COL_SYNC).setMaxWidth(60);
        table.getColumnModel().getColumn(COL_SYNC).setPreferredWidth(52);
        table.getColumnModel().getColumn(COL_PARAMETER).setPreferredWidth(210);
        table.getColumnModel().getColumn(COL_RANGE).setMaxWidth(120);
        table.getColumnModel().getColumn(COL_RANGE).setPreferredWidth(105);
        table.getColumnModel().getColumn(COL_CURRENT).setMaxWidth(90);
        table.getColumnModel().getColumn(COL_CURRENT).setPreferredWidth(75);
        table.getColumnModel().getColumn(COL_MODE).setPreferredWidth(135);
        table.getColumnModel().getColumn(COL_RATIO).setMaxWidth(90);
        table.getColumnModel().getColumn(COL_RATIO).setPreferredWidth(75);
        table.getColumnModel().getColumn(COL_OFFSET).setMaxWidth(90);
        table.getColumnModel().getColumn(COL_OFFSET).setPreferredWidth(75);

        final JComboBox<SyncMode> modeCombo = new JComboBox<>(SyncMode.values());
        modeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof SyncMode mode) {
                    setText(modeLabel(mode));
                }
                return this;
            }
        });
        table.getColumnModel().getColumn(COL_MODE).setCellEditor(new DefaultCellEditor(modeCombo));
        table.getColumnModel().getColumn(COL_MODE).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            protected void setValue(final Object value) {
                setText(value instanceof SyncMode mode ? modeLabel(mode) : ParameterSyncTableModel.UNSET_MARKER);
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
        final Runnable refresh = () -> tableModel.notifyParameterCurrentValueUpdated(paramId);
        if (SwingUtilities.isEventDispatchThread()) {
            refresh.run();
        } else {
            SwingUtilities.invokeLater(refresh);
        }
    }

    private void initRows(final CubismModel model, final String focusedId) {
        final List<ParameterSyncTableModel.ParamRow> rows = new ArrayList<>();
        boolean autoSelected = false;

        selectedGroupId = ruleSet != null && !ruleSet.allRules().isEmpty() ? resolveInitialGroupId(focusedId) : null;

        if (model != null) {
            try {
                for (final Parameter p : model.parameters().all()) {
                    final String id = p.id().value();
                    final String name = p.name().filter(s -> !s.isBlank()).orElse(null);
                    rows.add(new ParameterSyncTableModel.ParamRow(
                            id, name, p.getMinimumValue(), p.getMaximumValue(), p));
                }
            } catch (RuntimeException ignored) {
            }
        }
        tableModel.setAllRows(rows);

        if (focusedId != null && ruleSet != null && ruleSet.isEmpty()) {
            for (final ParameterSyncTableModel.ParamRow row : rows) {
                if (focusedId.equals(row.id)) {
                    final SyncRule created = ensureSelectedGroup();
                    if (created != null) {
                        ruleSet.upsertRuleMember(created.id(), SyncGroupMember.of(row.id));
                        autoSelected = true;
                    }
                    break;
                }
            }
        }

        syncRowsFromSelectedGroup();
        if (autoSelected) {
            persist();
        }
    }

    private String resolveInitialGroupId(final String focusedId) {
        final List<SyncRule> rules = ruleSet.allRules();
        if (rules.isEmpty()) {
            return null;
        }
        if (focusedId != null && !focusedId.isBlank()) {
            for (final SyncRule rule : rules) {
                if (rule.contains(focusedId.strip())) {
                    return rule.id();
                }
            }
        }
        return rules.get(0).id();
    }

    private SyncRule ensureSelectedGroup() {
        if (ruleSet == null) {
            return null;
        }
        if (selectedGroupId != null) {
            final Optional<SyncRule> existing = ruleSet.findRule(selectedGroupId);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        final List<SyncRule> all = ruleSet.allRules();
        if (!all.isEmpty()) {
            selectedGroupId = all.get(0).id();
            return all.get(0);
        }
        final SyncRule created = ruleSet.createRule(i18n.text("dialog.group.default.name"));
        selectedGroupId = created.id();
        refreshGroupCombo();
        updateGroupControls();
        return created;
    }

    private void syncRowsFromSelectedGroup() {
        final Map<String, SyncGroupMember> memberById = new LinkedHashMap<>();
        if (ruleSet != null && selectedGroupId != null) {
            ruleSet.findRule(selectedGroupId).ifPresent(rule -> {
                for (final SyncGroupMember member : rule.members()) {
                    memberById.put(member.parameterId(), member);
                }
            });
        }
        tableModel.applyGroupMembers(memberById, searchField.getText());
    }

    private void refreshGroupCombo() {
        refreshingGroupControls = true;
        try {
            final DefaultComboBoxModel<GroupOption> comboModel = new DefaultComboBoxModel<>();
            GroupOption selectedOption = null;
            if (ruleSet != null) {
                for (final SyncRule rule : ruleSet.allRules()) {
                    final GroupOption option = new GroupOption(
                            rule.id(), rule.name(), rule.members().size(), rule.enabled());
                    comboModel.addElement(option);
                    if (rule.id().equals(selectedGroupId)) {
                        selectedOption = option;
                    }
                }
            }
            groupCombo.setModel(comboModel);
            if (selectedOption != null) {
                groupCombo.setSelectedItem(selectedOption);
            } else if (comboModel.getSize() > 0) {
                final GroupOption first = comboModel.getElementAt(0);
                selectedGroupId = first.id();
                groupCombo.setSelectedItem(first);
            } else {
                selectedGroupId = null;
            }
        } finally {
            refreshingGroupControls = false;
        }
    }

    private void updateGroupControls() {
        refreshingGroupControls = true;
        try {
            final Optional<SyncRule> activeRule =
                    ruleSet != null && selectedGroupId != null ? ruleSet.findRule(selectedGroupId) : Optional.empty();
            final boolean hasGroup = activeRule.isPresent();
            groupCombo.setEnabled(hasGroup);
            groupEnabledCheck.setEnabled(hasGroup);
            groupEnabledCheck.setSelected(hasGroup && activeRule.get().enabled());
            renameGroupButton.setEnabled(hasGroup);
            deleteGroupButton.setEnabled(hasGroup);
        } finally {
            refreshingGroupControls = false;
        }
    }

    private void updateCountLabel() {
        countLabel.setText(String.format(i18n.text("dialog.top.count"), tableModel.checkedCount()));
    }

    private void stopTableEditing() {
        if (table != null && table.isEditing()) {
            final TableCellEditor editor = table.getCellEditor();
            if (editor != null) {
                editor.stopCellEditing();
            }
        }
    }

    private void promptAndCreateGroup() {
        stopTableEditing();
        final int nextIndex = ruleSet != null ? ruleSet.ruleCount() + 1 : 1;
        final String suggested = i18n.text("dialog.group.default.name") + " " + nextIndex;
        final Object result = JOptionPane.showInputDialog(
                this,
                i18n.text("dialog.group.new.prompt"),
                i18n.text("dialog.group.new.title"),
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                suggested);
        if (result instanceof String name && !name.isBlank()) {
            createGroup(name.strip());
        }
    }

    private void promptAndRenameGroup() {
        if (ruleSet == null || selectedGroupId == null) {
            return;
        }
        final Optional<SyncRule> current = ruleSet.findRule(selectedGroupId);
        if (current.isEmpty()) {
            return;
        }
        stopTableEditing();
        final Object result = JOptionPane.showInputDialog(
                this,
                i18n.text("dialog.group.rename.prompt"),
                i18n.text("dialog.group.rename.title"),
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                current.get().name());
        if (result instanceof String name && !name.isBlank()) {
            renameSelectedGroup(name.strip());
        }
    }

    /**
     * Creates a new named synchronization group, selects it, and persists immediately.
     *
     * @param name the group display name
     * @return the created rule, or {@code null} when no rule set is attached
     */
    public SyncRule createGroup(final String name) {
        if (ruleSet == null) {
            return null;
        }
        stopTableEditing();
        final SyncRule created = ruleSet.createRule(name);
        selectedGroupId = created.id();
        refreshGroupCombo();
        syncRowsFromSelectedGroup();
        updateGroupControls();
        updateCountLabel();
        persist();
        return created;
    }

    /**
     * Renames the currently selected synchronization group and persists immediately.
     *
     * @param newName the new group display name
     * @return {@code true} when the selected group was renamed
     */
    public boolean renameSelectedGroup(final String newName) {
        if (ruleSet == null || selectedGroupId == null || newName == null || newName.isBlank()) {
            return false;
        }
        stopTableEditing();
        final Optional<SyncRule> renamed = ruleSet.renameRule(selectedGroupId, newName.strip());
        if (renamed.isEmpty()) {
            return false;
        }
        refreshGroupCombo();
        updateGroupControls();
        persist();
        return true;
    }

    /**
     * Deletes the currently selected synchronization group, selects an adjacent group when present,
     * and persists immediately.
     *
     * @return {@code true} when a group was removed
     */
    public boolean deleteSelectedGroup() {
        if (ruleSet == null || selectedGroupId == null) {
            return false;
        }
        stopTableEditing();
        if (!ruleSet.removeRule(selectedGroupId)) {
            return false;
        }
        final List<SyncRule> remaining = ruleSet.allRules();
        selectedGroupId = remaining.isEmpty() ? null : remaining.get(0).id();
        refreshGroupCombo();
        syncRowsFromSelectedGroup();
        updateGroupControls();
        updateCountLabel();
        persist();
        return true;
    }

    /**
     * Selects an existing synchronization group by ID and refreshes the table view.
     *
     * @param ruleId the group ID to select
     * @return {@code true} when the group exists and was selected
     */
    public boolean selectGroup(final String ruleId) {
        if (ruleSet == null || ruleId == null || ruleSet.findRule(ruleId).isEmpty()) {
            return false;
        }
        stopTableEditing();
        selectedGroupId = ruleId.strip();
        refreshGroupCombo();
        syncRowsFromSelectedGroup();
        updateGroupControls();
        updateCountLabel();
        return true;
    }

    /**
     * Returns the identifier of the currently selected synchronization group, if any.
     *
     * @return the selected group id, or {@code null}
     */
    public String selectedGroupId() {
        return selectedGroupId;
    }

    private void clearSelection() {
        stopTableEditing();
        tableModel.clearAllSelections();
        if (ruleSet != null && selectedGroupId != null) {
            ruleSet.updateRuleMembers(selectedGroupId, List.of());
            refreshGroupCombo();
            persist();
        }
        updateCountLabel();
    }

    private void persist() {
        if (onSaveRules != null && model != null) {
            onSaveRules.saveRules(model.id().value());
        }
    }

    private String modeLabel(final SyncMode mode) {
        return switch (mode) {
            case NORMALIZED_RANGE -> i18n.text("dialog.mode.normalized_range");
            case NORMALIZED_INVERTED -> i18n.text("dialog.mode.normalized_inverted");
            case DIRECT -> i18n.text("dialog.mode.direct");
            case RATIO -> i18n.text("dialog.mode.ratio");
        };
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

    /**
     * Returns the named group selector combo box.
     *
     * @return the group selector combo box
     */
    public JComboBox<?> groupSelector() {
        return groupCombo;
    }

    /**
     * Returns the active group enable checkbox.
     *
     * @return the group enabled check
     */
    public JCheckBox groupEnabledCheck() {
        return groupEnabledCheck;
    }

    /**
     * Returns the new-group button.
     *
     * @return the new group button
     */
    public JButton newGroupButton() {
        return newGroupButton;
    }

    /**
     * Returns the rename-group button.
     *
     * @return the rename group button
     */
    public JButton renameGroupButton() {
        return renameGroupButton;
    }

    /**
     * Returns the delete-group button.
     *
     * @return the delete group button
     */
    public JButton deleteGroupButton() {
        return deleteGroupButton;
    }

    private record GroupOption(String id, String name, int memberCount, boolean enabled) {
        String displayLabel() {
            return enabled ? name + " (" + memberCount + ")" : name + " (" + memberCount + ") [OFF]";
        }
    }
}
