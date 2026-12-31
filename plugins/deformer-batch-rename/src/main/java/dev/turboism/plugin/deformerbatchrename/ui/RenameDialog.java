package dev.turboism.plugin.deformerbatchrename.ui;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Detached preview description and unified multi-object batch rename Swing workbench dialog.
 *
 * <p>All UI updates are strictly event-driven from Swing listeners ({@code DocumentListener},
 * {@code ActionListener}, {@code ChangeListener}, {@code TableModelListener}) over the in-memory
 * {@link ModelNamingIndex} snapshot; no timers or polling loops are used.</p>
 */
public final class RenameDialog {
    private RenameDialog() {}

    /** Receives user confirm, cancel, and in-place refresh requests from the workbench dialog. */
    public interface Callback {
        /**
         * Called when the user confirms the batch rename.
         *
         * @param finalRequest final rename request configuration
         * @param selectedRows rows selected to be applied
         * @return structured apply outcome
         */
        RenameApplyResult onConfirm(
                RenamePlanner.PlanRequest finalRequest, List<RenamePlanner.UnifiedRow> selectedRows);

        /**
         * Called when the user cancels or closes the dialog.
         *
         * @param finalRequest final rename request configuration
         */
        void onCancel(RenamePlanner.PlanRequest finalRequest);

        /** Called when the user requests an in-place snapshot refresh. */
        void onRefreshRequested();
    }

    /**
     * Event-driven Swing workbench for previewing and applying batch renames across Parts,
     * Deformers, ArtMeshes, and Parameters.
     */
    public static final class WorkbenchDialog extends JDialog {
        private static final String CARD_AUTO = "auto";
        private static final String CARD_RULE = "rule";
        private static final String CARD_TABLE = "table";
        private static final String CARD_EMPTY = "empty";

        private final transient PluginLocalization i18n;
        private transient ModelNamingIndex index;
        private transient RenamePlanner.SelectionFilter selection;
        private final transient Callback callback;
        private final transient Map<CubismIcon, Icon> iconCache = new EnumMap<>(CubismIcon.class);
        private final transient Set<String> manuallyUnchecked = new HashSet<>();
        private final transient AtomicBoolean closed = new AtomicBoolean();
        private transient boolean suppressEvents;
        private transient String commitErrorText;

        // Top controls & stale banner
        private final transient RenameStaleBanner staleBanner;
        private final transient JRadioButton modeAutoButton;
        private final transient JRadioButton modeRuleButton;
        private final transient JRadioButton scopeAllButton;
        private final transient JRadioButton scopeSelectedButton;
        private final transient JCheckBox kindPartBox;
        private final transient JCheckBox kindDeformerBox;
        private final transient JCheckBox kindArtMeshBox;
        private final transient JCheckBox kindParameterBox;
        private final transient JCheckBox onlyChangedBox;

        // Mode config cards
        private final transient CardLayout configCards = new CardLayout();
        private final transient JPanel configPanel = new JPanel(configCards);
        private final transient JComboBox<RenamePlanner.BaseNameMode> baseNameCombo;

