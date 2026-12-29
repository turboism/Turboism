package dev.turboism.plugin.commandpalette.ui;

import java.util.List;
import javax.swing.AbstractListModel;

/**
 * Lightweight immutable-snapshot list model replacing all rows in one atomic swap so each
 * keystroke emits at most one {@code ListDataEvent} instead of separate clear and addAll
 * notifications.
 */
final class PaletteListModel extends AbstractListModel<PaletteRow> {

    private List<PaletteRow> rows = List.of();

    @Override
    public int getSize() {
        return rows.size();
    }

    @Override
    public PaletteRow getElementAt(final int index) {
        return rows.get(index);
    }

    boolean isEmpty() {
        return rows.isEmpty();
    }

    void replaceAll(final List<PaletteRow> nextRows) {
        final List<PaletteRow> replacement = nextRows == null || nextRows.isEmpty() ? List.of() : List.copyOf(nextRows);
        final int oldSize = rows.size();
        final int newSize = replacement.size();
        if (oldSize == 0 && newSize == 0) {
            return;
        }
        rows = replacement;
        if (newSize == 0) {
            fireIntervalRemoved(this, 0, oldSize - 1);
        } else if (oldSize == 0) {
            fireIntervalAdded(this, 0, newSize - 1);
        } else {
            fireContentsChanged(this, 0, Math.max(oldSize, newSize) - 1);
        }
    }
}
