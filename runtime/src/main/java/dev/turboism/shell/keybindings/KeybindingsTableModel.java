package dev.turboism.shell.keybindings;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.keybinding.KeyStrokeCodec;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.table.AbstractTableModel;

/** Table model for bindable keybinding rows: scope, command, effective shortcut, and conflict marker. */
final class KeybindingsTableModel extends AbstractTableModel {

    private final PluginLocalization i18n;
    private final String[] columns;
    private List<KeybindingService.Row> rows = List.of();
    private Map<String, List<KeybindingService.Row>> byStroke = Map.of();

    KeybindingsTableModel(final PluginLocalization i18n) {
        this.i18n = i18n;
        this.columns = new String[] {
            i18n.text("keybindings.column.scope"),
            i18n.text("keybindings.column.command"),
            i18n.text("keybindings.column.shortcut"),
            i18n.text("keybindings.column.conflict")
        };
    }

    void setRows(final List<KeybindingService.Row> value) {
        rows = List.copyOf(value);
        final Map<String, List<KeybindingService.Row>> grouped = new LinkedHashMap<>();
        for (final KeybindingService.Row row : rows) {
            if (row.disabled() || row.effectiveStroke().isBlank()) {
                continue;
            }
            final String key = normalizeStrokeKey(row.effectiveStroke());
            if (!key.isBlank()) {
                grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
            }
        }
        byStroke = grouped;
        fireTableDataChanged();
    }

    KeybindingService.Row row(final int index) {
        return rows.get(index);
    }

    List<String> collidingCommands(final int index) {
        final KeybindingService.Row row = rows.get(index);
        final List<String> peers = row.disabled() || row.effectiveStroke().isBlank()
                ? List.of()
                : commandsUsingStroke(row.effectiveStroke(), row.id());
        if (!peers.isEmpty()) {
            return peers;
        }
        if (row.conflict() && !row.conflictWinner().isBlank()) {
            return List.of(row.conflictWinner());
        }
        return List.of();
    }

    List<String> commandsUsingStroke(final String stroke, final String excludeRowId) {
        final String key = normalizeStrokeKey(stroke);
        if (key.isBlank()) {
            return List.of();
        }
        final List<KeybindingService.Row> matches = byStroke.get(key);
        if (matches == null || matches.isEmpty()) {
            return List.of();
        }
        final Set<String> names = new LinkedHashSet<>();
        for (final KeybindingService.Row candidate : matches) {
            if (!candidate.id().equals(excludeRowId)) {
                names.add(displayCommandName(candidate));
            }
        }
        return List.copyOf(names);
    }

    boolean hasCollision(final int index) {
        return rows.get(index).conflict() || !collidingCommands(index).isEmpty();
    }

    int shadowedCount() {
        int count = 0;
        for (final KeybindingService.Row row : rows) {
            if (row.conflict()) {
                count++;
            }
        }
        return count;
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return columns.length;
    }

    @Override
    public String getColumnName(final int column) {
        return columns[column];
    }

    @Override
    public Object getValueAt(final int index, final int column) {
        final KeybindingService.Row row = rows.get(index);
        return switch (column) {
            case 0 ->
                row.scope() == KeybindingService.Scope.PLUGIN ? row.owner() : i18n.text("keybindings.scope.native");
            case 1 -> row.label();
            case 2 -> row.disabled() ? i18n.text("keybindings.disabled") : row.effectiveStroke();
            default -> {
                final List<String> colliding = collidingCommands(index);
                if (!colliding.isEmpty()) {
                    yield i18n.format("keybindings.conflict.with", String.join(", ", colliding));
                }
                yield row.conflict() ? i18n.text("keybindings.conflict") : "";
            }
        };
    }

    static String normalizeStrokeKey(final String stroke) {
        if (stroke == null || stroke.isBlank()) {
            return "";
        }
        try {
            return KeyStrokeCodec.display(stroke);
        } catch (RuntimeException ignored) {
            return stroke.trim();
        }
    }

    static String displayCommandName(final KeybindingService.Row row) {
        if (row.scope() == KeybindingService.Scope.PLUGIN) {
            final String label = row.label().isBlank() ? row.actionId() : row.label();
            if (!row.owner().isBlank() && !row.owner().equals(label)) {
                return row.owner() + ": " + label;
            }
            return label;
        }
        return row.label().isBlank() ? row.id() : row.label();
    }
}
