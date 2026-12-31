package dev.turboism.plugin.deformerbatchrename.ui;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.Icon;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;

/**
 * Table model and theme-aware column renderers for the batch-rename preview table.
 */
final class RenamePreviewTableModel extends AbstractTableModel {
    private final PluginLocalization i18n;
    private final Set<String> manuallyUnchecked;
    private List<RenamePlanner.UnifiedRow> rows = List.of();

    RenamePreviewTableModel(final PluginLocalization i18n, final Set<String> manuallyUnchecked) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.manuallyUnchecked = Objects.requireNonNull(manuallyUnchecked, "manuallyUnchecked");
    }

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

    /** Configures column widths, theme-aware cell renderers, and select-all header click. */
    void configureColumns(final JTable table, final Map<CubismIcon, Icon> iconCache, final Runnable onToggleSelectAll) {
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
                final RenamePlanner.UnifiedRow row = rowAt(rowIndex);
                setIcon(iconCache.get(row.icon()));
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
                final RenamePlanner.UnifiedRow row = rowAt(rowIndex);
                if (!row.valid()) {
                    setForeground(isSelected ? tbl.getSelectionForeground() : TurboismThemeTokens.errorForeground());
                    setFont(getFont().deriveFont(Font.BOLD));
                    setText(
                            row.error() == RenamePlanner.ValidationError.EMPTY_NAME
                                    ? i18n.text("error.emptyName")
                                    : i18n.text("error.nameTooLong"));
                } else if (row.changed()) {
                    setForeground(isSelected ? tbl.getSelectionForeground() : TurboismThemeTokens.linkForeground());
                    setFont(getFont().deriveFont(Font.BOLD));
                    setText(row.target());
                } else {
                    setForeground(isSelected ? tbl.getSelectionForeground() : TurboismThemeTokens.textMuted());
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
                if (table.columnAtPoint(e.getPoint()) == 3) {
                    onToggleSelectAll.run();
                }
            }
        });
    }
}
