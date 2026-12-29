package dev.turboism.plugin.commandpalette.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.sdk.cubism.command.EditorCommand;
import java.util.List;
import javax.swing.DefaultListModel;
import org.junit.jupiter.api.Test;

class PaletteRowAndNavigationTest {

    private static final List<CommandMatcher.Entry> ENTRIES = List.of(
            CommandMatcher.Entry.command(EditorCommand.ADD_SCENE, "add.scene", "Add Scene"),
            CommandMatcher.Entry.command(EditorCommand.COPY, "copy", "Copy"),
            CommandMatcher.Entry.command(
                    EditorCommand.CREATE_WARP_HANDLER, "create.warp.handler", "Create Warp Handle"),
            CommandMatcher.Entry.action("dev.turboism.plugin.other", "other.action", "Other Action"));

    @Test
    void blankQueryBuildsRecentAndAllCommandsSections() {
        final List<PaletteRow> rows = PaletteRow.buildRows(
                "", ENTRIES, List.of("create.warp.handler", "missing.id", "other.action"), "Recent", "All Commands");

        // Header(Recent), Item(create.warp.handler), Item(other.action), Header(All Commands), 4 items
        assertEquals(8, rows.size());
        assertEquals(
                "Recent", assertInstanceOf(PaletteRow.Header.class, rows.get(0)).title());
        assertFalse(rows.get(0).isSelectable());
        assertEquals(
                "create.warp.handler",
                assertInstanceOf(PaletteRow.Item.class, rows.get(1))
                        .match()
                        .entry()
                        .id());
        assertEquals(
                "other.action",
                assertInstanceOf(PaletteRow.Item.class, rows.get(2))
                        .match()
                        .entry()
                        .id());
        assertEquals(
                "All Commands",
                assertInstanceOf(PaletteRow.Header.class, rows.get(3)).title());
        assertFalse(rows.get(3).isSelectable());
        assertEquals(
                "add.scene",
                assertInstanceOf(PaletteRow.Item.class, rows.get(4))
                        .match()
                        .entry()
                        .id());
    }

    @Test
    void activeQueryBuildsFlatRankedListWithoutHeaders() {
        final List<PaletteRow> rows = PaletteRow.buildRows("warp", ENTRIES, List.of("copy"), "Recent", "All Commands");

        assertEquals(1, rows.size());
        assertTrue(rows.get(0).isSelectable());
        assertEquals(
                "create.warp.handler",
                assertInstanceOf(PaletteRow.Item.class, rows.get(0))
                        .match()
                        .entry()
                        .id());
    }

    @Test
    void upAndDownWrapCleanlyAndNeverLandOnSectionHeaders() {
        final List<PaletteRow> rows = PaletteRow.buildRows("", ENTRIES, List.of("copy"), "Recent", "All Commands");
        final DefaultListModel<PaletteRow> model = new DefaultListModel<>();
        model.addAll(rows);

        // Layout: [0:H Recent, 1:copy, 2:H All, 3:add.scene, 4:copy, 5:create.warp.handler, 6:other.action]
        assertEquals(1, PaletteRow.firstSelectableIndex(model));

        // Down from index 1 skips header at index 2 -> lands on 3
        assertEquals(3, PaletteRow.nextSelectableIndex(model, 1, 1));
        // Down from last item (6) wraps around skipping header at 0 -> lands on 1
        assertEquals(1, PaletteRow.nextSelectableIndex(model, 6, 1));
        // Up from first item (1) wraps around skipping header at 0 -> lands on 6
        assertEquals(6, PaletteRow.nextSelectableIndex(model, 1, -1));
        // Up from 3 skips header at 2 -> lands on 1
        assertEquals(1, PaletteRow.nextSelectableIndex(model, 3, -1));

        // Exhaustive check: stepping never returns a non-selectable row
        int cursor = PaletteRow.firstSelectableIndex(model);
        for (int step = 0; step < 20; step++) {
            cursor = PaletteRow.nextSelectableIndex(model, cursor, 1);
            assertTrue(model.getElementAt(cursor).isSelectable());
        }
    }

    @Test
    void blankQueryPlacesPinnedAboveRecentWithoutDuplicatingPinnedInRecent() {
        final List<PaletteRow> rows = PaletteRow.buildRows(
                "",
                ENTRIES,
                List.of("other.action", "missing.pin"),
                List.of("other.action", "copy"),
                "Pinned",
                "Recent",
                "All Commands");

        // [0:H Pinned, 1:other.action, 2:H Recent, 3:copy, 4:H All Commands, 5..8: 4 entries]
        assertEquals(9, rows.size());
        assertEquals(
                "Pinned", assertInstanceOf(PaletteRow.Header.class, rows.get(0)).title());
        assertEquals(
                "other.action",
                assertInstanceOf(PaletteRow.Item.class, rows.get(1))
                        .match()
                        .entry()
                        .id());
        assertEquals(
                "Recent", assertInstanceOf(PaletteRow.Header.class, rows.get(2)).title());
        assertEquals(
                "copy",
                assertInstanceOf(PaletteRow.Item.class, rows.get(3))
                        .match()
                        .entry()
                        .id());
        assertEquals(
                "All Commands",
                assertInstanceOf(PaletteRow.Header.class, rows.get(4)).title());

        // When every recent item is already pinned, the Recent section is omitted completely.
        final List<PaletteRow> noDuplicateRecent =
                PaletteRow.buildRows("", ENTRIES, List.of("copy"), List.of("copy"), "Pinned", "Recent", "All Commands");
        // [0:H Pinned, 1:copy, 2:H All Commands, 3..6: 4 entries]
        assertEquals(7, noDuplicateRecent.size());
        assertEquals(
                "Pinned",
                assertInstanceOf(PaletteRow.Header.class, noDuplicateRecent.get(0))
                        .title());
        assertEquals(
                "All Commands",
                assertInstanceOf(PaletteRow.Header.class, noDuplicateRecent.get(2))
                        .title());

        // Navigation skips all 3 section headers cleanly
        final DefaultListModel<PaletteRow> model = new DefaultListModel<>();
        model.addAll(rows);
        assertEquals(1, PaletteRow.firstSelectableIndex(model));
        assertEquals(3, PaletteRow.nextSelectableIndex(model, 1, 1));
        assertEquals(5, PaletteRow.nextSelectableIndex(model, 3, 1));
        assertEquals(1, PaletteRow.nextSelectableIndex(model, 8, 1));
        assertEquals(8, PaletteRow.nextSelectableIndex(model, 1, -1));
    }
}
