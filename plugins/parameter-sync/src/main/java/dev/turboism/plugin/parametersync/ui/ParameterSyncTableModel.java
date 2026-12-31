package dev.turboism.plugin.parametersync.ui;

import dev.turboism.plugin.parametersync.domain.SyncGroupMember;
import dev.turboism.plugin.parametersync.domain.SyncMode;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javax.swing.table.AbstractTableModel;

/**
 * Package-private table model backing {@link ParameterSyncDialog}.
 */
final class ParameterSyncTableModel extends AbstractTableModel {

    static final String UNSET_MARKER = "—";

    interface MemberEditListener {
        void onMembershipToggled(ParamRow row, boolean checked);

        void onMemberConfigUpdated(ParamRow row);

        default void onInvalidNumericInput(final ParamRow row, final int columnIndex, final String rawInput) {}
    }

    static final class ParamRow {
        boolean sync;
        SyncMode mode = SyncMode.NORMALIZED_RANGE;
        float ratio = 1.0f;
        float offset = 0.0f;
        final String id;
        final String name;
        final float min;
        final float max;
        final Parameter parameter;

        ParamRow(final String id, final String name, final float min, final float max, final Parameter parameter) {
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

        SyncGroupMember toMember() {
            return new SyncGroupMember(id, mode, ratio, offset);
        }
    }

    private final List<ParamRow> allRows = new ArrayList<>();
    private final List<ParamRow> filteredRows = new ArrayList<>();
    private final String[] columns;
    private final MemberEditListener editListener;

    ParameterSyncTableModel(final PluginLocalization i18n, final MemberEditListener editListener) {
        this.columns = new String[] {
            i18n.text("dialog.table.col.sync"),
            i18n.text("dialog.table.col.parameter"),
            i18n.text("dialog.table.col.range"),
            i18n.text("dialog.table.col.current"),
            i18n.text("dialog.table.col.mode"),
            i18n.text("dialog.table.col.ratio"),
            i18n.text("dialog.table.col.offset")
        };
        this.editListener = editListener;
    }

    void setAllRows(final List<ParamRow> rows) {
        allRows.clear();
        allRows.addAll(rows);
    }

    List<ParamRow> allRows() {
        return allRows;
    }

    void applyGroupMembers(final Map<String, SyncGroupMember> memberById, final String filterQuery) {
        for (final ParamRow row : allRows) {
            final SyncGroupMember member = memberById.get(row.id);
            if (member != null) {
                row.sync = true;
                row.mode = member.mode();
                row.ratio = member.ratio();
                row.offset = member.offset();
            } else {
                row.sync = false;
                row.mode = SyncMode.NORMALIZED_RANGE;
                row.ratio = 1.0f;
                row.offset = 0.0f;
            }
        }
        applyFilter(filterQuery);
    }

    void clearAllSelections() {
        for (final ParamRow row : allRows) {
            row.sync = false;
            row.mode = SyncMode.NORMALIZED_RANGE;
            row.ratio = 1.0f;
            row.offset = 0.0f;
        }
        fireTableDataChanged();
    }

    void applyFilter(final String rawQuery) {
        final String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        filteredRows.clear();
        for (final ParamRow row : allRows) {
            if (query.isEmpty()
                    || row.id.toLowerCase(Locale.ROOT).contains(query)
                    || (row.name != null && row.name.toLowerCase(Locale.ROOT).contains(query))) {
                filteredRows.add(row);
            }
        }
        fireTableDataChanged();
    }

    int checkedCount() {
        int count = 0;
        for (final ParamRow row : allRows) {
            if (row.sync) {
                count++;
            }
        }
        return count;
    }

    void notifyParameterCurrentValueUpdated(final String paramId) {
        for (int i = 0; i < filteredRows.size(); i++) {
            if (filteredRows.get(i).id.equals(paramId)) {
                fireTableCellUpdated(i, ParameterSyncDialog.COL_CURRENT);
                return;
            }
        }
    }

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
        return switch (col) {
            case ParameterSyncDialog.COL_SYNC -> Boolean.class;
            case ParameterSyncDialog.COL_MODE -> SyncMode.class;
            default -> String.class;
        };
    }

