package dev.turboism.ui.panel;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.border.Border;
import javax.swing.event.TreeExpansionListener;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/**
 * Captures and applies tree and parameter-folder expansion states without emitting host events.
 *
 * <p>Supports {@link JTree}, Cubism tree-tables ({@code CDeformerTreeTable}, {@code CPartsTreeTable})
 * embedding a {@link JTree}, and Cubism parameter folding panes ({@code CFoldingPane}). Keeps view
 * expansion independent without mutating model persistence flags or undo history.</p>
 */
final class SharedComponentExpansionState {

    /** Client property marking synthetic folding panes in unit tests outside a live Cubism host. */
    static final String FOLDING_PANE_MARKER_PROPERTY = "turboism.sharedPortal.foldingPane";

    private static final String SWING_PLAF_PACKAGE_PREFIX = "javax.swing.plaf.";
    private static final String FLATLAF_PACKAGE_PREFIX = "com.formdev.flatlaf.";
    private static final int FOLDING_PANE_MIN_CHILDREN = 2;
    private static final int FOLDING_HEADER_INDEX = 0;
    private static final int FOLDING_BODY_INDEX = 1;
    private static final int HEADER_BUTTON_SEARCH_DEPTH = 4;
    private static final int MAX_INDEX_PATH_DEPTH = 64;
    private static final TreeExpansionListener[] EMPTY_EXPANSION_LISTENERS = new TreeExpansionListener[0];
    private static final TreeWillExpandListener[] EMPTY_WILL_EXPAND_LISTENERS = new TreeWillExpandListener[0];

    private static final Map<Class<?>, Optional<Field>> FOLDING_FLAG_FIELDS = new ConcurrentHashMap<>();

    private final List<TreeEntry> treeEntries;
    private final List<FolderEntry> folderEntries;

    private SharedComponentExpansionState(final List<TreeEntry> treeEntries, final List<FolderEntry> folderEntries) {
        this.treeEntries = treeEntries;
        this.folderEntries = folderEntries;
    }

    /** Captures all tree and folding-pane expansion states under {@code root}. */
    static SharedComponentExpansionState capture(final Component root, final FolderVisualCache cache) {
        if (root == null) {
            return EMPTY;
        }
        final List<TreeTarget> trees = new ArrayList<>();
        final List<JComponent> folders = new ArrayList<>();
        final Set<JTree> seenTrees = Collections.newSetFromMap(new IdentityHashMap<>());
        collectExpandables(root, trees, folders, seenTrees);
        final List<TreeEntry> capturedTrees = new ArrayList<>(trees.size());
        for (final TreeTarget target : trees) {
            capturedTrees.add(captureTree(target.tree()));
        }
        final List<FolderEntry> capturedFolders = new ArrayList<>(folders.size());
        for (final JComponent folder : folders) {
            final boolean expanded = isFolderExpanded(folder);
            if (cache != null) {
                cache.record(folder, expanded);
            }
            capturedFolders.add(new FolderEntry(folder, expanded));
        }
        if (capturedTrees.isEmpty() && capturedFolders.isEmpty()) {
            return EMPTY;
        }
        return new SharedComponentExpansionState(List.copyOf(capturedTrees), List.copyOf(capturedFolders));
    }

