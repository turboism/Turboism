package dev.turboism.shell.updates;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;

/** Table model presenting the optional framework row followed by planned plugin update rows. */
final class PluginSelectionTableModel extends AbstractTableModel {

    private final String[] columns = {"select", "name", "current", "target", "status"};
    private final PluginLocalization i18n;
    private final Supplier<String> localVersionSupplier;
    private final BooleanSupplier editableGuard;
    private final Supplier<CoordinatedPluginUpdateService> coordinatedServiceSupplier;
    private final Runnable onSelectionToggled;
    private final Runnable onEmptyNotesRefresh;
    private JTable pluginTable;
    List<PluginUpdateRow> rows = List.of();
    private List<PluginUpdateRow> visibleRows = List.of();
    private String frameworkVersion = "";

    PluginSelectionTableModel(
            final PluginLocalization i18n,
            final Supplier<String> localVersionSupplier,
            final BooleanSupplier editableGuard,
            final Supplier<CoordinatedPluginUpdateService> coordinatedServiceSupplier,
            final Runnable onSelectionToggled,
            final Runnable onEmptyNotesRefresh) {
        this.i18n = i18n;
        this.localVersionSupplier = localVersionSupplier;
        this.editableGuard = editableGuard;
        this.coordinatedServiceSupplier = coordinatedServiceSupplier;
        this.onSelectionToggled = onSelectionToggled;
        this.onEmptyNotesRefresh = onEmptyNotesRefresh;
    }

    void bindTable(final JTable table) {
        this.pluginTable = table;
    }

    boolean isFramework(final int index) {
        return !frameworkVersion.isEmpty() && index == 0;
    }

    boolean frameworkSelected() {
        return !frameworkVersion.isEmpty();
    }

    PluginUpdateRow pluginAt(final int index) {
        return visibleRows.get(index - (frameworkVersion.isEmpty() ? 0 : 1));
    }

    private String selectionKey() {
        if (pluginTable == null) return "";
        final int selected = pluginTable.getSelectedRow();
        if (selected < 0 || selected >= getRowCount()) return "";
        return isFramework(selected)
                ? CorePluginManagement.CORE_PLUGIN_ID
                : pluginAt(selected).pluginId();
    }

    private void refresh(final String selectedKey) {
        fireTableDataChanged();
        if (pluginTable == null) return;
        for (int row = 0; row < getRowCount(); row++) {
            final String key = isFramework(row)
                    ? CorePluginManagement.CORE_PLUGIN_ID
                    : pluginAt(row).pluginId();
            if (key.equals(selectedKey)) {
                pluginTable.setRowSelectionInterval(row, row);
                return;
            }
        }
        if (getRowCount() > 0) pluginTable.setRowSelectionInterval(0, 0);
        else onEmptyNotesRefresh.run();
    }

    void setFrameworkVersion(final String value) {
        if (Objects.equals(frameworkVersion, value)) return;
        final String selectedKey = selectionKey();
        frameworkVersion = value;
        refresh(selectedKey);
    }

    private static boolean isSelectableUpdate(final PluginUpdateRow row) {
        return row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE
                && !row.targetVersion().isBlank()
                && !row.targetVersion().equals(row.installedVersion());
    }

    private static boolean isVisibleRow(final PluginUpdateRow row) {
        return isSelectableUpdate(row)
                || row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.FUTURE_ONLY
                || row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.TARGET_INCOMPATIBLE
                || row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.NOT_OFFICIAL;
    }

    void setRows(final List<PluginUpdateRow> value) {
        final String selectedKey = selectionKey();
        rows = List.copyOf(value);
        visibleRows = rows.stream()
                .filter(PluginSelectionTableModel::isVisibleRow)
                .sorted(Comparator.comparingInt(row -> isSelectableUpdate(row) ? 0 : 1))
                .toList();
        refresh(selectedKey);
    }

    int selectedCount() {
        return (int) rows.stream().filter(PluginUpdateRow::selected).count();
    }

    @Override
    public int getRowCount() {
        return visibleRows.size() + (frameworkVersion.isEmpty() ? 0 : 1);
    }

    @Override
    public int getColumnCount() {
        return columns.length;
    }

    @Override
    public String getColumnName(final int col) {
        return i18n.text("updates.plugins.col." + columns[col]);
    }

    @Override
    public Class<?> getColumnClass(final int col) {
        return col == 0 ? Boolean.class : String.class;
    }

    @Override
    public boolean isCellEditable(final int row, final int col) {
        return col == 0
                && row >= 0
                && row < getRowCount()
                && !isFramework(row)
                && editableGuard.getAsBoolean()
                && pluginAt(row).status() == CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE;
    }

    @Override
    public Object getValueAt(final int index, final int col) {
        if (isFramework(index)) {
            return switch (col) {
                case 0 -> true;
                case 1 -> i18n.text("updates.list.framework");
                case 2 -> localVersionSupplier.get();
                case 3 -> frameworkVersion;
                case 4 -> i18n.text("updates.list.available");
                default -> "";
            };
        }
        final var row = pluginAt(index);
        return switch (col) {
            case 0 -> row.selected();
            case 1 -> row.pluginName();
            case 2 -> row.installedVersion();
            case 3 -> row.targetVersion().isEmpty() ? "-" : row.targetVersion();
            case 4 -> i18n.text("updates.plugins.status." + row.status().name().toLowerCase(Locale.ROOT));
            default -> "";
        };
    }

    @Override
    public void setValueAt(final Object value, final int index, final int col) {
        if (!isCellEditable(index, col) || !(value instanceof Boolean selected)) return;
        final CoordinatedPluginUpdateService coordinatedService = coordinatedServiceSupplier.get();
        if (coordinatedService == null) return;
        final var updated =
                coordinatedService.toggleSelection(rows, pluginAt(index).pluginId(), selected);
        if (updated.equals(rows)) return;
        setRows(updated);
        onSelectionToggled.run();
    }
}
