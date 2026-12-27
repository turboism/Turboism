package dev.turboism.ui.filter;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.JTree;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/** Event-driven coalesced deformer-tree filtering and the EDT-confined filtering tree model. */
final class FilteredTreeModel implements TreeModel {
    private record VisibleChildren(List<Object> list, IdentityHashMap<Object, Integer> indexByIdentity) {
        static final VisibleChildren EMPTY = new VisibleChildren(List.of(), new IdentityHashMap<>(0));
    }

    final TreeModel delegate;
    final Function<Object, String> searchText;
    final List<TreeModelListener> listeners = new ArrayList<>();
    // Host nodes may have colliding equals/hashCode, so cache by identity.
    // Runtime accesses are confined to the EDT, so plain lock-free IdentityHashMaps suffice.
    final IdentityHashMap<Object, VisibleChildren> childrenCache = new IdentityHashMap<>();
    final IdentityHashMap<Object, Boolean> matchCache = new IdentityHashMap<>();
    final TreeModelListener delegateListener;
    volatile String keyword = "";
    volatile boolean disposed;

    FilteredTreeModel(final TreeModel delegate, final String keyword, final Function<Object, String> searchText) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.searchText = Objects.requireNonNull(searchText, "searchText");
        this.keyword = PaletteFilterHostOperations.normalize(keyword);
        this.delegateListener = new TreeModelListener() {
            @Override
            public void treeNodesChanged(final TreeModelEvent event) {
                onDelegateEvent();
            }

            @Override
            public void treeNodesInserted(final TreeModelEvent event) {
                onDelegateEvent();
            }

            @Override
            public void treeNodesRemoved(final TreeModelEvent event) {
                onDelegateEvent();
            }

            @Override
            public void treeStructureChanged(final TreeModelEvent event) {
                onDelegateEvent();
            }

            void onDelegateEvent() {
                invalidate();
                fireStructureChanged();
            }
        };
        delegate.addTreeModelListener(delegateListener);
    }

    void setKeyword(final String keyword) {
        final String next = PaletteFilterHostOperations.normalize(keyword);
        if (this.keyword.equals(next)) {
            return;
        }
        this.keyword = next;
        invalidate();
        fireStructureChanged();
    }

    /** Normalized keyword used to build this model. */
    String keyword() {
        return keyword;
    }

    void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        delegate.removeTreeModelListener(delegateListener);
        invalidate();
    }

    void invalidate() {
        childrenCache.clear();
        matchCache.clear();
    }

    void fireStructureChanged() {
        final Object root = getRoot();
        if (root == null) {
            return;
        }
        final TreeModelEvent event = new TreeModelEvent(this, new Object[] {root});
        for (TreeModelListener listener : listeners) {
            listener.treeStructureChanged(event);
        }
    }

    @Override
    public Object getRoot() {
        return delegate.getRoot();
    }

    @Override
    public Object getChild(final Object parent, final int index) {
        return visibleChildren(parent).list().get(index);
    }

    @Override
    public int getChildCount(final Object parent) {
        return visibleChildren(parent).list().size();
    }

    @Override
    public boolean isLeaf(final Object node) {
        return delegate.isLeaf(node);
    }

    @Override
    public int getIndexOfChild(final Object parent, final Object child) {
        if (parent == null || child == null) {
            return -1;
        }
        final Integer index = visibleChildren(parent).indexByIdentity().get(child);
        return index == null ? -1 : index;
    }

    @Override
    public void valueForPathChanged(final TreePath path, final Object newValue) {
        delegate.valueForPathChanged(path, newValue);
    }

    @Override
    public void addTreeModelListener(final TreeModelListener listener) {
        listeners.add(listener);
    }

    @Override
    public void removeTreeModelListener(final TreeModelListener listener) {
        listeners.remove(listener);
    }

    VisibleChildren visibleChildren(final Object parent) {
        if (parent == null) {
            return VisibleChildren.EMPTY;
        }
        final VisibleChildren cached = childrenCache.get(parent);
        if (cached != null) {
            return cached;
        }
        final int count = delegate.getChildCount(parent);
        if (count <= 0) {
            childrenCache.put(parent, VisibleChildren.EMPTY);
            return VisibleChildren.EMPTY;
        }
        final List<Object> visible = new ArrayList<>();
        final IdentityHashMap<Object, Integer> indexByIdentity = new IdentityHashMap<>();
        for (int index = 0; index < count; index++) {
            final Object child = delegate.getChild(parent, index);
            if (matchesNodeOrDescendant(child)) {
                indexByIdentity.putIfAbsent(child, visible.size());
                visible.add(child);
            }
        }
        final VisibleChildren entry = visible.isEmpty()
                ? VisibleChildren.EMPTY
                : new VisibleChildren(Collections.unmodifiableList(visible), indexByIdentity);
        childrenCache.put(parent, entry);
        return entry;
    }

    boolean matchesNodeOrDescendant(final Object node) {
        if (node == null) {
            return false;
        }
        final Boolean cached = matchCache.get(node);
        if (cached != null) {
            return cached;
        }
        boolean matches = keyword.isEmpty()
                || PaletteFilterHostOperations.normalize(searchText.apply(node)).contains(keyword);
        if (!matches) {
            final int count = delegate.getChildCount(node);
            for (int index = 0; index < count; index++) {
                if (matchesNodeOrDescendant(delegate.getChild(node, index))) {
                    matches = true;
                    break;
                }
            }
        }
        matchCache.put(node, matches);
        return matches;
    }
}

