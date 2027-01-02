package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState;
import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MappingFilter;
import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MappingRow;
import dev.turboism.plugin.modeltemplateworkbench.domain.ArtMeshMappingState.MatchOrigin;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplatePreview;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.text.MessageFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;

/**
 * Dry-run ArtMesh mapping inspection and inline editing panel backed by {@link ArtMeshMappingState}.
 */
public final class MappingPreviewPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int COL_TEMPLATE_MESH = 0;
    private static final int COL_TARGET_MESH = 1;
    private static final int COL_STATUS = 2;

    private final transient Function<String, String> text;
    private final transient Runnable refreshPreviewAction;
    private final transient String unmappedOptionLabel;

    private final transient JPanel staleBanner = new JPanel(new BorderLayout(8, 0));
    private final transient JLabel staleBannerLabel = new JLabel();
    private final transient JLabel summaryLabel = new JLabel();
    private final transient JComboBox<FilterItem> filterCombo = new JComboBox<>();
    private final transient JCheckBox replaceAutoCheckbox = new JCheckBox();
    private final transient JLabel replaceAutoHintLabel = new JLabel();
    private final transient JButton clearRowButton;
    private final transient JButton resetAutoButton;
    private final transient JButton refreshPreviewButton;
    private final transient MappingTableModel tableModel;
    private final transient JTable mappingTable;

    private transient ArtMeshMappingState mappingState;
    private transient boolean stale;

    /**
     * Creates the dry-run ArtMesh mapping preview panel.
     *
     * @param text localization function
     * @param refreshPreviewAction callback invoked when the user requests a fresh preview
     */
    public MappingPreviewPanel(final Function<String, String> text, final Runnable refreshPreviewAction) {
        super(new BorderLayout(0, 8));
        this.text = Objects.requireNonNull(text, "text");
        this.refreshPreviewAction = Objects.requireNonNull(refreshPreviewAction, "refreshPreviewAction");
        this.unmappedOptionLabel = text.apply("mapping.option.unmapped");

        setOpaque(false);

        filterCombo.addItem(new FilterItem(MappingFilter.ALL, text.apply("mapping.filter.all")));
        filterCombo.addItem(new FilterItem(MappingFilter.MATCHED, text.apply("mapping.filter.matched")));
        filterCombo.addItem(new FilterItem(MappingFilter.UNMATCHED, text.apply("mapping.filter.unmatched")));
        filterCombo.addActionListener(e -> reloadTableRows());

        replaceAutoCheckbox.setText(text.apply("mapping.replaceAuto.label"));
        replaceAutoCheckbox.setToolTipText(text.apply("mapping.replaceAuto.tooltip"));
        replaceAutoCheckbox.setSelected(true);
        replaceAutoCheckbox.setOpaque(false);

        replaceAutoHintLabel.setText(text.apply("mapping.replaceAuto.forcedHint"));
        replaceAutoHintLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        replaceAutoHintLabel.setVisible(false);

        clearRowButton = new JButton(text.apply("mapping.button.clearRow"));
        clearRowButton.addActionListener(e -> clearSelectedRowMapping());

        resetAutoButton = new JButton(text.apply("mapping.button.resetAuto"));
        resetAutoButton.addActionListener(e -> resetToAutoMappings());

        refreshPreviewButton = new JButton(text.apply("mapping.button.refreshPreview"));
        refreshPreviewButton.addActionListener(e -> refreshPreviewAction.run());

        this.tableModel = new MappingTableModel(text, unmappedOptionLabel, this::onCellEdited);
        this.mappingTable = new JTable(tableModel);
        configureTable();

        buildLayout();
        clearPreview(text.apply("mapping.placeholder.selectTemplate"));
    }

    /**
     * Loads a fresh native dry-run preview into the panel and clears the stale indicator.
     *
     * @param preview native template preview
     */
    public void setPreview(final TemplatePreview preview) {
        Objects.requireNonNull(preview, "preview");
        commitActiveEdit();
        this.mappingState = new ArtMeshMappingState(preview);
        this.stale = false;
        staleBanner.setVisible(false);
        installTargetMeshEditor(preview.targetArtMeshIds());
        reloadTableRows();
        updateControlsEnabled();
    }

    /**
     * Clears the current preview and shows an informational message in the summary strip.
     *
     * @param placeholderMessage status message to display
     */
    public void clearPreview(final String placeholderMessage) {
        commitActiveEdit();
        this.mappingState = null;
        this.stale = false;
        staleBanner.setVisible(false);
        tableModel.setRows(List.of());
        summaryLabel.setText(placeholderMessage == null ? "" : placeholderMessage);
        updateControlsEnabled();
    }

    /**
     * Marks the displayed preview as stale and reveals the one-click re-preview banner.
     */
    public void markStale() {
        if (mappingState == null) {
            return;
        }
        this.stale = true;
        staleBanner.setVisible(true);
        revalidate();
        repaint();
    }

    /**
     * Returns whether the displayed preview is marked stale.
     *
     * @return {@code true} if stale
     */
    public boolean isStale() {
        return stale;
    }

    /**
     * Returns the current mapping state if a preview is loaded.
     *
     * @return optional mapping state
     */
    public Optional<ArtMeshMappingState> mappingState() {
        return Optional.ofNullable(mappingState);
    }

    /**
     * Returns whether the loaded preview currently has any manual edits diverging from native
     * auto-pairings.
     *
     * @return {@code true} if manual edits exist
     */
    public boolean hasManualEdits() {
        return mappingState != null && mappingState.hasManualEdits();
    }

    /**
     * Returns whether the loaded preview has manual edits that have not yet been applied.
     *
     * @return {@code true} if unapplied manual edits exist
     */
    public boolean hasUnappliedManualEdits() {
        return mappingState != null && mappingState.hasUnappliedManualEdits();
    }

    /**
     * Marks any current manual edits as applied.
     */
    public void markManualEditsApplied() {
        if (mappingState != null) {
            mappingState.markApplied();
        }
    }

    /**
     * Returns whether {@code replaceAutoMappings} is enabled or forced because native auto-mappings
     * were cleared or rebound.
     *
     * @return {@code true} when replacing native auto-mappings
     */
    public boolean isReplaceAutoMappings() {
        return replaceAutoCheckbox.isSelected() || isReplaceAutoForced();
    }

    /**
     * Sets the {@code replaceAutoMappings} checkbox state. When native auto-mappings have been
     * cleared or rebound, replacement remains forced on.
     *
     * @param replaceAuto desired state
     */
    public void setReplaceAutoMappings(final boolean replaceAuto) {
        replaceAutoCheckbox.setSelected(replaceAuto || isReplaceAutoForced());
        updateControlsEnabled();
    }

    /**
     * Returns whether {@code replaceAutoMappings} is currently forced on because one or more native
     * auto-pairings were cleared or rebound.
     *
     * @return {@code true} when replacement is forced on
     */
    public boolean isReplaceAutoForced() {
        return mappingState != null && mappingState.hasClearedOrReboundAutoMappings();
    }

    /**
     * Commits any active inline cell edit in the mapping table so pending edits are reflected in
     * {@link #mappingState()}.
     */
    public void commitActiveEdit() {
        final TableCellEditor editor = mappingTable.getCellEditor();
        if (editor != null) {
            editor.stopCellEditing();
        }
    }

    /**
     * Selects the active row filter programmatically.
     *
     * @param filter desired filter
     */
    public void setMappingFilter(final MappingFilter filter) {
        final MappingFilter target = filter == null ? MappingFilter.ALL : filter;
        for (int i = 0; i < filterCombo.getItemCount(); i++) {
            if (filterCombo.getItemAt(i).filter() == target) {
                filterCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    /**
     * Returns the number of rows currently displayed in the mapping table.
     *
     * @return displayed row count
     */
    public int displayedRowCount() {
        return tableModel.getRowCount();
    }

    /**
     * Reassigns a mapping row programmatically and refreshes the table and summary.
     *
     * @param templateArtMeshId template ArtMesh ID
     * @param targetArtMeshId target ArtMesh ID, or {@code null} to clear
     */
    public void reassignMapping(final String templateArtMeshId, final String targetArtMeshId) {
        if (mappingState == null) {
            return;
        }
        mappingState.setMapping(templateArtMeshId, targetArtMeshId);
        reloadTableRows();
    }

    /**
     * Resets all rows to native auto-pairings and refreshes the table and summary.
     */
    public void resetToAutoMappings() {
        if (mappingState == null) {
            return;
        }
        commitActiveEdit();
        mappingState.resetToAutoMappings();
        reloadTableRows();
    }

    JTable mappingTableForTest() {
        return mappingTable;
    }

    private void buildLayout() {
        final JPanel headerStack = new JPanel(new BorderLayout(0, 6));
        headerStack.setOpaque(false);

        final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
        staleBanner.setBackground(warn.background());
        staleBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        staleBannerLabel.setText(text.apply("mapping.stale.banner"));
        staleBannerLabel.setForeground(warn.foreground());
        final JButton repreviewBtn = new JButton(text.apply("mapping.stale.repreviewButton"));
        repreviewBtn.addActionListener(e -> refreshPreviewAction.run());
        staleBanner.add(staleBannerLabel, BorderLayout.CENTER);
        staleBanner.add(repreviewBtn, BorderLayout.EAST);
        staleBanner.setVisible(false);
        headerStack.add(staleBanner, BorderLayout.NORTH);

        summaryLabel.setFont(summaryLabel.getFont().deriveFont(Font.BOLD));
        headerStack.add(summaryLabel, BorderLayout.CENTER);

        final JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toolbar.setOpaque(false);
        toolbar.add(new JLabel(text.apply("mapping.filter.label")));
        toolbar.add(filterCombo);
        toolbar.add(clearRowButton);
        toolbar.add(resetAutoButton);
        toolbar.add(refreshPreviewButton);
        headerStack.add(toolbar, BorderLayout.SOUTH);

        add(headerStack, BorderLayout.NORTH);

        final JScrollPane scrollPane = new JScrollPane(mappingTable);
        scrollPane.setPreferredSize(new Dimension(560, 240));
        scrollPane.setBorder(BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()));
        add(scrollPane, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        footer.setOpaque(false);
        footer.add(replaceAutoCheckbox);
        footer.add(replaceAutoHintLabel);
        add(footer, BorderLayout.SOUTH);
    }

    private void configureTable() {
        mappingTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        mappingTable.setRowHeight(24);
        mappingTable.setFillsViewportHeight(true);
        mappingTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        mappingTable.getSelectionModel().addListSelectionListener(e -> updateControlsEnabled());
        mappingTable.getColumnModel().getColumn(COL_STATUS).setCellRenderer(new OriginCellRenderer(text));
    }

    private void installTargetMeshEditor(final List<String> targetArtMeshIds) {
        final DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement(unmappedOptionLabel);
        for (final String targetId : targetArtMeshIds) {
            model.addElement(targetId);
        }
        final JComboBox<String> editorCombo = new JComboBox<>(model);
        mappingTable.getColumnModel().getColumn(COL_TARGET_MESH).setCellEditor(new DefaultCellEditor(editorCombo));
    }

    private void onCellEdited(final String templateArtMeshId, final String newTargetId) {
        if (mappingState == null) {
            return;
        }
        mappingState.setMapping(templateArtMeshId, newTargetId);
        reloadTableRows();
    }

    private void clearSelectedRowMapping() {
        final int selected = mappingTable.getSelectedRow();
        if (mappingState == null || selected < 0 || selected >= tableModel.getRowCount()) {
            return;
        }
        commitActiveEdit();
        final MappingRow row = tableModel.rowAt(selected);
        mappingState.clearMapping(row.templateArtMeshId());
        reloadTableRows();
    }

    private void reloadTableRows() {
        if (mappingState == null) {
            tableModel.setRows(List.of());
            updateControlsEnabled();
            return;
        }
        final FilterItem selectedFilter = (FilterItem) filterCombo.getSelectedItem();
        final MappingFilter filter = selectedFilter == null ? MappingFilter.ALL : selectedFilter.filter();
        tableModel.setRows(mappingState.filteredRows(filter));
        final TemplatePreview p = mappingState.preview();
        summaryLabel.setText(MessageFormat.format(
                text.apply("mapping.summary"),
                mappingState.matchedCount(),
                mappingState.totalCount(),
                mappingState.unmatchedCount(),
                p.targetArtMeshIds().size(),
                p.templateDeformerIds().size(),
                p.templateParameterIds().size()));
        updateControlsEnabled();
    }

    private void updateControlsEnabled() {
        final boolean hasPreview = mappingState != null;
        final boolean forcedReplaceAuto = isReplaceAutoForced();
        filterCombo.setEnabled(hasPreview);
        resetAutoButton.setEnabled(hasPreview);
        if (forcedReplaceAuto) {
            replaceAutoCheckbox.setSelected(true);
            replaceAutoCheckbox.setEnabled(false);
            replaceAutoCheckbox.setToolTipText(text.apply("mapping.replaceAuto.forcedTooltip"));
            replaceAutoHintLabel.setVisible(true);
        } else {
            replaceAutoCheckbox.setEnabled(hasPreview);
            replaceAutoCheckbox.setToolTipText(text.apply("mapping.replaceAuto.tooltip"));
            replaceAutoHintLabel.setVisible(false);
        }
        clearRowButton.setEnabled(hasPreview && mappingTable.getSelectedRow() >= 0);
    }

    private record FilterItem(MappingFilter filter, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    @FunctionalInterface
    private interface MappingEditCallback {
        void onEdited(String templateArtMeshId, String newTargetId);
    }

    private static final class MappingTableModel extends AbstractTableModel {

        private static final long serialVersionUID = 1L;
        private final transient Function<String, String> text;
        private final transient String unmappedOptionLabel;
        private final transient MappingEditCallback editCallback;
        private transient List<MappingRow> rows = List.of();

        private MappingTableModel(
                final Function<String, String> text,
                final String unmappedOptionLabel,
                final MappingEditCallback editCallback) {
            this.text = text;
            this.unmappedOptionLabel = unmappedOptionLabel;
            this.editCallback = editCallback;
        }

        private void setRows(final List<MappingRow> rows) {
            this.rows = rows == null ? List.of() : List.copyOf(rows);
            fireTableDataChanged();
        }

        private MappingRow rowAt(final int index) {
            return rows.get(index);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(final int column) {
            return switch (column) {
                case COL_TEMPLATE_MESH -> text.apply("mapping.column.templateMesh");
                case COL_TARGET_MESH -> text.apply("mapping.column.targetMesh");
                case COL_STATUS -> text.apply("mapping.column.status");
                default -> "";
            };
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            return columnIndex == COL_TARGET_MESH;
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final MappingRow row = rows.get(rowIndex);
            return switch (columnIndex) {
                case COL_TEMPLATE_MESH -> row.templateArtMeshId();
                case COL_TARGET_MESH -> row.targetArtMeshId() == null ? unmappedOptionLabel : row.targetArtMeshId();
                case COL_STATUS -> row.origin();
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
            if (columnIndex != COL_TARGET_MESH || rowIndex < 0 || rowIndex >= rows.size()) {
                return;
            }
            final String templateId = rows.get(rowIndex).templateArtMeshId();
            final String selected = aValue == null ? null : aValue.toString();
            final String resolved = unmappedOptionLabel.equals(selected) ? null : selected;
            editCallback.onEdited(templateId, resolved);
        }
    }

    private static final class OriginCellRenderer extends DefaultTableCellRenderer {

        private static final long serialVersionUID = 1L;
        private final transient Function<String, String> text;

        private OriginCellRenderer(final Function<String, String> text) {
            this.text = text;
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable table,
                final Object value,
                final boolean isSelected,
                final boolean hasFocus,
                final int row,
                final int column) {
            final Component comp = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (value instanceof MatchOrigin origin) {
                setText(
                        switch (origin) {
                            case AUTO -> text.apply("mapping.status.auto");
                            case MANUAL -> text.apply("mapping.status.manual");
                            case UNMATCHED -> text.apply("mapping.status.unmatched");
                        });
                if (!isSelected) {
                    setForeground(
                            origin == MatchOrigin.UNMATCHED
                                    ? TurboismThemeTokens.warningBanner().foreground()
                                    : TurboismThemeTokens.textPrimary());
                }
            }
            return comp;
        }
    }
}
