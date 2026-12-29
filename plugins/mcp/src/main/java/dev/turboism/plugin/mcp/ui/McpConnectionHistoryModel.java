package dev.turboism.plugin.mcp.ui;

import dev.turboism.plugin.mcp.transport.McpConnectionHistory;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.table.AbstractTableModel;

/**
 * Table model backing the connection history table in {@link McpConnectionWindow}.
 */
final class McpConnectionHistoryModel extends AbstractTableModel {
    private final PluginLocalization localization;
    private final DateTimeFormatter timeFormatter;
    private final ArrayList<McpConnectionHistory.Entry> rows = new ArrayList<>();

    McpConnectionHistoryModel(final PluginLocalization localization, final DateTimeFormatter timeFormatter) {
        this.localization = localization;
        this.timeFormatter = timeFormatter;
    }

    void replace(final List<McpConnectionHistory.Entry> values) {
        rows.clear();
        for (int index = values.size() - 1; index >= 0; index--) {
            rows.add(values.get(index));
        }
        fireTableDataChanged();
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
            case 0 -> localization.text("history.time", "Time");
            case 1 -> localization.text("history.event", "Event");
            case 2 -> localization.text("history.client", "Client");
            default -> localization.text("history.detail", "Detail");
        };
    }

    @Override
    public Object getValueAt(final int row, final int column) {
        final McpConnectionHistory.Entry entry = rows.get(row);
        return switch (column) {
            case 0 -> timeFormatter.format(entry.timestamp());
            case 1 -> eventText(entry.event());
            case 2 -> entry.client();
            default -> entry.detail();
        };
    }

    private String eventText(final McpConnectionHistory.Event event) {
        return localization.text(
                "history.event." + event.name().toLowerCase(Locale.ROOT).replace('_', '-'),
                event.name().replace('_', ' '));
    }
}
