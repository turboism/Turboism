package dev.turboism.keybinding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import org.junit.jupiter.api.Test;

class NativeShortcutCatalogTest {

    private static JMenuItem item(final String text, final String keystroke) {
        final JMenuItem item = new JMenuItem(text);
        if (keystroke != null) {
            item.setAccelerator(KeyStroke.getKeyStroke(keystroke));
        }
        return item;
    }

    @Test
    void collectEnumeratesAcceleratorsInMenuOrder() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        file.add(item("New Project", "ctrl N"));
        file.add(item("Save", "ctrl S"));
        file.add(item("No Shortcut", null));
        file.addSeparator();
        file.add(item("Save As", "ctrl shift S"));
        bar.add(file);
        JMenu edit = new JMenu("Edit");
        edit.add(item("Undo", "ctrl Z"));
        bar.add(edit);
        bar.add(item("Orphan", "ctrl O")); // non-menu component ignored

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals(4, rows.size());
        assertEquals("File › New Project", rows.get(0).label());
        assertEquals("Ctrl+N", rows.get(0).nativeStroke());
        assertEquals("menu/file-new-project", rows.get(0).id());
        assertEquals("File › Save As", rows.get(2).label());
        assertEquals("Ctrl+Shift+S", rows.get(2).nativeStroke());
        assertEquals("Edit › Undo", rows.get(3).label());
        assertEquals("menu/edit-undo", rows.get(3).id());
        assertTrue(rows.stream().noneMatch(row -> row.custom()));
    }

    @Test
    void collectRecursesSubmenus() {
        JMenuBar bar = new JMenuBar();
        JMenu edit = new JMenu("Edit");
        JMenu paste = new JMenu("Paste Special");
        paste.add(item("Paste Into", "ctrl alt V"));
        edit.add(paste);
        bar.add(edit);

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals(1, rows.size());
        assertEquals("Edit › Paste Special › Paste Into", rows.get(0).label());
        assertEquals("menu/edit-paste-special-paste-into", rows.get(0).id());
    }

    @Test
    void identicalCommandsAreCollectedOnlyOnce() {
        JMenuBar bar = new JMenuBar();
        for (int index = 0; index < 3; index++) {
            JMenu file = new JMenu("File");
            file.add(item("Save", "ctrl S"));
            bar.add(file);
        }

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals(1, rows.size());
        assertEquals("menu/file-save", rows.get(0).id());
    }

    @Test
    void sharedCommandsAcrossWindowMenusKeepOneStableRow() {
        JMenuBar first = new JMenuBar();
        JMenu file = new JMenu("File");
        file.add(item("Save", "ctrl S"));
        first.add(file);
        JMenuBar second = new JMenuBar();
        JMenu copy = new JMenu("&File");
        copy.add(item("&Save", "ctrl S"));
        copy.add(item("Open", "ctrl O"));
        second.add(copy);

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(first, second);
        assertEquals(2, rows.size());
        assertEquals(NativeShortcutCatalog.collect(first).get(0), rows.get(0));
        assertEquals(rows, NativeShortcutCatalog.collect(first, second, first));
        assertEquals("menu/file-open", rows.get(1).id());
        assertEquals(1, rows.get(1).order());
    }

    @Test
    void sameShortcutOnDifferentMenuPathsIsPreserved() {
        JMenuBar bar = new JMenuBar();
        for (String name : List.of("File", "Project")) {
            JMenu menu = new JMenu(name);
            menu.add(item("Save", "ctrl S"));
            bar.add(menu);
        }

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals(2, rows.size());
        assertNotEquals(rows.get(0).id(), rows.get(1).id());
    }

    @Test
    void duplicateLeafNamesGetUniqueIds() {
        JMenuBar bar = new JMenuBar();
        JMenu a = new JMenu("File");
        a.add(item("Open", "ctrl O"));
        JMenu b = new JMenu("File");
        b.add(item("Open", "ctrl alt O"));
        bar.add(a);
        bar.add(b);

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals(2, rows.size());
        assertNotEquals(rows.get(0).id(), rows.get(1).id());
    }

    @Test
    void nonLatinMenuTextStillYieldsStableIds() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("ファイル");
        file.add(item("保存", "ctrl S"));
        bar.add(file);

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals(1, rows.size());
        assertEquals("ファイル › 保存", rows.get(0).label());
        assertTrue(rows.get(0).id().startsWith("menu/"));
        assertEquals(rows.get(0).id(), NativeShortcutCatalog.collect(bar).get(0).id());
    }

    @Test
    void mnemonicMarkersAreStrippedFromLabels() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("&File");
        file.add(item("&Save", "ctrl S"));
        bar.add(file);

        List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(bar);
        assertEquals("File › Save", rows.get(0).label());
        assertEquals("menu/file-save", rows.get(0).id());
    }

    @Test
    void emptyMenuBarYieldsNoRows() {
        assertTrue(NativeShortcutCatalog.collect(new JMenuBar()).isEmpty());
    }

    @Test
    void collectMapsKnownActionCommandsToEditorCommandIds() {
        final JMenuBar bar = new JMenuBar();
        final JMenu file = new JMenu("File");
        final JMenuItem save = item("Save", "ctrl S");
        save.setActionCommand("CMD_SAVE");
        file.add(save);
        final JMenuItem custom = item("Custom Tool", "ctrl alt T");
        custom.setActionCommand("CMD_UNKNOWN_NONEXISTENT");
        file.add(custom);
        bar.add(file);

        final JMenu edit = new JMenu("Edit");
        final JMenuItem undo = item("Undo", "ctrl Z");
        undo.setActionCommand("CMD_UNDO");
        edit.add(undo);
        bar.add(edit);

        final List<KeybindingTable.NativeRow> rows = NativeShortcutCatalog.collect(
                nativeId -> dev.turboism.adapter.cubism.command.NativeEditorCommandIds.commandForNativeId(nativeId)
                        .map(dev.turboism.sdk.cubism.command.EditorCommand::id)
                        .orElse(""),
                bar);
        assertEquals(3, rows.size());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorCommand.SAVE.id(),
                rows.get(0).editorCommandId());
        assertEquals("", rows.get(1).editorCommandId());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorCommand.UNDO.id(),
                rows.get(2).editorCommandId());
    }
}
