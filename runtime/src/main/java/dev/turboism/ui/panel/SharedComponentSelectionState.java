package dev.turboism.ui.panel;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TreeSelectionListener;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.swing.tree.DefaultTreeSelectionModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * Captures and applies Swing selection models without emitting host selection events.
 *
 * <p>Supports {@link JTable}, {@link JTree}, {@link JList}, and Cubism tree-tables that embed a
 * {@link JTree} cell renderer inside a {@link JTable}. Detaches listeners around every mutation so
 * passive mirror paints and view switches never corrupt editor canvas selection.</p>
 */
final class SharedComponentSelectionState {

    private static final int NO_INDEX = -1;

    private final List<Entry> entries;

    private SharedComponentSelectionState(final List<Entry> entries) {
        this.entries = entries;
    }

    /** Captures current selection models across all supported Swing descendants of {@code root}. */
    static SharedComponentSelectionState capture(final Component root) {
        final List<Component> targets = new ArrayList<>();
        final Set<JTree> embeddedTrees = Collections.newSetFromMap(new IdentityHashMap<>());
        collectSelectionComponents(root, targets, embeddedTrees);
        final List<Entry> captured = new ArrayList<>(targets.size());
        for (final Component component : targets) {
            if (component instanceof JTable table) {
                final JTree embedded = findEmbeddedTree(table);
                final ListSelectionModel model = table.getSelectionModel();
                final int[] rows = table.getSelectedRows();
                final int anchor = model != null ? model.getAnchorSelectionIndex() : NO_INDEX;
                final int lead = model != null ? model.getLeadSelectionIndex() : NO_INDEX;
                final TreePath[] paths = embedded != null ? clonePaths(embedded.getSelectionPaths()) : null;
                captured.add(new TableEntry(rows, anchor, lead, paths));
            } else if (component instanceof JTree tree && !embeddedTrees.contains(tree)) {
                captured.add(new TreeEntry(clonePaths(tree.getSelectionPaths())));
            } else if (component instanceof JList<?> list) {
                final ListSelectionModel model = list.getSelectionModel();
                final int[] indices = list.getSelectedIndices();
                final int anchor = model != null ? model.getAnchorSelectionIndex() : NO_INDEX;
                final int lead = model != null ? model.getLeadSelectionIndex() : NO_INDEX;
                captured.add(new ListEntry(indices, anchor, lead));
            }
        }
        return new SharedComponentSelectionState(List.copyOf(captured));
    }

    /**
     * Applies a captured snapshot quietly onto {@code root}.
     *
     * @param root component hierarchy to update
     * @param state snapshot previously captured from {@code root}
     * @param preferTreePaths when true, maps embedded tree paths onto table rows to track filtered views
     */
    static void apply(final Component root, final SharedComponentSelectionState state, final boolean preferTreePaths) {
        if (state == null || state.entries.isEmpty()) {
            return;
        }
        final List<Component> targets = new ArrayList<>();
        final Set<JTree> embeddedTrees = Collections.newSetFromMap(new IdentityHashMap<>());
        collectSelectionComponents(root, targets, embeddedTrees);
        int entryIndex = 0;
        for (final Component component : targets) {
            if (component instanceof JTree tree && embeddedTrees.contains(tree)) {
                continue;
            }
            if (entryIndex >= state.entries.size()) {
                break;
            }
            final Entry entry = state.entries.get(entryIndex++);
            if (component instanceof JTable table && entry instanceof TableEntry tableEntry) {
                applyTableSelection(table, tableEntry, preferTreePaths);
            } else if (component instanceof JTree tree && entry instanceof TreeEntry treeEntry) {
                applyTreeSelectionSilently(tree, treeEntry.paths());
            } else if (component instanceof JList<?> list && entry instanceof ListEntry listEntry) {
                applyListSelectionSilently(
                        list.getSelectionModel(),
                        listEntry.indices(),
                        list.getModel().getSize(),
                        listEntry.anchor(),
                        listEntry.lead());
            }
        }
    }

