package dev.turboism.plugin.deformerbatchrename;

import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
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
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Detached preview description and unified multi-object batch rename Swing workbench dialog.
 *
 * <p>All UI updates are strictly event-driven from Swing listeners ({@code DocumentListener},
 * {@code ActionListener}, {@code ChangeListener}, {@code TableModelListener}) over the in-memory
 * {@link ModelNamingIndex} snapshot; no timers or polling loops are used.</p>
 */
final class RenameDialog {
    private RenameDialog() {}

    /** Receives user confirm, cancel, and in-place refresh requests from the workbench dialog. */
    interface Callback {
        DeformerBatchRenamePlugin.ApplyResult onConfirm(
                RenamePlanner.PlanRequest finalRequest, List<RenamePlanner.UnifiedRow> selectedRows);

        void onCancel(RenamePlanner.PlanRequest finalRequest);

        void onRefreshRequested();
    }

    /**
     * Event-driven Swing workbench for previewing and applying batch renames across Parts,
     * Deformers, ArtMeshes, and Parameters.
     */
    static final class WorkbenchDialog extends JDialog {
        private static final String CARD_AUTO = "auto";
        private static final String CARD_RULE = "rule";
        private static final String CARD_TABLE = "table";
        private static final String CARD_EMPTY = "empty";
        private static final int ICON_SIZE = 16;

        private final PluginLocalization i18n;
        private ModelNamingIndex index;
        private RenamePlanner.SelectionFilter selection;
        private final Callback callback;
        private final Map<CubismIcon, Icon> iconCache = new EnumMap<>(CubismIcon.class);
        private final Set<String> manuallyUnchecked = new HashSet<>();
        private final AtomicBoolean closed = new AtomicBoolean();
        private boolean suppressEvents;
        private String commitErrorText;

        // Top controls & stale banner
        private final RenameStaleBanner staleBanner;
        private final JRadioButton modeAutoButton;
        private final JRadioButton modeRuleButton;
        private final JRadioButton scopeAllButton;
        private final JRadioButton scopeSelectedButton;
        private final JCheckBox kindPartBox;
        private final JCheckBox kindDeformerBox;
        private final JCheckBox kindArtMeshBox;
        private final JCheckBox kindParameterBox;
        private final JCheckBox onlyChangedBox;

        // Mode config cards
        private final CardLayout configCards = new CardLayout();
        private final JPanel configPanel = new JPanel(configCards);
        private final JComboBox<RenamePlanner.BaseNameMode> baseNameCombo;