final class PaletteTreeFilter {

    private static final int MAX_EXPAND_ROWS = 2_000;

    private PaletteTreeFilter() {}

    /**
     * Event-driven coalesced deformer-tree filter scheduling on the EDT (last change wins within
     * the current EDT turn). Package-visible for the filter regression tests.
     */
    static void scheduleTreeFilter(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final String text) {
        state.filterText = PaletteFilterHostOperations.normalize(text);
        if (state.treeFilterScheduled) {
            return;
        }
        state.treeFilterScheduled = true;
        final long generation = ++state.treeFilterGeneration;
        PaletteFilterHostOperations.deferOnEdt(() -> {
            if (state.treeFilterGeneration != generation) {
                return;
            }
            state.treeFilterScheduled = false;
            final JTree tree = state.tree;
            if (tree == null) {
                return;
            }
            applyTreeFilter(host, state, tree, state.filterText);
        });
    }

    static void applyTreeFilter(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final JTree tree,
            final String text) {
        applyTreeFilter(host, state, tree, text, false);
    }

    static void applyTreeFilter(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final JTree tree,
            final String text,
            final boolean transientRender) {
        try {
            if (tree == null) {
                return;
            }
            final String keyword = PaletteFilterHostOperations.normalize(text);
            final TreeModel original = state.treeModel;
            if (original == null) {
                host.lastAttachStatus.put(state.kind, "tree-filter:no-model");
                return;
            }
            final TreeModel current = tree.getModel();
            if (current != original && current != state.filteredTreeModel) {
                host.lastAttachStatus.put(
                        state.kind,
                        "tree-filter:host-model-replaced \""
                                + current.getClass().getName());
                if (state.filteredTreeModel != null) {
                    state.filteredTreeModel.dispose();
                    state.filteredTreeModel = null;
                }
                state.treeModel = current;
                state.unfilteredExpandedPaths = captureExpandedPaths(tree);
                applyTreeFilter(host, state, tree, text, transientRender);
                return;
            }
            if (keyword.isEmpty()) {
                if (transientRender) {
                    if (tree.getModel() != original) {
                        tree.setModel(original);
                        restoreExpandedPaths(tree, state.unfilteredExpandedPaths);
                        PaletteComponentFinder.refreshTableModel(state.table);
                    }
                } else {
                    restoreOriginalDeformerTree(state, tree);
                    host.lastAttachStatus.put(state.kind, "tree-filter keyword= restored");
                }
                return;
            }
            // Fail closed unless the exact-version node→source accessor binding is available:
            // with an unresolvable accessor every search text would be empty and the whole tree
            // would silently collapse (the 5.2.03 regression). Restore the original tree model
            // and never install a FilteredTreeModel whose matches would all be empty.
            final String nodeSourceUnavailable = host.nodeSourceUnavailableDiagnostic();
            if (nodeSourceUnavailable != null) {
                restoreOriginalDeformerTree(state, tree);
                host.lastAttachStatus.put(state.kind, nodeSourceUnavailable);
                return;
            }
            if (!transientRender && current == original) {
                state.unfilteredExpandedPaths = captureExpandedPaths(tree);
            }
            final FilteredTreeModel filtered;
            if (state.filteredTreeModel != null
                    && state.filteredTreeModel.delegate == original
                    && !state.filteredTreeModel.disposed) {
                filtered = state.filteredTreeModel;
                filtered.setKeyword(keyword);
                if (tree.getModel() != filtered) {
                    tree.setModel(filtered);
                }
            } else {
                filtered = new FilteredTreeModel(original, keyword, host::deformerNodeSearchText);
                final FilteredTreeModel previous = state.filteredTreeModel;
                state.filteredTreeModel = filtered;
                tree.setModel(filtered);
                if (previous != null && previous != filtered) {
                    previous.dispose();
                }
            }
            expandFilteredTree(tree);
            PaletteComponentFinder.refreshTableModel(state.table);
            if (!transientRender) {
                host.lastAttachStatus.put(
                        state.kind,
                        "tree-filter keyword=" + keyword
                                + " original=" + original.getClass().getSimpleName()
                                + " treeRows=" + tree.getRowCount()
                                + " tableRows=" + (state.table == null ? -1 : state.table.getRowCount()));
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            host.lastAttachStatus.put(
                    state.kind,
                    "tree-filter-failed:" + failure.getClass().getSimpleName() + ":" + failure.getMessage());
        }
    }

    static List<TreePath> captureExpandedPaths(final JTree tree) {
        if (tree == null) {
            return List.of();
        }
        final List<TreePath> expanded = new ArrayList<>();
        final int rowCount = Math.min(tree.getRowCount(), MAX_EXPAND_ROWS);
        for (int row = 0; row < rowCount; row++) {
            final TreePath path = tree.getPathForRow(row);
            if (path != null && tree.isExpanded(path)) {
                expanded.add(path);
            }
        }
        return List.copyOf(expanded);
    }

    static void restoreExpandedPaths(final JTree tree, final List<TreePath> expanded) {
        if (tree == null || expanded == null || expanded.isEmpty()) {
            return;
        }
        for (final TreePath path : expanded) {
            if (path != null) {
                tree.expandPath(path);
            }
        }
    }

    static void expandFilteredTree(final JTree tree) {
        for (int row = 0; row < tree.getRowCount() && row < MAX_EXPAND_ROWS; row++) {
            tree.expandRow(row);
        }
    }

    /** Restores the original tree model and disposes any installed filtered model. */
    static void restoreOriginalDeformerTree(final PaletteFilterState state, final JTree tree) {
        state.treeFilterGeneration++;
        state.treeFilterScheduled = false;
        final TreeModel original = state.treeModel;
        if (original != null && tree.getModel() != original) {
            tree.setModel(original);
            restoreExpandedPaths(tree, state.unfilteredExpandedPaths);
            PaletteComponentFinder.refreshTableModel(state.table);
        }
        if (state.filteredTreeModel != null) {
            state.filteredTreeModel.dispose();
            state.filteredTreeModel = null;
        }
    }
}