    /** Executes {@code action} with all Swing selection listeners under {@code root} temporarily detached. */
    static void runWithSuppressedListeners(final Component root, final Runnable action) {
        if (root == null || action == null) {
            return;
        }
        final List<Component> targets = new ArrayList<>();
        final Set<JTree> embeddedTrees = Collections.newSetFromMap(new IdentityHashMap<>());
        collectSelectionComponents(root, targets, embeddedTrees);
        final List<SavedListListeners> savedList = new ArrayList<>();
        final List<SavedTreeListeners> savedTree = new ArrayList<>();
        final List<SavedTreeModelListeners> savedTreeModels = new ArrayList<>();
        try {
            for (final Component component : targets) {
                if (component instanceof JTable table) {
                    final ListSelectionModel listModel = table.getSelectionModel();
                    savedList.add(new SavedListListeners(listModel, detachListListeners(listModel)));
                    final JTree embedded = findEmbeddedTree(table);
                    if (embedded != null) {
                        savedTree.add(new SavedTreeListeners(embedded, detachTreeListeners(embedded)));
                        final TreeSelectionModel treeModel = embedded.getSelectionModel();
                        savedTreeModels.add(
                                new SavedTreeModelListeners(treeModel, detachTreeModelListeners(treeModel)));
                    }
                } else if (component instanceof JTree tree && !embeddedTrees.contains(tree)) {
                    savedTree.add(new SavedTreeListeners(tree, detachTreeListeners(tree)));
                    final TreeSelectionModel treeModel = tree.getSelectionModel();
                    savedTreeModels.add(new SavedTreeModelListeners(treeModel, detachTreeModelListeners(treeModel)));
                } else if (component instanceof JList<?> list) {
                    final ListSelectionModel listModel = list.getSelectionModel();
                    savedList.add(new SavedListListeners(listModel, detachListListeners(listModel)));
                }
            }
            action.run();
        } finally {
            for (int index = savedTreeModels.size() - 1; index >= 0; index--) {
                final SavedTreeModelListeners entry = savedTreeModels.get(index);
                reattachTreeModelListeners(entry.model(), entry.listeners());
            }
            for (int index = savedTree.size() - 1; index >= 0; index--) {
                final SavedTreeListeners entry = savedTree.get(index);
                reattachTreeListeners(entry.tree(), entry.listeners());
            }
            for (int index = savedList.size() - 1; index >= 0; index--) {
                final SavedListListeners entry = savedList.get(index);
                reattachListListeners(entry.model(), entry.listeners());
            }
        }
    }

    /** Re-projects live tree-table selection paths onto table rows after a transient filter change. */
    static void projectTreeSelectionToTables(final Component root, final SharedComponentSelectionState liveState) {
        if (liveState == null || liveState.entries.isEmpty()) {
            return;
        }
        final List<Component> targets = new ArrayList<>();
        final Set<JTree> embeddedTrees = Collections.newSetFromMap(new IdentityHashMap<>());
        collectSelectionComponents(root, targets, embeddedTrees);
        int entryIndex = 0;
        for (final Component component : targets) {
            if (component instanceof JTree tree && embeddedTrees.contains(tree)) {
                continue;
            }
            if (entryIndex >= liveState.entries.size()) {
                break;
            }
            final Entry entry = liveState.entries.get(entryIndex++);
            if (component instanceof JTable table
                    && entry instanceof TableEntry tableEntry
                    && tableEntry.treePaths() != null) {
                applyTableSelection(table, tableEntry, true);
            }
        }
    }

