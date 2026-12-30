package dev.turboism.plugin.deformerbatchrename.ui;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;

/**
 * Detached preview description and unified multi-object batch rename Swing workbench dialog.
 *
 * <p>All UI updates are strictly event-driven from Swing listeners ({@code DocumentListener},
 * {@code ActionListener}, {@code ChangeListener}, {@code TableModelListener}) over the in-memory
 * {@link ModelNamingIndex} snapshot; no timers or polling loops are used.</p>
 */
public final class RenameDialog {
    private RenameDialog() {}

    /** Receives the outcome when the workbench closes via Confirm or Cancel. */
    @FunctionalInterface
    public interface Callback {
        /**
         * Called when the workbench closes.
         *
         * @param accepted whether the user confirmed the rename
         * @param finalRequest final rename request configuration
         * @param selectedRows rows selected to be applied
         */
        void onClose(
                boolean accepted, RenamePlanner.PlanRequest finalRequest, List<RenamePlanner.UnifiedRow> selectedRows);
    }

    /**
     * Event-driven Swing workbench for previewing and applying batch renames across Parts,
     * Deformers, ArtMeshes, and Parameters.
     */
    public static final class WorkbenchDialog extends JDialog {
        private static final String CARD_AUTO = "auto";
        private static final String CARD_RULE = "rule";
        private static final int ICON_SIZE = 16;

        private final transient PluginLocalization i18n;
        private final transient ModelNamingIndex index;
        private final transient RenamePlanner.SelectionFilter selection;
        private final transient Callback callback;
        private final transient Map<CubismIcon, Icon> iconCache = new EnumMap<>(CubismIcon.class);
        private final transient Set<String> manuallyUnchecked = new HashSet<>();
        private final transient AtomicBoolean closed = new AtomicBoolean();
        private transient boolean suppressEvents;

        // Top controls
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

        // Preview table & footer
        private final transient PreviewTableModel tableModel;
        private final transient JTable table;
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

            loadIcons(uiResources);

            final RenamePlanner.PlanRequest init =
                    initialRequest == null ? RenamePlanner.PlanRequest.defaultRequest() : initialRequest;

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
            tableModel = new PreviewTableModel();
            table = new JTable(tableModel);
            table.setRowHeight(24);
            table.setFillsViewportHeight(true);
            table.getTableHeader().setReorderingAllowed(false);
            configureColumns();

            // Buttons
            confirmButton = new JButton(i18n.text("button.confirm"));
            cancelButton = new JButton(i18n.text("button.cancel"));

            // Layout
            final JPanel root = new JPanel(new BorderLayout(8, 8));
            root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
            root.add(buildTopPanel(), BorderLayout.NORTH);
            root.add(new JScrollPane(table), BorderLayout.CENTER);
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

            top.add(bar, BorderLayout.NORTH);

            // Config cards
            configPanel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEtchedBorder(), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
            configPanel.add(buildAutoDerivePanel(), CARD_AUTO);
            configPanel.add(buildRulePanel(), CARD_RULE);
            top.add(configPanel, BorderLayout.CENTER);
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
            errorLabel.setForeground(new Color(0xCC, 0x33, 0x33));
            statusPanel.add(errorLabel, BorderLayout.SOUTH);
            footer.add(statusPanel, BorderLayout.CENTER);

            final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            buttons.add(cancelButton);
            buttons.add(confirmButton);
            footer.add(buttons, BorderLayout.EAST);
            return footer;
        }

