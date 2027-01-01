package dev.turboism.shell.service;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.keybinding.KeyStrokeCodec;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.table.AbstractTableModel;

/**
 * Table model for the Keybindings window showing scope, command label, effective shortcut, and
 * collision metadata across plugin and native bindings.
 */
public final class KeybindingsTableModel extends AbstractTableModel {
    private static final long serialVersionUID = 1L;

    /** Localization bundle for column headers and cell labels. */
    private final transient PluginLocalization i18n;

    /** Localized column header titles. */
    private final String[] columns;

    /** Immutable snapshot of displayed keybinding rows. */
    private transient List<KeybindingService.Row> rows = List.of();

    /** Normalized effective-stroke index used for peer collision lookup. */
    private transient Map<String, List<KeybindingService.Row>> byStroke = Map.of();

    /**
     * Creates a table model localized with {@code i18n}.
     *
     * @param i18n localization bundle for column headers and cell labels
     */
    public KeybindingsTableModel(final PluginLocalization i18n) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.columns = new String[] {
            i18n.text("keybindings.column.scope"),
            i18n.text("keybindings.column.command"),
            i18n.text("keybindings.column.shortcut"),
            i18n.text("keybindings.column.conflict")
        };
    }

    /**
     * Replaces the table rows and rebuilds the effective-stroke collision index.
     *
     * @param value updated snapshot of keybinding rows
     */
    public void setRows(final List<KeybindingService.Row> value) {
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

    /**
     * Returns the keybinding row at model index {@code index}.
     *
     * @param index zero-based model row index
     * @return the row at {@code index}
     */
    public KeybindingService.Row row(final int index) {
        return rows.get(index);
    }

    /**
     * Returns the display names of peer commands colliding with the row at {@code index}.
     *
     * @param index zero-based model row index
     * @return colliding command display names, or an empty list if none collide
     */
    public List<String> collidingCommands(final int index) {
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

    /**
     * Returns the display names of all enabled rows currently bound to {@code stroke}, excluding
     * {@code excludeRowId}.
     *
     * @param stroke keystroke string to match
     * @param excludeRowId row identifier to omit from the result
     * @return matching command display names
     */
    public List<String> commandsUsingStroke(final String stroke, final String excludeRowId) {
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

    /**
     * Returns whether the row at {@code index} is shadowed or shares its shortcut with another row.
     *
     * @param index zero-based model row index
     * @return {@code true} if the row has a conflict or peer collision
     */
    public boolean hasCollision(final int index) {
        return rows.get(index).conflict() || !collidingCommands(index).isEmpty();
    }

    /**
     * Counts rows flagged as shadowed conflicts by {@link KeybindingService}.
     *
     * @return number of rows with {@link KeybindingService.Row#conflict()} set
     */
    public int shadowedCount() {
        int count = 0;
        for (final KeybindingService.Row row : rows) {
            if (row.conflict()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Normalizes a keystroke string for case- and representation-insensitive matching.
     *
     * @param stroke raw keystroke text, possibly {@code null} or blank
     * @return canonical display key, trimmed fallback, or empty string when blank
     */
    public static String normalizeStrokeKey(final String stroke) {
        if (stroke == null || stroke.isBlank()) {
            return "";
        }
        try {
            return KeyStrokeCodec.display(stroke);
        } catch (RuntimeException ignored) {
            return stroke.trim();
        }
    }

    private static String displayCommandName(final KeybindingService.Row row) {
        if (row.scope() == KeybindingService.Scope.PLUGIN) {
            final String label = row.label().isBlank() ? row.actionId() : row.label();
            if (!row.owner().isBlank() && !row.owner().equals(label)) {
                return row.owner() + ": " + label;
            }
            return label;
        }
        return row.label().isBlank() ? row.id() : row.label();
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
}