    @Override
    public boolean isCellEditable(final int rowIndex, final int columnIndex) {
        if (rowIndex < 0 || rowIndex >= filteredRows.size()) {
            return false;
        }
        final ParamRow row = filteredRows.get(rowIndex);
        return switch (columnIndex) {
            case ParameterSyncDialog.COL_SYNC -> true;
            case ParameterSyncDialog.COL_MODE -> row.sync;
            case ParameterSyncDialog.COL_RATIO, ParameterSyncDialog.COL_OFFSET ->
                row.sync && row.mode == SyncMode.RATIO;
            default -> false;
        };
    }

    @Override
    public Object getValueAt(final int rowIndex, final int columnIndex) {
        if (rowIndex < 0 || rowIndex >= filteredRows.size()) {
            return null;
        }
        final ParamRow row = filteredRows.get(rowIndex);
        return switch (columnIndex) {
            case ParameterSyncDialog.COL_SYNC -> row.sync;
            case ParameterSyncDialog.COL_PARAMETER -> row.displayName();
            case ParameterSyncDialog.COL_RANGE -> String.format(Locale.ROOT, "[%.1f, %.1f]", row.min, row.max);
            case ParameterSyncDialog.COL_CURRENT -> String.format(Locale.ROOT, "%.2f", row.current());
            case ParameterSyncDialog.COL_MODE -> row.sync ? row.mode : null;
            case ParameterSyncDialog.COL_RATIO ->
                row.sync && row.mode == SyncMode.RATIO ? formatFloat(row.ratio) : UNSET_MARKER;
            case ParameterSyncDialog.COL_OFFSET ->
                row.sync && row.mode == SyncMode.RATIO ? formatFloat(row.offset) : UNSET_MARKER;
            default -> "";
        };
    }

    @Override
    public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
        if (rowIndex < 0 || rowIndex >= filteredRows.size()) {
            return;
        }
        final ParamRow row = filteredRows.get(rowIndex);
        switch (columnIndex) {
            case ParameterSyncDialog.COL_SYNC -> {
                if (aValue instanceof Boolean checked) {
                    row.sync = checked;
                    editListener.onMembershipToggled(row, checked);
                    fireTableRowsUpdated(rowIndex, rowIndex);
                }
            }
            case ParameterSyncDialog.COL_MODE -> {
                if (!row.sync) {
                    return;
                }
                final SyncMode parsedMode = parseMode(aValue);
                if (parsedMode == null) {
                    fireTableCellUpdated(rowIndex, columnIndex);
                    return;
                }
                row.mode = parsedMode;
                editListener.onMemberConfigUpdated(row);
                fireTableRowsUpdated(rowIndex, rowIndex);
            }
            case ParameterSyncDialog.COL_RATIO -> {
                if (!row.sync || row.mode != SyncMode.RATIO) {
                    return;
                }
                final Optional<Float> parsed = parseFiniteFloat(aValue);
                if (parsed.isEmpty()) {
                    fireTableCellUpdated(rowIndex, columnIndex);
                    editListener.onInvalidNumericInput(row, columnIndex, aValue == null ? "" : aValue.toString());
                    return;
                }
                row.ratio = parsed.get();
                editListener.onMemberConfigUpdated(row);
                fireTableCellUpdated(rowIndex, columnIndex);
            }
            case ParameterSyncDialog.COL_OFFSET -> {
                if (!row.sync || row.mode != SyncMode.RATIO) {
                    return;
                }
                final Optional<Float> parsed = parseFiniteFloat(aValue);
                if (parsed.isEmpty()) {
                    fireTableCellUpdated(rowIndex, columnIndex);
                    editListener.onInvalidNumericInput(row, columnIndex, aValue == null ? "" : aValue.toString());
                    return;
                }
                row.offset = parsed.get();
                editListener.onMemberConfigUpdated(row);
                fireTableCellUpdated(rowIndex, columnIndex);
            }
            default -> {
                // Read-only column.
            }
        }
    }

    private static String formatFloat(final float value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static Optional<Float> parseFiniteFloat(final Object raw) {
        final float parsed;
        if (raw instanceof Number number) {
            parsed = number.floatValue();
        } else if (raw != null) {
            final String text = raw.toString().trim();
            if (text.isEmpty()) {
                return Optional.empty();
            }
            try {
                parsed = Float.parseFloat(text);
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        } else {
            return Optional.empty();
        }
        return Float.isFinite(parsed) ? Optional.of(parsed) : Optional.empty();
    }

    private static SyncMode parseMode(final Object raw) {
        if (raw instanceof SyncMode mode) {
            return mode;
        }
        if (raw instanceof String text) {
            try {
                return SyncMode.valueOf(text.strip());
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }
}