    private static void applyTableSelection(final JTable table, final TableEntry entry, final boolean preferTreePaths) {
        final JTree embedded = findEmbeddedTree(table);
        final ListSelectionModel listModel = table.getSelectionModel();
        final ListSelectionListener[] savedListListeners = detachListListeners(listModel);
        final TreeSelectionModel treeModel = embedded != null ? embedded.getSelectionModel() : null;
        final TreeSelectionListener[] savedTreeListeners =
                embedded != null ? detachTreeListeners(embedded) : EMPTY_TREE_LISTENERS;
        final TreeSelectionListener[] savedTreeModelListeners = detachTreeModelListeners(treeModel);
        try {
            final int rowCount = table.getRowCount();
            int[] rowsToSelect = entry.rows();
            if (embedded != null && entry.treePaths() != null) {
                setTreePathsDirect(embedded, entry.treePaths());
                if (preferTreePaths) {
                    rowsToSelect = resolveRowsFromPaths(embedded, entry.treePaths(), rowCount);
                } else if (entry.treePaths().length > 0) {
                    final int[] resolved = resolveRowsFromPaths(embedded, entry.treePaths(), rowCount);
                    if (resolved.length > 0) {
                        rowsToSelect = resolved;
                    }
                } else {
                    rowsToSelect = EMPTY_INT_ARRAY;
                }
            }
            applyIndicesDirect(listModel, rowsToSelect, rowCount, entry.anchor(), entry.lead());
        } finally {
            reattachTreeModelListeners(treeModel, savedTreeModelListeners);
            if (embedded != null) {
                reattachTreeListeners(embedded, savedTreeListeners);
            }
            reattachListListeners(listModel, savedListListeners);
        }
    }

    private static int[] resolveRowsFromPaths(final JTree tree, final TreePath[] paths, final int rowCount) {
        if (paths == null || paths.length == 0 || rowCount <= 0) {
            return EMPTY_INT_ARRAY;
        }
        final int[] buffer = new int[paths.length];
        int count = 0;
        for (final TreePath path : paths) {
            if (path == null) {
                continue;
            }
            final int row = tree.getRowForPath(path);
            if (row >= 0 && row < rowCount) {
                buffer[count++] = row;
            }
        }
        if (count == 0) {
            return EMPTY_INT_ARRAY;
        }
        final int[] result = new int[count];
        System.arraycopy(buffer, 0, result, 0, count);
        return result;
    }

    private static void applyTreeSelectionSilently(final JTree tree, final TreePath[] paths) {
        final TreeSelectionModel treeModel = tree.getSelectionModel();
        final TreeSelectionListener[] savedTreeListeners = detachTreeListeners(tree);
        final TreeSelectionListener[] savedModelListeners = detachTreeModelListeners(treeModel);
        try {
            setTreePathsDirect(tree, paths);
        } finally {
            reattachTreeModelListeners(treeModel, savedModelListeners);
            reattachTreeListeners(tree, savedTreeListeners);
        }
    }

    private static void setTreePathsDirect(final JTree tree, final TreePath[] paths) {
        if (paths == null || paths.length == 0) {
            tree.clearSelection();
            return;
        }
        tree.setSelectionPaths(paths);
    }

    private static void applyListSelectionSilently(
            final ListSelectionModel model, final int[] indices, final int size, final int anchor, final int lead) {
        final ListSelectionListener[] saved = detachListListeners(model);
        try {
            applyIndicesDirect(model, indices, size, anchor, lead);
        } finally {
            reattachListListeners(model, saved);
        }
    }

    private static void applyIndicesDirect(
            final ListSelectionModel model, final int[] indices, final int size, final int anchor, final int lead) {
        if (model == null) {
            return;
        }
        model.setValueIsAdjusting(true);
        try {
            model.clearSelection();
            if (indices != null && size > 0) {
                for (final int index : indices) {
                    if (index >= 0 && index < size) {
                        model.addSelectionInterval(index, index);
                    }
                }
            }
            if (anchor >= 0 && anchor < size) {
                model.setAnchorSelectionIndex(anchor);
            }
            if (lead >= 0 && lead < size) {
                model.setLeadSelectionIndex(lead);
            }
        } finally {
            model.setValueIsAdjusting(false);
        }
    }

    private static ListSelectionListener[] detachListListeners(final ListSelectionModel model) {
        if (!(model instanceof DefaultListSelectionModel defaultModel)) {
            return EMPTY_LIST_LISTENERS;
        }
        final ListSelectionListener[] listeners = defaultModel.getListSelectionListeners();
        for (final ListSelectionListener listener : listeners) {
            defaultModel.removeListSelectionListener(listener);
        }
        return listeners;
    }

    private static void reattachListListeners(final ListSelectionModel model, final ListSelectionListener[] listeners) {
        if (!(model instanceof DefaultListSelectionModel defaultModel)) {
            return;
        }
        for (final ListSelectionListener listener : listeners) {
            defaultModel.addListSelectionListener(listener);
        }
    }

