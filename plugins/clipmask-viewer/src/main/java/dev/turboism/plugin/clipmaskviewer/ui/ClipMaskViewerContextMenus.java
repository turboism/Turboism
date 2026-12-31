package dev.turboism.plugin.clipmaskviewer.ui;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskAnalyzer;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskRecordAdapter;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskViewerState;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

/** Builds context menus and remove-mask submenus for {@link ClipMaskViewerWindow}. */
final class ClipMaskViewerContextMenus {

    /** Callbacks invoked by context menu items in {@link ClipMaskViewerWindow}. */
    record Actions(
            BiConsumer<String, Boolean> selectGuid,
            Consumer<String> selectMaskUsers,
            Consumer<ClipMaskAnalyzer.OrderConflictGroup> selectConflictGroup,
            BiConsumer<ClipMaskRecord, String> removeSingleMask,
            Consumer<ClipMaskRecord> toggleInvertedMask,
            Consumer<ClipMaskRecord> clearAllMasks,
            Consumer<String> copyGuid) {}

    private ClipMaskViewerContextMenus() {}

    /** Builds the right-click context menu for a graph node or table row. */
    static JPopupMenu buildContextMenu(
            final ClipMaskViewerState state,
            final PluginLocalization localization,
            final String guid,
            final ClipMaskRecord record,
            final boolean selectionAvailable,
            final boolean editingAvailable,
            final Actions actions) {
        final JPopupMenu menu = new JPopupMenu();

        final JMenuItem selectItem = new JMenuItem(localization.text("action.select.in.editor"));
        selectItem.setEnabled(selectionAvailable);
        selectItem.addActionListener(ignored -> actions.selectGuid().accept(guid, false));
        menu.add(selectItem);

        final JMenuItem focusItem = new JMenuItem(localization.text("action.select.focus"));
        focusItem.setEnabled(selectionAvailable);
        focusItem.addActionListener(ignored -> actions.selectGuid().accept(guid, true));
        menu.add(focusItem);

        final List<ClipMaskRecord> users = state.maskUsers().getOrDefault(guid, List.of());
        if (!users.isEmpty()) {
            final JMenuItem selectUsersItem = new JMenuItem(localization.text("action.select.users"));
            selectUsersItem.setEnabled(selectionAvailable);
            selectUsersItem.addActionListener(
                    ignored -> actions.selectMaskUsers().accept(guid));
            menu.add(selectUsersItem);
        }

        final ClipMaskAnalyzer.OrderConflictGroup conflictGroup = findConflictGroupContaining(state, guid);
        if (conflictGroup != null) {
            final JMenuItem selectConflictItem = new JMenuItem(localization.text("action.select.conflicts"));
            selectConflictItem.setEnabled(selectionAvailable);
            selectConflictItem.addActionListener(
                    ignored -> actions.selectConflictGroup().accept(conflictGroup));
            menu.add(selectConflictItem);
        }

        if (record != null && record.hasMasks()) {
            menu.addSeparator();
            final JMenu removeMenu = new JMenu(localization.text("menu.remove.mask"));
            removeMenu.setEnabled(editingAvailable);
            populateRemoveMaskItems(removeMenu, state, record, editingAvailable, actions.removeSingleMask());
            menu.add(removeMenu);

            final JMenuItem invertItem = new JMenuItem(localization.text("action.toggle.invert"));
            invertItem.setEnabled(editingAvailable);
            invertItem.addActionListener(ignored -> actions.toggleInvertedMask().accept(record));
            menu.add(invertItem);

            final JMenuItem clearItem = new JMenuItem(localization.text("action.clear.masks"));
            clearItem.setEnabled(editingAvailable);
            clearItem.addActionListener(ignored -> actions.clearAllMasks().accept(record));
            menu.add(clearItem);
        }

        menu.addSeparator();
        final JMenuItem copyItem = new JMenuItem(localization.text("action.copy.guid"));
        copyItem.addActionListener(ignored -> actions.copyGuid().accept(guid));
        menu.add(copyItem);
        return menu;
    }

    /** Populates menu items for removing individual masks from {@code record}. */
    static void populateRemoveMaskItems(
            final JComponent container,
            final ClipMaskViewerState state,
            final ClipMaskRecord record,
            final boolean editingAvailable,
            final BiConsumer<ClipMaskRecord, String> removeSingleMask) {
        for (String maskGuid : record.orderedMaskGuids()) {
            final ClipMaskRecord maskRecord = state.byGuid().get(maskGuid);
            final String label =
                    maskRecord != null ? maskRecord.displayName() : ClipMaskRecordAdapter.shortGuid(maskGuid);
            final JMenuItem item = new JMenuItem(label);
            item.setEnabled(editingAvailable);
            item.addActionListener(ignored -> removeSingleMask.accept(record, maskGuid));
            container.add(item);
        }
    }

    private static ClipMaskAnalyzer.OrderConflictGroup findConflictGroupContaining(
            final ClipMaskViewerState state, final String guid) {
        if (guid == null) {
            return null;
        }
        for (ClipMaskAnalyzer.OrderConflictGroup group : state.orderConflictGroups()) {
            for (ClipMaskRecord member : group.members()) {
                if (guid.equals(member.guid())) {
                    return group;
                }
            }
        }
        return null;
    }
}