        private void configureColumns() {
            final TableColumn typeCol = table.getColumnModel().getColumn(0);
            typeCol.setPreferredWidth(115);
            typeCol.setMinWidth(95);
            typeCol.setMaxWidth(150);
            typeCol.setCellRenderer(new DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(
                        final JTable tbl,
                        final Object value,
                        final boolean isSelected,
                        final boolean hasFocus,
                        final int rowIndex,
                        final int column) {
                    super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, rowIndex, column);
                    final RenamePlanner.UnifiedRow row = tableModel.rowAt(rowIndex);
                    final Icon icon = iconCache.get(row.icon());
                    setIcon(icon);
                    setText(i18n.text(row.typeKey()));
                    setIconTextGap(6);
                    return this;
                }
            });

            final TableColumn origCol = table.getColumnModel().getColumn(1);
            origCol.setPreferredWidth(260);

            final TableColumn targetCol = table.getColumnModel().getColumn(2);
            targetCol.setPreferredWidth(280);
            targetCol.setCellRenderer(new DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(
                        final JTable tbl,
                        final Object value,
                        final boolean isSelected,
                        final boolean hasFocus,
                        final int rowIndex,
                        final int column) {
                    super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, rowIndex, column);
                    final RenamePlanner.UnifiedRow row = tableModel.rowAt(rowIndex);
                    if (!row.valid()) {
                        setForeground(isSelected ? tbl.getSelectionForeground() : new Color(0xCC, 0x33, 0x33));
                        setFont(getFont().deriveFont(Font.BOLD));
                        setText(
                                row.error() == RenamePlanner.ValidationError.EMPTY_NAME
                                        ? i18n.text("error.emptyName")
                                        : i18n.text("error.nameTooLong"));
                    } else if (row.changed()) {
                        setForeground(
                                isSelected ? tbl.getSelectionForeground() : accentForeground(tbl.getForeground()));
                        setFont(getFont().deriveFont(Font.BOLD));
                        setText(row.target());
                    } else {
                        setForeground(isSelected ? tbl.getSelectionForeground() : mutedForeground(tbl.getForeground()));
                        setFont(getFont().deriveFont(Font.PLAIN));
                        setText(row.target());
                    }
                    return this;
                }
            });

            final TableColumn applyCol = table.getColumnModel().getColumn(3);
            applyCol.setPreferredWidth(120);
            applyCol.setMinWidth(90);
            applyCol.setMaxWidth(150);

            table.getTableHeader().addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(final MouseEvent e) {
                    final int col = table.columnAtPoint(e.getPoint());
                    if (col == 3) {
                        toggleSelectAll();
                    }
                }
            });
        }

        private static Color accentForeground(final Color base) {
            if (base == null) return new Color(0x1B, 0x6E, 0xC2);
            final int luminance = (base.getRed() * 299 + base.getGreen() * 587 + base.getBlue() * 114) / 1000;
            return luminance > 140 ? new Color(0x6C, 0xB6, 0xFF) : new Color(0x0B, 0x57, 0xD0);
        }

        private static Color mutedForeground(final Color base) {
            final Color disabled = UIManager.getColor("Label.disabledForeground");
            if (disabled != null) return disabled;
            return base != null ? base : Color.GRAY;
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

            confirmButton.addActionListener(e -> finish(true));
            cancelButton.addActionListener(e -> finish(false));

            addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(final WindowEvent e) {
                    finish(false);
                }
            });
            SwingDialogShortcuts.installEscapeToDispose(this, () -> finish(false));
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
            currentResult = RenamePlanner.plan(index, selection, currentRequest());
            tableModel.setRows(currentResult.rows());
            updateFooterState();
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

        void finish(final boolean accepted) {
            if (!closed.compareAndSet(false, true)) return;
            final RenamePlanner.PlanRequest finalReq = currentRequest();
            final List<RenamePlanner.UnifiedRow> chosen = accepted ? selectedRows() : List.of();
            dispose();
            callback.onClose(accepted, finalReq, chosen);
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

        JTable previewTable() {
            return table;
        }

        private final class PreviewTableModel extends AbstractTableModel {
            private List<RenamePlanner.UnifiedRow> rows = List.of();

            void setRows(final List<RenamePlanner.UnifiedRow> next) {
                this.rows = next;
                fireTableDataChanged();
            }

            RenamePlanner.UnifiedRow rowAt(final int rowIndex) {
                return rows.get(rowIndex);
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
                    case 0 -> i18n.text("column.type");
                    case 1 -> i18n.text("column.original");
                    case 2 -> i18n.text("column.target");
                    case 3 -> i18n.text("column.apply");
                    default -> "";
                };
            }

            @Override
            public Class<?> getColumnClass(final int columnIndex) {
                return columnIndex == 3 ? Boolean.class : String.class;
            }

            @Override
            public boolean isCellEditable(final int rowIndex, final int columnIndex) {
                if (columnIndex != 3) return false;
                final RenamePlanner.UnifiedRow row = rows.get(rowIndex);
                return row.changed() && row.valid();
            }

            @Override
            public Object getValueAt(final int rowIndex, final int columnIndex) {
                final RenamePlanner.UnifiedRow row = rows.get(rowIndex);
                return switch (columnIndex) {
                    case 0 -> i18n.text(row.typeKey());
                    case 1 -> row.original();
                    case 2 -> row.target();
                    case 3 -> row.changed() && row.valid() && !manuallyUnchecked.contains(row.uniqueKey());
                    default -> "";
                };
            }

            @Override
            public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
                if (columnIndex != 3 || !(aValue instanceof Boolean selected)) return;
                final RenamePlanner.UnifiedRow row = rows.get(rowIndex);
                if (!row.changed() || !row.valid()) return;
                if (selected) {
                    manuallyUnchecked.remove(row.uniqueKey());
                } else {
                    manuallyUnchecked.add(row.uniqueKey());
                }
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }
}