    private static TreeSelectionListener[] detachTreeListeners(final JTree tree) {
        final TreeSelectionListener[] listeners = tree.getTreeSelectionListeners();
        for (final TreeSelectionListener listener : listeners) {
            tree.removeTreeSelectionListener(listener);
        }
        return listeners;
    }

    private static void reattachTreeListeners(final JTree tree, final TreeSelectionListener[] listeners) {
        for (final TreeSelectionListener listener : listeners) {
            tree.addTreeSelectionListener(listener);
        }
    }

    private static TreeSelectionListener[] detachTreeModelListeners(final TreeSelectionModel model) {
        if (!(model instanceof DefaultTreeSelectionModel defaultModel)) {
            return EMPTY_TREE_LISTENERS;
        }
        final TreeSelectionListener[] listeners = defaultModel.getTreeSelectionListeners();
        for (final TreeSelectionListener listener : listeners) {
            defaultModel.removeTreeSelectionListener(listener);
        }
        return listeners;
    }

    private static void reattachTreeModelListeners(
            final TreeSelectionModel model, final TreeSelectionListener[] listeners) {
        if (!(model instanceof DefaultTreeSelectionModel defaultModel)) {
            return;
        }
        for (final TreeSelectionListener listener : listeners) {
            defaultModel.addTreeSelectionListener(listener);
        }
    }

    private static void collectSelectionComponents(
            final Component component, final List<Component> targets, final Set<JTree> embeddedTrees) {
        if (component == null) {
            return;
        }
        if (component instanceof JTable table) {
            targets.add(table);
            final JTree embedded = findEmbeddedTree(table);
            if (embedded != null) {
                embeddedTrees.add(embedded);
            }
            return;
        }
        if (component instanceof JTree tree) {
            targets.add(tree);
            return;
        }
        if (component instanceof JList<?> list) {
            targets.add(list);
            return;
        }
        if (component instanceof Container container) {
            for (int index = 0; index < container.getComponentCount(); index++) {
                collectSelectionComponents(container.getComponent(index), targets, embeddedTrees);
            }
        }
    }

    /** Resolves an embedded {@link JTree} cell renderer from a tree-table without reflective probing. */
    static JTree findEmbeddedTree(final JTable table) {
        if (table == null) {
            return null;
        }
        for (final Component child : table.getComponents()) {
            if (child instanceof JTree tree) {
                return tree;
            }
        }
        final TableColumnModel columnModel = table.getColumnModel();
        final int columnCount = columnModel != null ? columnModel.getColumnCount() : 0;
        for (int col = 0; col < columnCount; col++) {
            final TableCellRenderer explicit = columnModel.getColumn(col).getCellRenderer();
            if (explicit instanceof JTree tree) {
                return tree;
            }
            final Class<?> columnClass = table.getColumnClass(col);
            final TableCellRenderer defaultRenderer = table.getDefaultRenderer(columnClass);
            if (defaultRenderer instanceof JTree tree) {
                return tree;
            }
        }
        return null;
    }

    private static TreePath[] clonePaths(final TreePath[] paths) {
        return paths == null ? null : paths.clone();
    }

    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final ListSelectionListener[] EMPTY_LIST_LISTENERS = new ListSelectionListener[0];
    private static final TreeSelectionListener[] EMPTY_TREE_LISTENERS = new TreeSelectionListener[0];

    private sealed interface Entry permits TableEntry, TreeEntry, ListEntry {}

    private record TableEntry(int[] rows, int anchor, int lead, TreePath[] treePaths) implements Entry {}

    private record TreeEntry(TreePath[] paths) implements Entry {}

    private record ListEntry(int[] indices, int anchor, int lead) implements Entry {}

    private record SavedListListeners(ListSelectionModel model, ListSelectionListener[] listeners) {}

    private record SavedTreeListeners(JTree tree, TreeSelectionListener[] listeners) {}

    private record SavedTreeModelListeners(TreeSelectionModel model, TreeSelectionListener[] listeners) {}
}
