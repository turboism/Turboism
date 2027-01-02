package dev.turboism.ui.filter;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.ui.host.LogPaletteHostStructure;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

/** Swing component and host-object finders for palette attach logic. */
final class PaletteComponentFinder {

    private PaletteComponentFinder() {}

    static final String PALETTE_PROPERTY = "dev.turboism.paletteFilter";

    static final String SCENE_PALETTE_PROPERTY = "dev.turboism.scenePalette";
    private static final String FLYOUT_WINDOW_PROPERTY = "turboism.verticalToolbar.flyoutWindow";

    static boolean isInVisibleCubismWindow(final Component component) {
        return isVisibleCubismWindow(SwingUtilities.getWindowAncestor(component));
    }

    static boolean isVisibleCubismWindow(final Window window) {
        if (window == null || !window.isVisible()) {
            return false;
        }
        if (window.getClass().getName().startsWith(CubismPaletteHostProfile.FRAME_PREFIX)) {
            return true;
        }
        return window instanceof javax.swing.RootPaneContainer rpc
                && rpc.getRootPane() != null
                && Boolean.TRUE.equals(rpc.getRootPane().getClientProperty(FLYOUT_WINDOW_PROPERTY));
    }

    static Object findPaletteRoot(
            final Component component,
            final PaletteFilterHostOperations.PaletteKind kind,
            final ClassLoader hostClassLoader) {
        final String cacheKey = PALETTE_PROPERTY + "." + kind.name();
        final Object remembered =
                component instanceof JComponent ? ((JComponent) component).getClientProperty(cacheKey) : null;
        if (remembered instanceof java.lang.ref.WeakReference<?> reference && reference.get() != null) {
            return reference.get();
        }
        if (matchesPaletteRoot(component, kind)) {
            if (component instanceof JComponent jComponent) {
                jComponent.putClientProperty(cacheKey, new java.lang.ref.WeakReference<>(component));
            }
            return component;
        }
        if (component instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final Object root = findPaletteRoot(child, kind, hostClassLoader);
                if (root != null) {
                    return root;
                }
            }
        }
        return null;
    }

    static boolean matchesPaletteRoot(final Component component, final PaletteFilterHostOperations.PaletteKind kind) {
        final String name = component.getClass().getName();
        if (kind == PaletteFilterHostOperations.PaletteKind.DEFORMER) {
            return name.startsWith(CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
        }
        return name.contains(kind.classHint);
    }

    /** Finds the JTable remembered by the scene-table host (validated 5.3.02 property). */
    static JTable findRememberedSceneTable() {
        for (Window window : Window.getWindows()) {
            if (!window.isShowing()) continue;
            final JTable table = findRememberedSceneTable(window);
            if (table != null) {
                return table;
            }
        }
        return null;
    }

    static JTable findRememberedSceneTable(final Component component) {
        if (component instanceof JTable table) {
            final Object remembered = table.getClientProperty(SCENE_PALETTE_PROPERTY);
            if (remembered instanceof java.lang.ref.WeakReference<?> reference && reference.get() != null) {
                return table;
            }
            // Native scene row listener (exact 5.3.02 class) carrying the palette in field "a".
            for (java.awt.event.MouseListener listener : table.getMouseListeners()) {
                if (listener != null
                        && listener.getClass().getName().equals(CubismPaletteHostProfile.SCENE_LISTENER_CLASS)) {
                    return table;
                }
            }
        }
        if (component instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final JTable found = findRememberedSceneTable(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Finds a tree-table whose class name starts with the given 5.3.02 prefix. */
    static JTable findTreeTable(final String classNamePrefix) {
        for (Window window : Window.getWindows()) {
            if (!window.isShowing()) continue;
            final JTable table = findTreeTable(window, classNamePrefix);
            if (table != null) {
                return table;
            }
        }
        return null;
    }

    static JTable findTreeTable(final Component component, final String classNamePrefix) {
        if (component instanceof JTable table
                && table.getClass().getName().startsWith(classNamePrefix)
                && table.isDisplayable()
                && isInVisibleCubismWindow(table)) {
            return table;
        }
        if (component instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final JTable found = findTreeTable(child, classNamePrefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static JComponent parameterRowsRoot(final dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator source) {
        for (dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator.ParameterControlBinding binding :
                source.parameterControlBindings()) {
            final Component label = binding.label();
            if (!label.isDisplayable() || !isInVisibleCubismWindow(label)) {
                continue;
            }
            final JViewport viewport = LogPaletteHostStructure.findAncestorViewport(label);
            if (viewport != null
                    && viewport.getView() instanceof JComponent root
                    && findParameterToolbar(root) != null) {
                return root;
            }
        }
        return null;
    }

    static final String PARAM_ADD_COMMAND = "CMD_PARAMETER_PALETTE_ADD_NEW_PARAMETER";

    static final String PARAM_FOLDER_COMMAND = "CMD_PARAMETER_PALETTE_NEW_FOLDER";

    static final String PARAM_DELETE_COMMAND = "CMD_PARAMETER_PALETTE_DELETE_OBJECT";

    private static final List<String> PARAM_ADD_ACTION_HINTS =
            List.of("add_new_parameter", "newparameter", "createparameter");
    private static final List<String> PARAM_ADD_TOOLTIP_HINTS = List.of(
            "create new parameter",
            "create parameter",
            "\u521b\u5efa\u65b0\u53c2\u6570",
            "\u65b0\u898f\u30d1\u30e9\u30e1\u30fc\u30bf",
            "\u30d1\u30e9\u30e1\u30fc\u30bf\u4f5c\u6210",
            "\uc0c8 \ud30c\ub77c\ubbf8\ud130");
    private static final List<String> PARAM_FOLDER_ACTION_HINTS = List.of("new_folder", "newfolder", "createfolder");
    private static final List<String> PARAM_FOLDER_TOOLTIP_HINTS = List.of(
            "create new folder",
            "create folder",
            "\u521b\u5efa\u65b0\u6587\u4ef6\u5939",
            "\u65b0\u898f\u30d5\u30a9\u30eb\u30c0",
            "\u30d5\u30a9\u30eb\u30c0\u4f5c\u6210",
            "\uc0c8 \ud3f4\ub354");
    private static final List<String> PARAM_DELETE_ACTION_HINTS = List.of("delete", "remove");
    private static final List<String> PARAM_DELETE_TOOLTIP_HINTS = List.of(
            "delete selected",
            "\u5220\u9664\u9009\u5b9a\u7684\u5143\u7d20",
            "\u524a\u9664",
            "\uc120\ud0dd\ud55c \uc694\uc18c \uc0ad\uc81c",
            "\uc0ad\uc81c");
    private static final List<String> PARAM_ADD_TEXT_HINTS = List.of("\u521b\u5efa\u65b0\u53c2\u6570");
    private static final List<String> PARAM_FOLDER_TEXT_HINTS = List.of("\u521b\u5efa\u65b0\u6587\u4ef6\u5939");
    private static final List<String> PARAM_DELETE_TEXT_HINTS = List.of("\u5220\u9664");
    private static final int MIN_PARAMETER_TOOLBAR_BUTTONS = 3;

    static boolean isParameterToolbar(final Component component) {
        if (!(component instanceof Container container)) {
            return false;
        }
        final List<AbstractButton> buttons = collectButtons(container, 2);
        if (buttons.size() < MIN_PARAMETER_TOOLBAR_BUTTONS) {
            return false;
        }
        boolean hasAdd = false;
        boolean hasFolder = false;
        boolean hasDelete = false;
        final String normalizedAddCommand = PaletteFilterHostOperations.normalize(PARAM_ADD_COMMAND);
        final String normalizedFolderCommand = PaletteFilterHostOperations.normalize(PARAM_FOLDER_COMMAND);
        final String normalizedDeleteCommand = PaletteFilterHostOperations.normalize(PARAM_DELETE_COMMAND);
        for (AbstractButton button : buttons) {
            final String action = PaletteFilterHostOperations.normalize(button.getActionCommand());
            final String tooltip = PaletteFilterHostOperations.normalize(button.getToolTipText());
            final String text = PaletteFilterHostOperations.normalize(button.getText());
            hasAdd |= action.equals(normalizedAddCommand)
                    || containsAny(action, PARAM_ADD_ACTION_HINTS)
                    || containsAny(tooltip, PARAM_ADD_TOOLTIP_HINTS)
                    || containsAny(text, PARAM_ADD_TEXT_HINTS);
            hasFolder |= action.equals(normalizedFolderCommand)
                    || containsAny(action, PARAM_FOLDER_ACTION_HINTS)
                    || containsAny(tooltip, PARAM_FOLDER_TOOLTIP_HINTS)
                    || containsAny(text, PARAM_FOLDER_TEXT_HINTS);
            hasDelete |= action.equals(normalizedDeleteCommand)
                    || containsAny(action, PARAM_DELETE_ACTION_HINTS)
                    || containsAny(tooltip, PARAM_DELETE_TOOLTIP_HINTS)
                    || containsAny(text, PARAM_DELETE_TEXT_HINTS);
        }
        return hasAdd && hasFolder && hasDelete;
    }

    private static boolean containsAny(final String haystack, final List<String> needles) {
        if (haystack == null || haystack.isEmpty()) {
            return false;
        }
        for (final String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    static List<AbstractButton> collectButtons(final Container root, final int depth) {
        final List<AbstractButton> buttons = new ArrayList<>();
        collectButtons(root, depth, buttons);
        return buttons;
    }

    static void collectButtons(final Component component, final int depth, final List<AbstractButton> buttons) {
        if (component == null || depth < 0) {
            return;
        }
        if (component instanceof AbstractButton button) {
            buttons.add(button);
            return;
        }
        if (component instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                collectButtons(child, depth - 1, buttons);
            }
        }
    }

    static void fireTableChanged(final JTable table) {
        if (table.getModel() instanceof AbstractTableModel model) {
            model.fireTableDataChanged();
        }
        table.revalidate();
        table.repaint();
    }

    static void refreshTableModel(final JTable table) {
        if (table == null) {
            return;
        }
        if (table.getModel() instanceof AbstractTableModel model) {
            model.fireTableDataChanged();
        }
        table.revalidate();
        table.repaint();
        final Container parent = table.getParent();
        if (parent != null) {
            parent.repaint();
        }
    }

    /**
     * Extracts the embedded JTree from a tree-table via reflective field scan (bounded,
     * fail-closed). Deliberate structural exemption from the verified access plan: no named
     * member can locate the host's embedded tree because host field names vary by version, so
     * the probe is type-directed — instance fields only, at most four superclasses deep,
     * read-only, JTree/JComponent candidates only. It discovers the widget's location and
     * reads nothing else.
     */
    static JTree extractTree(final JTable table) {
        for (Component child : table.getComponents()) {
            if (child instanceof JTree tree) {
                return tree;
            }
        }
        final List<Class<?>> chain = HostHandleBinder.hierarchy(table.getClass());
        for (int depth = 0; depth < Math.min(4, chain.size()); depth++) {
            for (Field field : HostHandleBinder.declaredFields(chain.get(depth))) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    HostHandleBinder.open(field);
                    final Object value = field.get(table);
                    if (value instanceof JTree tree) {
                        return tree;
                    }
                    if (value instanceof JComponent component) {
                        final JTree nested = findTreeInComponent(component);
                        if (nested != null) {
                            return nested;
                        }
                    }
                } catch (ReflectiveOperationException | LinkageError ignored) {
                    // Try the next field.
                }
            }
        }
        return null;
    }

    static JTree findTreeInComponent(final Component component) {
        if (component instanceof JTree tree) {
            return tree;
        }
        if (component instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final JTree found = findTreeInComponent(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static Container findToolbarContainer(final JTable table) {
        final Component scrollPane = SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
        Component current = scrollPane == null ? table : scrollPane;
        while (current != null && current.getParent() != null) {
            final Container parent = current.getParent();
            for (Component child : parent.getComponents()) {
                if (child == current) {
                    continue;
                }
                if (child instanceof Container && containsToolbarButton((Container) child)) {
                    return (Container) child;
                }
            }
            current = parent;
        }
        return null;
    }

    static boolean containsToolbarButton(final Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof AbstractButton) {
                return true;
            }
            if (child instanceof Container && containsToolbarButton((Container) child)) {
                return true;
            }
        }
        return false;
    }

    static Container findParameterToolbar(final Component component) {
        // Walk up from the parameter viewport and inspect bounded sibling subtrees
        // for the exact three-button toolbar.
        Component current = component;
        int hops = 0;
        while (current != null && current.getParent() != null && hops < 8) {
            final Container parent = current.getParent();
            for (Component sibling : parent.getComponents()) {
                if (sibling != current) {
                    final Container toolbar = findParameterToolbarInSubtree(sibling, 3);
                    if (toolbar != null) {
                        return toolbar;
                    }
                }
            }
            current = parent;
            hops++;
        }
        return null;
    }

    private static final int PARAMETER_TOP_TOOLBAR_MAX_HOPS = 4;

    /**
     * Resolves the top toolbar anchor for the Parameter palette filter box so the search field sits
     * above the top keyform toolbar (matching Deformer) instead of above the bottom add/delete bar.
     */
    static Container findParameterFilterAnchor(final Component rowsRoot, final Container bottomToolbar) {
        if (bottomToolbar == null || rowsRoot == null) {
            return bottomToolbar;
        }
        Container container = bottomToolbar.getParent();
        int hops = 0;
        while (container != null && hops < PARAMETER_TOP_TOOLBAR_MAX_HOPS) {
            if (SwingUtilities.isDescendingFrom(rowsRoot, container)) {
                final Component topCandidate = resolveTopToolbarCandidate(container, rowsRoot, bottomToolbar);
                if (topCandidate instanceof Container topToolbar) {
                    return topToolbar;
                }
                return bottomToolbar;
            }
            container = container.getParent();
            hops++;
        }
        return bottomToolbar;
    }

    private static Component resolveTopToolbarCandidate(
            final Container paletteBox, final Component rowsRoot, final Container bottomToolbar) {
        if (paletteBox.getLayout() instanceof java.awt.BorderLayout borderLayout) {
            final Component north = unwrapToolbarWrapper(borderLayout.getLayoutComponent(java.awt.BorderLayout.NORTH));
            if (isDistinctTopToolbar(north, rowsRoot, bottomToolbar)) {
                return north;
            }
        }
        if (paletteBox.getComponentCount() > 0) {
            final Component first = unwrapToolbarWrapper(paletteBox.getComponent(0));
            if (isDistinctTopToolbar(first, rowsRoot, bottomToolbar)) {
                return first;
            }
        }
        return null;
    }

    private static Component unwrapToolbarWrapper(final Component candidate) {
        if (candidate instanceof JComponent swing
                && Boolean.TRUE.equals(swing.getClientProperty(PaletteToolbarSupport.TOOLBAR_ROW_MARKER_KEY))
                && swing.getLayout() instanceof java.awt.BorderLayout borderLayout) {
            final Component center = borderLayout.getLayoutComponent(java.awt.BorderLayout.CENTER);
            if (center != null) {
                return center;
            }
        }
        return candidate;
    }

    private static boolean isDistinctTopToolbar(
            final Component candidate, final Component rowsRoot, final Container bottomToolbar) {
        return candidate instanceof Container container
                && candidate != bottomToolbar
                && candidate != rowsRoot
                && !SwingUtilities.isDescendingFrom(rowsRoot, candidate)
                && !SwingUtilities.isDescendingFrom(bottomToolbar, candidate)
                && containsToolbarButton(container);
    }

    static Container findParameterToolbarInSubtree(final Component component, final int depth) {
        if (component == null || depth < 0) {
            return null;
        }
        if (isParameterToolbar(component)) {
            return (Container) component;
        }
        if (component instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final Container found = findParameterToolbarInSubtree(child, depth - 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static JTable findTable(final Component root) {
        if (root instanceof JTable table) {
            return table;
        }
        if (root instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final JTable table = findTable(child);
                if (table != null) {
                    return table;
                }
            }
        }
        return null;
    }

    static JTextPane findTextPane(final Component root) {
        if (root instanceof JTextPane pane && !pane.isEditable()) {
            return pane;
        }
        if (root instanceof Container container && container.isVisible()) {
            for (Component child : container.getComponents()) {
                final JTextPane pane = findTextPane(child);
                if (pane != null) {
                    return pane;
                }
            }
        }
        return null;
    }

    private static final int NATIVE_SEARCH_ROW_MAX_HOPS = 3;
    private static final int NATIVE_SEARCH_ROW_BUTTON_DEPTH = 3;

    /** Finds a native palette search field outside tables and injected Turboism filter boxes. */
    static javax.swing.JTextField findNativeFilterField(final Component root) {
        if (root == null || root instanceof JTable || root instanceof JViewport) {
            return null;
        }
        if (root instanceof javax.swing.JTextField field
                && !PaletteToolbarSupport.FILTER_FIELD_NAME.equals(field.getName())) {
            return field;
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                final javax.swing.JTextField found = findNativeFilterField(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Locates toggle buttons sharing the native search toolbar row with {@code field} (such as the
     * Parts search-mode toggle and object-type filter buttons).
     */
    static List<AbstractButton> findNativeSearchToggleButtons(
            final javax.swing.JTextField field, final Component paletteRoot) {
        if (field == null) {
            return List.of();
        }
        Container current = field.getParent();
        int hops = 0;
        while (current != null && current != paletteRoot && hops < NATIVE_SEARCH_ROW_MAX_HOPS) {
            final List<AbstractButton> buttons = collectButtons(current, NATIVE_SEARCH_ROW_BUTTON_DEPTH);
            if (!buttons.isEmpty()) {
                return List.copyOf(buttons);
            }
            current = current.getParent();
            hops++;
        }
        return List.of();
    }
}