    /**
     * Applies captured expansion states quietly onto {@code root}.
     *
     * @param root component hierarchy to update
     * @param state snapshot previously captured from {@code root}
     * @param cache visual border and icon cache for parameter folding panes
     * @param skipRebuiltFilteredTrees skips tree entries whose model changed under an active filter
     * @return {@code true} when at least one tree or folder changed its expansion state
     */
    static boolean apply(
            final Component root,
            final SharedComponentExpansionState state,
            final FolderVisualCache cache,
            final boolean skipRebuiltFilteredTrees) {
        if (root == null || state == null || (state.treeEntries.isEmpty() && state.folderEntries.isEmpty())) {
            return false;
        }
        final List<TreeTarget> trees = new ArrayList<>();
        final List<JComponent> folders = new ArrayList<>();
        final Set<JTree> seenTrees = Collections.newSetFromMap(new IdentityHashMap<>());
        collectExpandables(root, trees, folders, seenTrees);

        boolean changed = false;
        final int treeCount = Math.min(trees.size(), state.treeEntries.size());
        for (int index = 0; index < treeCount; index++) {
            final TreeTarget target = trees.get(index);
            final TreeEntry entry = state.treeEntries.get(index);
            if (applyTree(target, entry, skipRebuiltFilteredTrees)) {
                changed = true;
            }
        }
        if (!state.folderEntries.isEmpty() && !folders.isEmpty()) {
            final Map<JComponent, Boolean> desiredByComponent = new IdentityHashMap<>(state.folderEntries.size());
            for (final FolderEntry entry : state.folderEntries) {
                desiredByComponent.put(entry.folder(), entry.expanded());
            }
            for (int index = 0; index < folders.size(); index++) {
                final JComponent folder = folders.get(index);
                Boolean desired = desiredByComponent.get(folder);
                if (desired == null && index < state.folderEntries.size()) {
                    desired = state.folderEntries.get(index).expanded();
                }
                if (desired != null && applyFolder(folder, desired, cache)) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    /** Caches observed open and closed borders and folder icons across parameter folding panes. */
    static final class FolderVisualCache {
        private final Map<JComponent, VisualPair> byFolder = new WeakHashMap<>();
        private Border sharedOpenBorder;
        private Border sharedClosedBorder;
        private Icon sharedOpenIcon;
        private Icon sharedClosedIcon;

        void record(final JComponent folder, final boolean expanded) {
            final Border border = folder.getBorder();
            final AbstractButton button = findFolderButton(folder);
            final Icon icon = button != null ? button.getIcon() : null;
            final VisualPair pair = byFolder.computeIfAbsent(folder, ignored -> new VisualPair());
            if (expanded) {
                if (border != null) {
                    pair.openBorder = border;
                    sharedOpenBorder = border;
                }
                if (icon != null) {
                    pair.openIcon = icon;
                    sharedOpenIcon = icon;
                }
            } else {
                if (border != null) {
                    pair.closedBorder = border;
                    sharedClosedBorder = border;
                }
                if (icon != null) {
                    pair.closedIcon = icon;
                    sharedClosedIcon = icon;
                }
            }
        }

        Border borderFor(final JComponent folder, final boolean expanded) {
            final VisualPair pair = byFolder.get(folder);
            if (expanded) {
                return pair != null && pair.openBorder != null ? pair.openBorder : sharedOpenBorder;
            }
            return pair != null && pair.closedBorder != null ? pair.closedBorder : sharedClosedBorder;
        }

        Icon iconFor(final JComponent folder, final boolean expanded) {
            final VisualPair pair = byFolder.get(folder);
            if (expanded) {
                return pair != null && pair.openIcon != null ? pair.openIcon : sharedOpenIcon;
            }
            return pair != null && pair.closedIcon != null ? pair.closedIcon : sharedClosedIcon;
        }

        private static final class VisualPair {
            private Border openBorder;
            private Border closedBorder;
            private Icon openIcon;
            private Icon closedIcon;
        }
    }

    private static TreeEntry captureTree(final JTree tree) {
        final TreeModel model = tree.getModel();
        if (model == null || model.getRoot() == null) {
            return new TreeEntry(model, List.of(), List.of());
        }
        final int rowCount = tree.getRowCount();
        final List<TreePath> paths = new ArrayList<>();
        final List<int[]> indexPaths = new ArrayList<>();
        for (int row = 0; row < rowCount; row++) {
            if (!tree.isExpanded(row)) {
                continue;
            }
            final TreePath path = tree.getPathForRow(row);
            if (path == null) {
                continue;
            }
            paths.add(path);
            final int[] indices = toIndexPath(model, path);
            if (indices != null) {
                indexPaths.add(indices);
            }
        }
        return new TreeEntry(model, List.copyOf(paths), List.copyOf(indexPaths));
    }

    private static boolean applyTree(
            final TreeTarget target, final TreeEntry entry, final boolean skipRebuiltFilteredTrees) {
        final JTree tree = target.tree();
        final TreeModel model = tree.getModel();
        if (model == null || model.getRoot() == null) {
            return false;
        }
        final boolean sameModel = model == entry.model();
        if (!sameModel && skipRebuiltFilteredTrees) {
            return false;
        }
        final List<TreePath> desiredOrdered =
                sameModel ? entry.expandedPaths() : resolveIndexPaths(model, entry.expandedIndexPaths());
        final Set<TreePath> desiredSet = new LinkedHashSet<>(desiredOrdered);
        final List<TreePath> currentExpanded = currentExpandedPaths(tree);
        if (currentExpanded.size() == desiredSet.size() && desiredSet.containsAll(currentExpanded)) {
            return false;
        }

        final TreeExpansionListener[] savedExpansion = detachExpansionListeners(tree);
        final TreeWillExpandListener[] savedWillExpand = detachWillExpandListeners(tree);
        try {
            // Collapse deepest unmatched paths first so child rows collapse before ancestors.
            for (int index = currentExpanded.size() - 1; index >= 0; index--) {
                final TreePath path = currentExpanded.get(index);
                if (!desiredSet.contains(path)) {
                    tree.collapsePath(path);
                }
            }
            // Expand desired paths top-down so parent rows materialize before children.
            for (final TreePath path : desiredOrdered) {
                if (!tree.isExpanded(path)) {
                    tree.expandPath(path);
                }
            }
        } finally {
            reattachWillExpandListeners(tree, savedWillExpand);
            reattachExpansionListeners(tree, savedExpansion);
        }

        final JTable table = target.ownerTable();
        if (table != null) {
            SharedComponentSelectionState.runWithSuppressedListeners(table, () -> {
                if (table.getModel() instanceof AbstractTableModel tableModel) {
                    tableModel.fireTableDataChanged();
                }
                table.revalidate();
            });
        } else {
            tree.revalidate();
        }
        return true;
    }

    private static List<TreePath> currentExpandedPaths(final JTree tree) {
        final int rowCount = tree.getRowCount();
        final List<TreePath> expanded = new ArrayList<>();
        for (int row = 0; row < rowCount; row++) {
            if (tree.isExpanded(row)) {
                final TreePath path = tree.getPathForRow(row);
                if (path != null) {
                    expanded.add(path);
                }
            }
        }
        return expanded;
    }

    private static int[] toIndexPath(final TreeModel model, final TreePath path) {
        final int length = path.getPathCount();
        if (length <= 0 || length > MAX_INDEX_PATH_DEPTH) {
            return null;
        }
        if (length == 1) {
            return EMPTY_INDEX_PATH;
        }
        final int[] indices = new int[length - 1];
        Object parent = path.getPathComponent(0);
        for (int index = 1; index < length; index++) {
            final Object child = path.getPathComponent(index);
            final int childIndex = model.getIndexOfChild(parent, child);
            if (childIndex < 0) {
                return null;
            }
            indices[index - 1] = childIndex;
            parent = child;
        }
        return indices;
    }

    private static List<TreePath> resolveIndexPaths(final TreeModel model, final List<int[]> indexPaths) {
        final Object root = model.getRoot();
        if (root == null || indexPaths.isEmpty()) {
            return List.of();
        }
        final List<TreePath> resolved = new ArrayList<>(indexPaths.size());
        for (final int[] indices : indexPaths) {
            final TreePath path = resolveSingleIndexPath(model, root, indices);
            if (path != null) {
                resolved.add(path);
            }
        }
        return resolved;
    }

    private static TreePath resolveSingleIndexPath(final TreeModel model, final Object root, final int[] indices) {
        if (indices.length == 0) {
            return new TreePath(root);
        }
        final Object[] nodes = new Object[indices.length + 1];
        nodes[0] = root;
        Object current = root;
        for (int depth = 0; depth < indices.length; depth++) {
            final int childIndex = indices[depth];
            if (childIndex < 0 || childIndex >= model.getChildCount(current)) {
                return null;
            }
            current = model.getChild(current, childIndex);
            if (current == null) {
                return null;
            }
            nodes[depth + 1] = current;
        }
        return new TreePath(nodes);
    }

    private static boolean isFolderExpanded(final JComponent folder) {
        return folder.getComponentCount() >= FOLDING_PANE_MIN_CHILDREN
                && folder.getComponent(FOLDING_BODY_INDEX).isVisible();
    }

    private static boolean applyFolder(
            final JComponent folder, final boolean desiredExpanded, final FolderVisualCache cache) {
        if (folder.getComponentCount() < FOLDING_PANE_MIN_CHILDREN) {
            return false;
        }
        final Component body = folder.getComponent(FOLDING_BODY_INDEX);
        final boolean currentVisible = body.isVisible();
        final boolean flagChanged = syncFoldingFlag(folder, desiredExpanded);
        boolean changed = flagChanged;
        if (currentVisible != desiredExpanded) {
            body.setVisible(desiredExpanded);
            changed = true;
        }
        if (cache != null) {
            final Border desiredBorder = cache.borderFor(folder, desiredExpanded);
            if (desiredBorder != null && !Objects.equals(folder.getBorder(), desiredBorder)) {
                folder.setBorder(desiredBorder);
                changed = true;
            }
            final AbstractButton button = findFolderButton(folder);
            final Icon desiredIcon = cache.iconFor(folder, desiredExpanded);
            if (button != null && desiredIcon != null && button.getIcon() != desiredIcon) {
                button.setIcon(desiredIcon);
                changed = true;
            }
        }
        if (changed) {
            folder.revalidate();
            final Container parent = folder.getParent();
            if (parent instanceof JComponent swingParent) {
                swingParent.revalidate();
            }
        }
        return changed;
    }

    /** Synchronizes the single boolean expansion flag on Cubism's folding-pane superclass so live clicks toggle cleanly. */
    private static boolean syncFoldingFlag(final JComponent folder, final boolean desiredExpanded) {
        if (!CubismPaletteHostProfile.PARAMETER_FOLDER_CLASS.equals(
                folder.getClass().getName())) {
            return false;
        }
        final Optional<Field> flagField = FOLDING_FLAG_FIELDS.computeIfAbsent(
                folder.getClass(), SharedComponentExpansionState::resolveUniqueSuperclassBooleanField);
        if (flagField.isEmpty()) {
            return false;
        }
        try {
            final Field field = flagField.get();
            final boolean current = field.getBoolean(folder);
            if (current == desiredExpanded) {
                return false;
            }
            field.setBoolean(folder, desiredExpanded);
            return true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static Optional<Field> resolveUniqueSuperclassBooleanField(final Class<?> folderClass) {
        final Class<?> superClass = folderClass.getSuperclass();
        if (superClass == null || superClass == JComponent.class || superClass == javax.swing.JPanel.class) {
            return Optional.empty();
        }
        Field match = null;
        for (final Field field : HostHandleBinder.declaredFields(superClass)) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType() != boolean.class) {
                continue;
            }
            if (match != null) {
                return Optional.empty();
            }
            match = field;
        }
        if (match == null) {
            return Optional.empty();
        }
        try {
            HostHandleBinder.open(match);
            return Optional.of(match);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static AbstractButton findFolderButton(final JComponent folder) {
        if (folder.getComponentCount() < FOLDING_PANE_MIN_CHILDREN) {
            return null;
        }
        return findFirstButton(folder.getComponent(FOLDING_HEADER_INDEX), HEADER_BUTTON_SEARCH_DEPTH);
    }

    private static AbstractButton findFirstButton(final Component component, final int depth) {
        if (component == null || depth < 0) {
            return null;
        }
        if (component instanceof AbstractButton button) {
            return button;
        }
        if (component instanceof Container container) {
            for (int index = 0; index < container.getComponentCount(); index++) {
                final AbstractButton found = findFirstButton(container.getComponent(index), depth - 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean isFoldingPane(final Component component) {
        if (!(component instanceof JComponent swing) || swing.getComponentCount() < FOLDING_PANE_MIN_CHILDREN) {
            return false;
        }
        return CubismPaletteHostProfile.PARAMETER_FOLDER_CLASS.equals(
                        swing.getClass().getName())
                || Boolean.TRUE.equals(swing.getClientProperty(FOLDING_PANE_MARKER_PROPERTY));
    }

    private static void collectExpandables(
            final Component component,
            final List<TreeTarget> trees,
            final List<JComponent> folders,
            final Set<JTree> seenTrees) {
        if (component == null) {
            return;
        }
        if (component instanceof JTable table) {
            final JTree embedded = SharedComponentSelectionState.findEmbeddedTree(table);
            if (embedded != null && seenTrees.add(embedded)) {
                trees.add(new TreeTarget(embedded, table));
            }
            return;
        }
        if (component instanceof JTree tree) {
            if (seenTrees.add(tree)) {
                trees.add(new TreeTarget(tree, null));
            }
            return;
        }
        if (isFoldingPane(component)) {
            folders.add((JComponent) component);
        }
        if (component instanceof Container container) {
            for (int index = 0; index < container.getComponentCount(); index++) {
                collectExpandables(container.getComponent(index), trees, folders, seenTrees);
            }
        }
    }

    private static TreeExpansionListener[] detachExpansionListeners(final JTree tree) {
        final TreeExpansionListener[] listeners = tree.getTreeExpansionListeners();
        if (listeners.length == 0) {
            return EMPTY_EXPANSION_LISTENERS;
        }
        final List<TreeExpansionListener> detached = new ArrayList<>(listeners.length);
        for (final TreeExpansionListener listener : listeners) {
            // Keep Look-and-Feel TreeUI handlers attached so BasicTreeUI.treeState and row counts stay coherent.
            if (isUiInternalExpansionListener(listener)) {
                continue;
            }
            tree.removeTreeExpansionListener(listener);
            detached.add(listener);
        }
        return detached.isEmpty() ? EMPTY_EXPANSION_LISTENERS : detached.toArray(EMPTY_EXPANSION_LISTENERS);
    }

    private static boolean isUiInternalExpansionListener(final TreeExpansionListener listener) {
        if (listener == null) {
            return false;
        }
        if (listener instanceof javax.swing.plaf.UIResource) {
            return true;
        }
        final Class<?> type = listener.getClass();
        final String name = type.getName();
        if (name.startsWith(SWING_PLAF_PACKAGE_PREFIX) || name.startsWith(FLATLAF_PACKAGE_PREFIX)) {
            return true;
        }
        final Class<?> enclosing = type.getEnclosingClass();
        return enclosing != null && javax.swing.plaf.TreeUI.class.isAssignableFrom(enclosing);
    }

    private static void reattachExpansionListeners(final JTree tree, final TreeExpansionListener[] listeners) {
        for (final TreeExpansionListener listener : listeners) {
            tree.addTreeExpansionListener(listener);
        }
    }

    private static TreeWillExpandListener[] detachWillExpandListeners(final JTree tree) {
        final TreeWillExpandListener[] listeners = tree.getTreeWillExpandListeners();
        if (listeners.length == 0) {
            return EMPTY_WILL_EXPAND_LISTENERS;
        }
        for (final TreeWillExpandListener listener : listeners) {
            tree.removeTreeWillExpandListener(listener);
        }
        return listeners;
    }

    private static void reattachWillExpandListeners(final JTree tree, final TreeWillExpandListener[] listeners) {
        for (final TreeWillExpandListener listener : listeners) {
            tree.addTreeWillExpandListener(listener);
        }
    }

    private static final int[] EMPTY_INDEX_PATH = new int[0];
    private static final SharedComponentExpansionState EMPTY = new SharedComponentExpansionState(List.of(), List.of());

    private record TreeTarget(JTree tree, JTable ownerTable) {}

    private record TreeEntry(TreeModel model, List<TreePath> expandedPaths, List<int[]> expandedIndexPaths) {
        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof TreeEntry that) || model != that.model) {
                return false;
            }
            if (!expandedPaths.equals(that.expandedPaths)
                    || expandedIndexPaths.size() != that.expandedIndexPaths.size()) {
                return false;
            }
            for (int index = 0; index < expandedIndexPaths.size(); index++) {
                if (!Arrays.equals(expandedIndexPaths.get(index), that.expandedIndexPaths.get(index))) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            return Objects.hash(System.identityHashCode(model), expandedPaths);
        }
    }

    private record FolderEntry(JComponent folder, boolean expanded) {}
}