        // Rule controls
        private final transient JTextField findField = new JTextField(14);
        private final transient JTextField replaceField = new JTextField(14);
        private final transient JCheckBox regexBox;
        private final transient JCheckBox caseSensitiveBox;
        private final transient JTextField addPrefixField = new JTextField(10);
        private final transient JTextField addSuffixField = new JTextField(10);
        private final transient JTextField removePrefixField = new JTextField(10);
        private final transient JTextField removeSuffixField = new JTextField(10);
        private final transient JSpinner trimStartSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 256, 1));
        private final transient JSpinner trimEndSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 256, 1));
        private final transient JComboBox<RenamePlanner.CaseMode> caseCombo;
        private final transient JButton resetRulesButton;

        // Preview table, empty state & footer
        private final transient RenamePreviewTableModel tableModel;
        private final transient JTable table;
        private final transient CardLayout previewCards = new CardLayout();
        private final transient JPanel previewContainer = new JPanel(previewCards);
        private final transient RenameEmptyStatePanel emptyStatePanel;
        private final transient JLabel summaryLabel = new JLabel();
        private final transient JLabel errorLabel = new JLabel();
        private final transient JButton confirmButton;
        private final transient JButton cancelButton;

        private transient RenamePlanner.PlanResult currentResult =
                new RenamePlanner.PlanResult(List.of(), 0, 0, 0, Optional.empty());

        /**
         * Creates a new batch-rename workbench dialog.
         *
         * @param i18n localization bundle
         * @param uiResources UI icon resource service
         * @param index naming index snapshot
         * @param selection active selection filter
         * @param initialRequest initial request configuration
         * @param callback completion callback invoked on close
         */
        public WorkbenchDialog(
                final PluginLocalization i18n,
                final UiResourceService uiResources,
                final ModelNamingIndex index,
                final RenamePlanner.SelectionFilter selection,
                final RenamePlanner.PlanRequest initialRequest,
                final Callback callback) {
            super(TurboismWindowFactory.editorOwner(), i18n.text("action.rename"), Dialog.ModalityType.MODELESS);
            this.i18n = Objects.requireNonNull(i18n, "i18n");
            this.index = Objects.requireNonNull(index, "index");
            this.selection = selection == null ? RenamePlanner.SelectionFilter.empty() : selection;
            this.callback = Objects.requireNonNull(callback, "callback");
            TurboismWindowFactory.style(this);
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

            RenameDialogSupport.loadIcons(uiResources, iconCache);

            final RenamePlanner.PlanRequest init =
                    initialRequest == null ? RenamePlanner.PlanRequest.defaultRequest() : initialRequest;

            // Stale warning banner & empty state panel
            staleBanner = new RenameStaleBanner(i18n, callback::onRefreshRequested);
            emptyStatePanel = new RenameEmptyStatePanel(i18n);

            // Mode controls
            modeAutoButton = new JRadioButton(i18n.text("mode.autoDerive"));
            modeRuleButton = new JRadioButton(i18n.text("mode.rule"));
            final ButtonGroup modeGroup = new ButtonGroup();
            modeGroup.add(modeAutoButton);
            modeGroup.add(modeRuleButton);

            // Scope controls
            scopeAllButton = new JRadioButton(i18n.text("scope.all"));
            scopeSelectedButton = new JRadioButton(i18n.text("scope.selected"));
            final ButtonGroup scopeGroup = new ButtonGroup();
            scopeGroup.add(scopeAllButton);
            scopeGroup.add(scopeSelectedButton);

            // Object type checkboxes
            kindPartBox = new JCheckBox(i18n.text("type.part"));
            kindDeformerBox = new JCheckBox(i18n.text("type.deformer"));
            kindArtMeshBox = new JCheckBox(i18n.text("type.artMesh"));
            kindParameterBox = new JCheckBox(i18n.text("type.parameter"));
            onlyChangedBox = new JCheckBox(i18n.text("filter.onlyChanged"));

            // Auto-derive config
            baseNameCombo = new JComboBox<>(RenamePlanner.BaseNameMode.values());
            baseNameCombo.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(
                        final JList<?> list,
                        final Object value,
                        final int idx,
                        final boolean isSelected,
                        final boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, idx, isSelected, cellHasFocus);
                    if (value instanceof RenamePlanner.BaseNameMode mode) {
                        setText(i18n.text(mode == RenamePlanner.BaseNameMode.PART_NAME ? "base.part" : "base.minimal"));
                    }
                    return this;
                }
            });

            // Rule config controls
            regexBox = new JCheckBox(i18n.text("rule.regex"));
            caseSensitiveBox = new JCheckBox(i18n.text("rule.caseSensitive"));
            caseCombo = new JComboBox<>(RenamePlanner.CaseMode.values());
            caseCombo.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(
                        final JList<?> list,
                        final Object value,
                        final int idx,
                        final boolean isSelected,
                        final boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, idx, isSelected, cellHasFocus);
                    if (value instanceof RenamePlanner.CaseMode mode) {
                        setText(caseModeLabel(mode));
                    }
                    return this;
                }
            });
            resetRulesButton = new JButton(i18n.text("rule.reset"));

            // Preview table
            tableModel = new RenamePreviewTableModel(i18n, manuallyUnchecked);
            table = new JTable(tableModel);
            table.setRowHeight(24);
            table.setFillsViewportHeight(true);
            table.getTableHeader().setReorderingAllowed(false);
            tableModel.configureColumns(table, iconCache, this::toggleSelectAll);

            // Buttons
            confirmButton = new JButton(i18n.text("button.confirm"));
            cancelButton = new JButton(i18n.text("button.cancel"));

            // Layout
            previewContainer.add(new JScrollPane(table), CARD_TABLE);
            previewContainer.add(emptyStatePanel, CARD_EMPTY);
            final JPanel root = new JPanel(new BorderLayout(8, 8));
            root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
            root.add(buildTopPanel(), BorderLayout.NORTH);
            root.add(previewContainer, BorderLayout.CENTER);
            root.add(buildFooterPanel(), BorderLayout.SOUTH);
            setContentPane(root);

            applyInitialRequest(init);
            wireListeners();
            recomputePreview();

            setPreferredSize(new Dimension(860, 620));
            setMinimumSize(new Dimension(700, 480));
            pack();
            setLocationRelativeTo(getOwner());
        }

        private JPanel buildTopPanel() {
            final JPanel top = new JPanel(new BorderLayout(6, 6));

            // Row 1: Mode + Scope + Filter
            final JPanel bar = new JPanel(new GridBagLayout());
            final GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(2, 4, 2, 4);
            gbc.anchor = GridBagConstraints.WEST;
            gbc.fill = GridBagConstraints.NONE;

            gbc.gridx = 0;
            gbc.gridy = 0;
            bar.add(RenameDialogSupport.boldLabel(i18n.text("mode.label")), gbc);
            gbc.gridx = 1;
            bar.add(modeAutoButton, gbc);
            gbc.gridx = 2;
            bar.add(modeRuleButton, gbc);

            gbc.gridx = 3;
            gbc.insets = new Insets(2, 16, 2, 4);
            bar.add(RenameDialogSupport.boldLabel(i18n.text("scope.label")), gbc);
            gbc.gridx = 4;
            gbc.insets = new Insets(2, 4, 2, 4);
            bar.add(scopeAllButton, gbc);
            gbc.gridx = 5;
            bar.add(scopeSelectedButton, gbc);

            gbc.gridx = 6;
            gbc.weightx = 1.0;
            gbc.anchor = GridBagConstraints.EAST;
            bar.add(onlyChangedBox, gbc);

            // Row 2: Target object types
            final JPanel typesRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            typesRow.add(RenameDialogSupport.boldLabel(i18n.text("types.label")));
            typesRow.add(kindPartBox);
            typesRow.add(kindDeformerBox);
            typesRow.add(kindArtMeshBox);
            typesRow.add(kindParameterBox);

            gbc.gridx = 0;
            gbc.gridy = 1;
            gbc.gridwidth = 7;
            gbc.weightx = 1.0;
            gbc.anchor = GridBagConstraints.WEST;
            gbc.insets = new Insets(4, 0, 2, 0);
            bar.add(typesRow, gbc);

            top.add(staleBanner, BorderLayout.NORTH);
            top.add(bar, BorderLayout.CENTER);

            // Config cards
            configPanel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()),
                    BorderFactory.createEmptyBorder(6, 8, 6, 8)));
            configPanel.add(buildAutoDerivePanel(), CARD_AUTO);
            configPanel.add(
                    RenameDialogSupport.buildRulePanel(
                            i18n,
                            findField,
                            replaceField,
                            regexBox,
                            caseSensitiveBox,
                            addPrefixField,
                            addSuffixField,
                            removePrefixField,
                            removeSuffixField,
                            trimStartSpinner,
                            trimEndSpinner,
                            caseCombo,
                            resetRulesButton),
                    CARD_RULE);
            top.add(configPanel, BorderLayout.SOUTH);
            return top;
        }

        private JPanel buildAutoDerivePanel() {
            final JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
            panel.add(new JLabel(i18n.text("base.label")));
            panel.add(baseNameCombo);
            return panel;
        }

        private JPanel buildFooterPanel() {
            final JPanel footer = new JPanel(new BorderLayout(8, 4));
            final JPanel statusPanel = new JPanel(new BorderLayout(4, 2));
            statusPanel.add(summaryLabel, BorderLayout.NORTH);
            errorLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusPanel.add(errorLabel, BorderLayout.SOUTH);
            footer.add(statusPanel, BorderLayout.CENTER);

            final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            buttons.add(cancelButton);
            buttons.add(confirmButton);
            footer.add(buttons, BorderLayout.EAST);
            return footer;
        }

        private String caseModeLabel(final RenamePlanner.CaseMode mode) {
            return switch (mode) {
                case NONE -> i18n.text("rule.case.none");
                case UPPER -> i18n.text("rule.case.upper");
                case LOWER -> i18n.text("rule.case.lower");
                case TITLE -> i18n.text("rule.case.title");
            };
        }

        private void applyInitialRequest(final RenamePlanner.PlanRequest init) {
            suppressEvents = true;
            try {
                modeAutoButton.setSelected(init.mode() == RenamePlanner.Mode.AUTO_DERIVE);
                modeRuleButton.setSelected(init.mode() == RenamePlanner.Mode.RULE);
                scopeAllButton.setSelected(init.scope() == RenamePlanner.Scope.ALL);
                scopeSelectedButton.setSelected(init.scope() == RenamePlanner.Scope.SELECTED);
                kindPartBox.setSelected(init.kinds().contains(RenamePlanner.TargetKind.PART));
                kindDeformerBox.setSelected(init.kinds().contains(RenamePlanner.TargetKind.DEFORMER));
                kindArtMeshBox.setSelected(init.kinds().contains(RenamePlanner.TargetKind.ART_MESH));
                kindParameterBox.setSelected(init.kinds().contains(RenamePlanner.TargetKind.PARAMETER));
                onlyChangedBox.setSelected(init.onlyChanged());
                baseNameCombo.setSelectedItem(init.baseNameMode());

                final RenamePlanner.RuleConfig rule = init.rule();
                findField.setText(rule.find());
                replaceField.setText(rule.replace());
                regexBox.setSelected(rule.regex());
                caseSensitiveBox.setSelected(rule.caseSensitive());
                addPrefixField.setText(rule.addPrefix());
                addSuffixField.setText(rule.addSuffix());
                removePrefixField.setText(rule.removePrefix());
                removeSuffixField.setText(rule.removeSuffix());
                trimStartSpinner.setValue(rule.trimStart());
                trimEndSpinner.setValue(rule.trimEnd());
                caseCombo.setSelectedItem(rule.caseMode());
                syncModeWidgets();
            } finally {
                suppressEvents = false;
            }
        }

        private void wireListeners() {
            final Runnable onChange = () -> {
                if (!suppressEvents) {
                    syncModeWidgets();
                    recomputePreview();
                }
            };

            modeAutoButton.addActionListener(e -> onChange.run());
            modeRuleButton.addActionListener(e -> onChange.run());
            scopeAllButton.addActionListener(e -> onChange.run());
            scopeSelectedButton.addActionListener(e -> onChange.run());
            kindPartBox.addActionListener(e -> onChange.run());
            kindDeformerBox.addActionListener(e -> onChange.run());
            kindArtMeshBox.addActionListener(e -> onChange.run());
            kindParameterBox.addActionListener(e -> onChange.run());
            onlyChangedBox.addActionListener(e -> onChange.run());
            baseNameCombo.addActionListener(e -> onChange.run());
            regexBox.addActionListener(e -> onChange.run());
            caseSensitiveBox.addActionListener(e -> onChange.run());
            caseCombo.addActionListener(e -> onChange.run());

            final DocumentListener docListener = new DocumentListener() {
                @Override
                public void insertUpdate(final DocumentEvent e) {
                    onChange.run();
                }

                @Override
                public void removeUpdate(final DocumentEvent e) {
                    onChange.run();
                }

                @Override
                public void changedUpdate(final DocumentEvent e) {
                    onChange.run();
                }
            };
            findField.getDocument().addDocumentListener(docListener);
            replaceField.getDocument().addDocumentListener(docListener);
            addPrefixField.getDocument().addDocumentListener(docListener);
            addSuffixField.getDocument().addDocumentListener(docListener);
            removePrefixField.getDocument().addDocumentListener(docListener);
            removeSuffixField.getDocument().addDocumentListener(docListener);

            trimStartSpinner.addChangeListener(e -> onChange.run());
            trimEndSpinner.addChangeListener(e -> onChange.run());

            resetRulesButton.addActionListener(e -> resetRules());

            tableModel.addTableModelListener(e -> updateFooterState());

            confirmButton.addActionListener(e -> confirm());
            cancelButton.addActionListener(e -> cancel());

            addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(final WindowEvent e) {
                    cancel();
                }
            });
            SwingDialogShortcuts.installEscapeToDispose(this, this::cancel);
            getRootPane().setDefaultButton(confirmButton);
        }

        private void syncModeWidgets() {
            final boolean ruleMode = modeRuleButton.isSelected();
            configCards.show(configPanel, ruleMode ? CARD_RULE : CARD_AUTO);
            kindPartBox.setEnabled(ruleMode);
            kindDeformerBox.setEnabled(ruleMode);
            kindArtMeshBox.setEnabled(ruleMode);
            kindParameterBox.setEnabled(ruleMode);
        }

        private void resetRules() {
            suppressEvents = true;
            try {
                findField.setText("");
                replaceField.setText("");
                regexBox.setSelected(false);
                caseSensitiveBox.setSelected(true);
                addPrefixField.setText("");
                addSuffixField.setText("");
                removePrefixField.setText("");
                removeSuffixField.setText("");
                trimStartSpinner.setValue(0);
                trimEndSpinner.setValue(0);
                caseCombo.setSelectedItem(RenamePlanner.CaseMode.NONE);
                manuallyUnchecked.clear();
            } finally {
                suppressEvents = false;
            }
            recomputePreview();
        }

        RenamePlanner.PlanRequest currentRequest() {
            final EnumSet<RenamePlanner.TargetKind> kinds = EnumSet.noneOf(RenamePlanner.TargetKind.class);
            if (kindPartBox.isSelected()) kinds.add(RenamePlanner.TargetKind.PART);
            if (kindDeformerBox.isSelected()) kinds.add(RenamePlanner.TargetKind.DEFORMER);
            if (kindArtMeshBox.isSelected()) kinds.add(RenamePlanner.TargetKind.ART_MESH);
            if (kindParameterBox.isSelected()) kinds.add(RenamePlanner.TargetKind.PARAMETER);

            final RenamePlanner.RuleConfig rule = new RenamePlanner.RuleConfig(
                    findField.getText(),
                    replaceField.getText(),
                    regexBox.isSelected(),
                    caseSensitiveBox.isSelected(),
                    addPrefixField.getText(),
                    addSuffixField.getText(),
                    removePrefixField.getText(),
                    removeSuffixField.getText(),
                    ((Number) trimStartSpinner.getValue()).intValue(),
                    ((Number) trimEndSpinner.getValue()).intValue(),
                    (RenamePlanner.CaseMode) caseCombo.getSelectedItem());

            return new RenamePlanner.PlanRequest(
                    modeRuleButton.isSelected() ? RenamePlanner.Mode.RULE : RenamePlanner.Mode.AUTO_DERIVE,
                    (RenamePlanner.BaseNameMode) baseNameCombo.getSelectedItem(),
                    kinds,
                    scopeSelectedButton.isSelected() ? RenamePlanner.Scope.SELECTED : RenamePlanner.Scope.ALL,
                    rule,
                    onlyChangedBox.isSelected());
        }

        void recomputePreview() {
            commitErrorText = null;
            final RenamePlanner.PlanRequest request = currentRequest();
            currentResult = RenamePlanner.plan(index, selection, request);
            tableModel.setRows(currentResult.rows());
            updatePreviewCard(request);
            updateFooterState();
        }

        private void updatePreviewCard(final RenamePlanner.PlanRequest request) {
            if (!currentResult.rows().isEmpty()) {
                previewCards.show(previewContainer, CARD_TABLE);
                return;
            }
            if (request.mode() == RenamePlanner.Mode.RULE && request.kinds().isEmpty()) {
                emptyStatePanel.showReason(RenameEmptyStatePanel.Reason.NO_TYPES_SELECTED, this::selectAllKinds);
            } else if (request.scope() == RenamePlanner.Scope.SELECTED && currentResult.matchedCount() == 0) {
                emptyStatePanel.showReason(RenameEmptyStatePanel.Reason.NO_SELECTION, () -> {
                    scopeAllButton.setSelected(true);
                    recomputePreview();
                });
            } else if (request.onlyChanged() && currentResult.matchedCount() > 0 && currentResult.changedCount() == 0) {
                emptyStatePanel.showReason(RenameEmptyStatePanel.Reason.NO_CHANGES, () -> {
                    onlyChangedBox.setSelected(false);
                    recomputePreview();
                });
            } else {
                emptyStatePanel.showReason(RenameEmptyStatePanel.Reason.NO_MATCHING_OBJECTS, null);
            }
            previewCards.show(previewContainer, CARD_EMPTY);
        }

        private void selectAllKinds() {
            suppressEvents = true;
            try {
                kindPartBox.setSelected(true);
                kindDeformerBox.setSelected(true);
                kindArtMeshBox.setSelected(true);
                kindParameterBox.setSelected(true);
            } finally {
                suppressEvents = false;
            }
            recomputePreview();
        }

        private void toggleSelectAll() {
            final List<RenamePlanner.UnifiedRow> selectable = new ArrayList<>();
            for (RenamePlanner.UnifiedRow row : currentResult.rows()) {
                if (row.changed() && row.valid()) selectable.add(row);
            }
            if (selectable.isEmpty()) return;
            final boolean allSelected =
                    selectable.stream().noneMatch(row -> manuallyUnchecked.contains(row.uniqueKey()));
            if (allSelected) {
                for (RenamePlanner.UnifiedRow row : selectable) manuallyUnchecked.add(row.uniqueKey());
            } else {
                for (RenamePlanner.UnifiedRow row : selectable) manuallyUnchecked.remove(row.uniqueKey());
            }
            tableModel.fireTableDataChanged();
            updateFooterState();
        }

        private void updateFooterState() {
            final int selectedCount = selectedRows().size();
            summaryLabel.setText(i18n.format(
                    "summary.counts", currentResult.matchedCount(), currentResult.changedCount(), selectedCount));
            if (currentResult.regexError().isPresent()) {
                errorLabel.setText(
                        i18n.format("error.regex", currentResult.regexError().get()));
            } else if (currentResult.invalidCount() > 0) {
                errorLabel.setText(i18n.format("error.invalidTargets", currentResult.invalidCount()));
            } else if (commitErrorText != null && !commitErrorText.isBlank()) {
                errorLabel.setText(commitErrorText);
            } else {
                errorLabel.setText(" ");
            }
            confirmButton.setEnabled(!currentResult.hasError() && selectedCount > 0);
        }

        /**
         * Returns the currently selected valid rename rows.
         *
         * @return immutable list of selected rows
         */
        public List<RenamePlanner.UnifiedRow> selectedRows() {
            final List<RenamePlanner.UnifiedRow> out = new ArrayList<>();
            for (RenamePlanner.UnifiedRow row : currentResult.rows()) {
                if (row.changed() && row.valid() && !manuallyUnchecked.contains(row.uniqueKey())) {
                    out.add(row);
                }
            }
            return List.copyOf(out);
        }

        void confirm() {
            if (closed.get()) return;
            final RenamePlanner.PlanRequest finalReq = currentRequest();
            final List<RenamePlanner.UnifiedRow> chosen = selectedRows();
            if (chosen.isEmpty()) return;
            final RenameApplyResult result = callback.onConfirm(finalReq, chosen);
            switch (result.status()) {
                case COMMITTED -> {
                    if (closed.compareAndSet(false, true)) {
                        dispose();
                    }
                }
                case STALE -> {
                    commitErrorText = null;
                    staleBanner.showBanner("banner.staleOnCommit");
                    updateFooterState();
                }
                case NO_MODEL -> {
                    commitErrorText = null;
                    staleBanner.showBanner("banner.noModel");
                    updateFooterState();
                }
                case FAILED -> {
                    commitErrorText = result.detail().isBlank()
                            ? i18n.text("error.applyFailedGeneric")
                            : i18n.format("error.applyFailed", result.detail());
                    updateFooterState();
                }
            }
        }

        void cancel() {
            if (!closed.compareAndSet(false, true)) return;
            final RenamePlanner.PlanRequest finalReq = currentRequest();
            dispose();
            callback.onCancel(finalReq);
        }

        /** Displays the stale-snapshot warning banner. */
        public void markStale() {
            staleBanner.showBanner("banner.stale");
        }

        /** Displays the no-active-model warning banner. */
        public void showNoModelBanner() {
            staleBanner.showBanner("banner.noModel");
        }

        /** Displays a refresh failure message in the footer error label. */
        public void showRefreshError() {
            commitErrorText = i18n.text("error.refreshFailed");
            updateFooterState();
        }

        /**
         * Updates the banner's refreshing indicator state.
         *
         * @param inFlight whether a background refresh is currently running
         */
        public void setRefreshing(final boolean inFlight) {
            staleBanner.setRefreshing(inFlight);
        }

        /**
         * Returns whether a background snapshot refresh is currently in flight.
         *
         * @return {@code true} if refreshing
         */
        public boolean isRefreshing() {
            return staleBanner.isRefreshing();
        }

        /**
         * Returns whether this dialog has been closed.
         *
         * @return {@code true} if closed
         */
        public boolean isClosed() {
            return closed.get();
        }

        /**
         * Applies a refreshed naming snapshot in place while preserving rules and surviving exclusions.
         *
         * @param nextIndex refreshed naming index
         * @param nextSelection refreshed selection filter
         */
        public void applyRefreshedSnapshot(
                final ModelNamingIndex nextIndex, final RenamePlanner.SelectionFilter nextSelection) {
            this.index = Objects.requireNonNull(nextIndex, "nextIndex");
            this.selection = nextSelection == null ? RenamePlanner.SelectionFilter.empty() : nextSelection;
            pruneRemovedUncheckedKeys(this.index);
            staleBanner.hideBanner();
            recomputePreview();
        }

        private void pruneRemovedUncheckedKeys(final ModelNamingIndex currentIndex) {
            if (manuallyUnchecked.isEmpty()) return;
            final Set<String> surviving = new HashSet<>();
            for (ModelNamingIndex.PartEntry p : currentIndex.parts()) {
                surviving.add(RenamePlanner.TargetKind.PART.name() + ":" + p.id().value());
            }
            for (ModelNamingIndex.DeformerEntry d : currentIndex.deformers()) {
                surviving.add(RenamePlanner.TargetKind.DEFORMER.name() + ":" + d.id().value());
            }
            for (ModelNamingIndex.ArtMeshEntry m : currentIndex.artMeshes()) {
                surviving.add(RenamePlanner.TargetKind.ART_MESH.name() + ":" + m.id().value());
            }
            for (ModelNamingIndex.ParameterEntry p : currentIndex.parameters()) {
                surviving.add(RenamePlanner.TargetKind.PARAMETER.name() + ":" + p.id().value());
            }
            manuallyUnchecked.retainAll(surviving);
        }

        /** Disposes the dialog during plugin disable/shutdown without invoking the apply callback. */
        public void disposeFromLifecycle() {
            if (closed.compareAndSet(false, true)) {
                dispose();
            }
        }

        // Package-private test accessors
        JRadioButton modeAutoButton() {
            return modeAutoButton;
        }

        /**
         * Returns the rule-mode radio button.
         *
         * @return rule-mode radio button
         */
        public JRadioButton modeRuleButton() {
            return modeRuleButton;
        }

        /**
         * Returns the all-objects scope radio button.
         *
         * @return all-objects scope radio button
         */
        public JRadioButton scopeAllButton() {
            return scopeAllButton;
        }

        /**
         * Returns the selected-objects scope radio button.
         *
         * @return selected-objects scope radio button
         */
        public JRadioButton scopeSelectedButton() {
            return scopeSelectedButton;
        }

        /**
         * Returns the part target-kind checkbox.
         *
         * @return part checkbox
         */
        public JCheckBox kindPartBox() {
            return kindPartBox;
        }

        /**
         * Returns the deformer target-kind checkbox.
         *
         * @return deformer checkbox
         */
        public JCheckBox kindDeformerBox() {
            return kindDeformerBox;
        }

        /**
         * Returns the art-mesh target-kind checkbox.
         *
         * @return art-mesh checkbox
         */
        public JCheckBox kindArtMeshBox() {
            return kindArtMeshBox;
        }

        /**
         * Returns the parameter target-kind checkbox.
         *
         * @return parameter checkbox
         */
        public JCheckBox kindParameterBox() {
            return kindParameterBox;
        }

        /**
         * Returns the only-changed filter checkbox.
         *
         * @return only-changed checkbox
         */
        public JCheckBox onlyChangedBox() {
            return onlyChangedBox;
        }

        /**
         * Returns the find pattern field.
         *
         * @return find text field
         */
        public JTextField findField() {
            return findField;
        }

        /**
         * Returns the replacement text field.
         *
         * @return replace text field
         */
        public JTextField replaceField() {
            return replaceField;
        }

        /**
         * Returns the regular-expression toggle checkbox.
         *
         * @return regex checkbox
         */
        public JCheckBox regexBox() {
            return regexBox;
        }

        JTextField addPrefixField() {
            return addPrefixField;
        }

        JTextField addSuffixField() {
            return addSuffixField;
        }

        /**
         * Returns the confirm action button.
         *
         * @return confirm button
         */
        public JButton confirmButton() {
            return confirmButton;
        }

        JButton cancelButton() {
            return cancelButton;
        }

        JLabel summaryLabel() {
            return summaryLabel;
        }

        /**
         * Returns the validation error label.
         *
         * @return error label
         */
        public JLabel errorLabel() {
            return errorLabel;
        }

        /**
         * Returns the preview table component.
         *
         * @return preview table
         */
        public JTable previewTable() {
            return table;
        }

        /**
         * Returns the stale-snapshot warning banner component.
         *
         * @return stale warning banner
         */
        public RenameStaleBanner staleBanner() {
            return staleBanner;
        }

        /**
         * Returns the contextual empty-state panel.
         *
         * @return empty-state panel
         */
        public RenameEmptyStatePanel emptyStatePanel() {
            return emptyStatePanel;
        }

        /**
         * Returns the mode configuration panel.
         *
         * @return configuration panel
         */
        public JPanel configPanel() {
            return configPanel;
        }

        /**
         * Returns an immutable snapshot of manually unchecked row keys.
         *
         * @return manually unchecked row keys
         */
        public Set<String> manuallyUncheckedKeys() {
            return Set.copyOf(manuallyUnchecked);
        }
    }
}