        // Rule controls
        private final JTextField findField = new JTextField(14);
        private final JTextField replaceField = new JTextField(14);
        private final JCheckBox regexBox;
        private final JCheckBox caseSensitiveBox;
        private final JTextField addPrefixField = new JTextField(10);
        private final JTextField addSuffixField = new JTextField(10);
        private final JTextField removePrefixField = new JTextField(10);
        private final JTextField removeSuffixField = new JTextField(10);
        private final JSpinner trimStartSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 256, 1));
        private final JSpinner trimEndSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 256, 1));
        private final JComboBox<RenamePlanner.CaseMode> caseCombo;
        private final JButton resetRulesButton;

        // Preview table, empty state & footer
        private final RenamePreviewTableModel tableModel;
        private final JTable table;
        private final CardLayout previewCards = new CardLayout();
        private final JPanel previewContainer = new JPanel(previewCards);
        private final RenameEmptyStatePanel emptyStatePanel;
        private final JLabel summaryLabel = new JLabel();
        private final JLabel errorLabel = new JLabel();
        private final JButton confirmButton;
        private final JButton cancelButton;

        private RenamePlanner.PlanResult currentResult =
                new RenamePlanner.PlanResult(List.of(), 0, 0, 0, Optional.empty());

        WorkbenchDialog(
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

            loadIcons(uiResources);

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

        private void loadIcons(final UiResourceService uiResources) {
            if (uiResources == null) return;
            for (CubismIcon icon : List.of(
                    CubismIcon.PART,
                    CubismIcon.WARP_DEFORMER,
                    CubismIcon.ROTATION_DEFORMER,
                    CubismIcon.ART_MESH,
                    CubismIcon.PARAMETER)) {
                try {
                    uiResources
                            .iconImage(new UiIconRef(icon))
                            .map(WorkbenchDialog::toSwingIcon)
                            .ifPresent(swingIcon -> iconCache.put(icon, swingIcon));
                } catch (RuntimeException ignored) {
                    // Fall back to localized text label when an icon is unavailable.
                }
            }
        }

        private static Icon toSwingIcon(final UiRasterImage raster) {
            final BufferedImage src = new BufferedImage(raster.width(), raster.height(), BufferedImage.TYPE_INT_ARGB);
            src.setRGB(0, 0, raster.width(), raster.height(), raster.argb(), 0, raster.width());
            if (raster.width() == ICON_SIZE && raster.height() == ICON_SIZE) {
                return new ImageIcon(src);
            }
            final BufferedImage scaled = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = scaled.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(src, 0, 0, ICON_SIZE, ICON_SIZE, null);
            } finally {
                g.dispose();
            }
            return new ImageIcon(scaled);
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
            bar.add(boldLabel(i18n.text("mode.label")), gbc);
            gbc.gridx = 1;
            bar.add(modeAutoButton, gbc);
            gbc.gridx = 2;
            bar.add(modeRuleButton, gbc);

            gbc.gridx = 3;
            gbc.insets = new Insets(2, 16, 2, 4);
            bar.add(boldLabel(i18n.text("scope.label")), gbc);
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
            typesRow.add(boldLabel(i18n.text("types.label")));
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
            configPanel.add(buildRulePanel(), CARD_RULE);
            top.add(configPanel, BorderLayout.SOUTH);
            return top;
        }

        private JPanel buildAutoDerivePanel() {
            final JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
            panel.add(new JLabel(i18n.text("base.label")));
            panel.add(baseNameCombo);
            return panel;
        }

        private JPanel buildRulePanel() {
            final JPanel panel = new JPanel(new GridBagLayout());
            final GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(3, 4, 3, 4);
            gbc.anchor = GridBagConstraints.WEST;

            // Row 0: Find / Replace / Regex / Case-sensitive
            gbc.gridy = 0;
            gbc.gridx = 0;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.find")), gbc);
            gbc.gridx = 1;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            panel.add(findField, gbc);

            gbc.gridx = 2;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.replace")), gbc);
            gbc.gridx = 3;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            panel.add(replaceField, gbc);

            gbc.gridx = 4;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(regexBox, gbc);
            gbc.gridx = 5;
            panel.add(caseSensitiveBox, gbc);

            // Row 1: Add prefix / Add suffix
            gbc.gridy = 1;
            gbc.gridx = 0;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.addPrefix")), gbc);
            gbc.gridx = 1;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            panel.add(addPrefixField, gbc);

            gbc.gridx = 2;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.addSuffix")), gbc);
            gbc.gridx = 3;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            panel.add(addSuffixField, gbc);

            // Row 2: Remove prefix / Remove suffix
            gbc.gridy = 2;
            gbc.gridx = 0;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.removePrefix")), gbc);
            gbc.gridx = 1;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            panel.add(removePrefixField, gbc);

            gbc.gridx = 2;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.removeSuffix")), gbc);
            gbc.gridx = 3;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            panel.add(removeSuffixField, gbc);

            // Row 3: Trim start / Trim end / Case / Reset
            trimStartSpinner.setPreferredSize(new Dimension(72, trimStartSpinner.getPreferredSize().height));
            trimEndSpinner.setPreferredSize(new Dimension(72, trimEndSpinner.getPreferredSize().height));

            gbc.gridy = 3;
            gbc.gridx = 0;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(i18n.text("rule.trimStart")), gbc);
            gbc.gridx = 1;
            panel.add(trimStartSpinner, gbc);

            gbc.gridx = 2;
            panel.add(new JLabel(i18n.text("rule.trimEnd")), gbc);
            gbc.gridx = 3;
            panel.add(trimEndSpinner, gbc);

            final JPanel casePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            casePanel.add(new JLabel(i18n.text("rule.case")));
            casePanel.add(caseCombo);
            gbc.gridx = 4;
            panel.add(casePanel, gbc);

            gbc.gridx = 5;
            gbc.anchor = GridBagConstraints.EAST;
            panel.add(resetRulesButton, gbc);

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

        private static JLabel boldLabel(final String text) {
            final JLabel label = new JLabel(text);
            label.setFont(label.getFont().deriveFont(Font.BOLD));
            label.setHorizontalAlignment(SwingConstants.LEFT);
            return label;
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
            getRootPane()
                    .registerKeyboardAction(
                            e -> cancel(),
                            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                            JComponent.WHEN_IN_FOCUSED_WINDOW);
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

        List<RenamePlanner.UnifiedRow> selectedRows() {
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
            final DeformerBatchRenamePlugin.ApplyResult result = callback.onConfirm(finalReq, chosen);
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

        void markStale() {
            staleBanner.showBanner("banner.stale");
        }

        void showNoModelBanner() {
            staleBanner.showBanner("banner.noModel");
        }

        void showRefreshError() {
            commitErrorText = i18n.text("error.refreshFailed");
            updateFooterState();
        }

        void setRefreshing(final boolean inFlight) {
            staleBanner.setRefreshing(inFlight);
        }

        boolean isRefreshing() {
            return staleBanner.isRefreshing();
        }

        boolean isClosed() {
            return closed.get();
        }

        void applyRefreshedSnapshot(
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
        void disposeFromLifecycle() {
            if (closed.compareAndSet(false, true)) {
                dispose();
            }
        }

        // Package-private test accessors
        JRadioButton modeAutoButton() {
            return modeAutoButton;
        }

        JRadioButton modeRuleButton() {
            return modeRuleButton;
        }

        JRadioButton scopeAllButton() {
            return scopeAllButton;
        }

        JRadioButton scopeSelectedButton() {
            return scopeSelectedButton;
        }

        JCheckBox kindPartBox() {
            return kindPartBox;
        }

        JCheckBox kindDeformerBox() {
            return kindDeformerBox;
        }

        JCheckBox kindArtMeshBox() {
            return kindArtMeshBox;
        }

        JCheckBox kindParameterBox() {
            return kindParameterBox;
        }

        JCheckBox onlyChangedBox() {
            return onlyChangedBox;
        }

        JTextField findField() {
            return findField;
        }

        JTextField replaceField() {
            return replaceField;
        }

        JCheckBox regexBox() {
            return regexBox;
        }

        JTextField addPrefixField() {
            return addPrefixField;
        }

        JTextField addSuffixField() {
            return addSuffixField;
        }

        JButton confirmButton() {
            return confirmButton;
        }

        JButton cancelButton() {
            return cancelButton;
        }

        JLabel summaryLabel() {
            return summaryLabel;
        }

        JLabel errorLabel() {
            return errorLabel;
        }

        JTable previewTable() {
            return table;
        }

        RenameStaleBanner staleBanner() {
            return staleBanner;
        }

        RenameEmptyStatePanel emptyStatePanel() {
            return emptyStatePanel;
        }

        JPanel configPanel() {
            return configPanel;
        }

        Set<String> manuallyUncheckedKeys() {
            return Set.copyOf(manuallyUnchecked);
        }
    }
}
