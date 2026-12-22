package dev.turboism.plugin.commandpalette;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.ListModel;

/**
 * One row in the command palette result list: either a non-selectable section {@link Header}
 * or an executable command/action {@link Item}.
 */
sealed interface PaletteRow permits PaletteRow.Header, PaletteRow.Item {

    int[] NO_HITS = new int[0];

    boolean isSelectable();

    record Header(String title) implements PaletteRow {
        public Header {
            Objects.requireNonNull(title, "title");
        }

        @Override
        public boolean isSelectable() {
            return false;
        }
    }

    record Item(CommandMatcher.Match match) implements PaletteRow {
        public Item {
            Objects.requireNonNull(match, "match");
        }

        @Override
        public boolean isSelectable() {
            return true;
        }
    }

    static PaletteRow header(final String title) {
        return new Header(title);
    }

    static PaletteRow item(final CommandMatcher.Match match) {
        return new Item(match);
    }

    /**
     * Builds the display rows for {@code query}:
     * <ul>
     *   <li>When {@code query} is blank, groups available recent items under {@code recentHeader}
     *       followed by all available entries under {@code allCommandsHeader}.
     *   <li>When {@code query} is non-blank, returns a flat ranked list of matching items.
     * </ul>
     */
    static List<PaletteRow> buildRows(
            final String query,
            final List<CommandMatcher.Entry> entries,
            final List<String> recentIds,
            final String recentHeader,
            final String allCommandsHeader) {
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(recentIds, "recentIds");
        final String normalizedQuery = CommandMatcher.normalize(query);
        if (!normalizedQuery.isEmpty()) {
            final List<CommandMatcher.Match> matches = CommandMatcher.match(query, entries);
            final List<PaletteRow> rows = new ArrayList<>(matches.size());
            for (final CommandMatcher.Match match : matches) {
                rows.add(item(match));
            }
            return List.copyOf(rows);
        }
        if (entries.isEmpty()) {
            return List.of();
        }
        final Map<String, CommandMatcher.Entry> byId = new HashMap<>(entries.size());
        for (final CommandMatcher.Entry entry : entries) {
            byId.putIfAbsent(entry.id(), entry);
        }
        final List<CommandMatcher.Entry> recentEntries = new ArrayList<>();
        for (final String id : recentIds) {
            final CommandMatcher.Entry entry = byId.get(id);
            if (entry != null) {
                recentEntries.add(entry);
            }
        }
        final List<PaletteRow> rows = new ArrayList<>(recentEntries.size() + entries.size() + 2);
        if (!recentEntries.isEmpty()) {
            rows.add(header(recentHeader));
            for (final CommandMatcher.Entry entry : recentEntries) {
                rows.add(item(new CommandMatcher.Match(entry, 0, NO_HITS, NO_HITS)));
            }
        }
        rows.add(header(allCommandsHeader));
        for (final CommandMatcher.Entry entry : entries) {
            rows.add(item(new CommandMatcher.Match(entry, 0, NO_HITS, NO_HITS)));
        }
        return List.copyOf(rows);
    }

    /** Returns the index of the first selectable row in {@code model}, or {@code -1} if none. */
    static int firstSelectableIndex(final ListModel<PaletteRow> model) {
        for (int index = 0; index < model.getSize(); index++) {
            final PaletteRow row = model.getElementAt(index);
            if (row != null && row.isSelectable()) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns the next selectable row index stepping from {@code currentIndex} by {@code delta}
     * (wrapping around the ends and skipping non-selectable section headers), or {@code -1} if
     * no selectable rows exist.
     */
    static int nextSelectableIndex(final ListModel<PaletteRow> model, final int currentIndex, final int delta) {
        final int size = model.getSize();
        if (size == 0 || delta == 0) {
            return -1;
        }
        final int step = delta > 0 ? 1 : -1;
        int candidate = currentIndex < 0 ? (step > 0 ? -1 : 0) : currentIndex;
        for (int tried = 0; tried < size; tried++) {
            candidate = Math.floorMod(candidate + step, size);
            final PaletteRow row = model.getElementAt(candidate);
            if (row != null && row.isSelectable()) {
                return candidate;
            }
        }
        return -1;
    }
}
