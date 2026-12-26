package dev.turboism.ui.filter;

import dev.turboism.core.reflect.ReflectAccess;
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

    /**
     * Action-command and localized tooltip fragments of the three native parameter toolbar controls.
     *
     * <p>Cubism localizes these tooltips and leaves the action command empty on current releases, so
     * the detector checks all shipped editor languages instead of one locale.</p>
     */
    private static final List<String> PARAMETER_ADD_HINTS = List.of(
            "add_new_parameter",
            "newparameter",
            "createparameter",
            "create new parameter",
            "create parameter",
            "创建新参数",
            "新規パラメータの作成",
            "パラメータ作成",
            "새 파라미터 생성");

    private static final List<String> PARAMETER_FOLDER_HINTS = List.of(
            "new_folder",
            "newfolder",
            "createfolder",
            "create new folder",
            "create folder",
            "创建新文件夹",
            "新規フォルダの作成",
            "フォルダ作成",
            "새 폴더 만들기");

    private static final List<String> PARAMETER_DELETE_HINTS = List.of(
            "delete",
            "remove",
            "delete selected",
            "delete selected element",
            "删除选定的元素",
            "削除",
            "選択している要素の削除",
            "선택한 요소 삭제");

    static boolean isParameterToolbar(final Component component) {
        if (!(component instanceof Container container)) {
            return false;
        }
        final List<AbstractButton> buttons = collectButtons(container, 2);
        if (buttons.size() != 3) {
            return false;
        }
        boolean hasAdd = false;
        boolean hasFolder = false;
        boolean hasDelete = false;
        for (AbstractButton button : buttons) {
            final String action = PaletteFilterHostOperations.normalize(button.getActionCommand());
            final String tooltip = PaletteFilterHostOperations.normalize(button.getToolTipText());
            final String text = PaletteFilterHostOperations.normalize(button.getText());
            // Current Cubism sets localized tooltips and leaves the action command empty.
            hasAdd |= matchesAny(action, PARAMETER_ADD_HINTS)
                    || matchesAny(tooltip, PARAMETER_ADD_HINTS)
                    || matchesAny(text, PARAMETER_ADD_HINTS);
            hasFolder |= matchesAny(action, PARAMETER_FOLDER_HINTS)
                    || matchesAny(tooltip, PARAMETER_FOLDER_HINTS)
                    || matchesAny(text, PARAMETER_FOLDER_HINTS);
            hasDelete |= matchesAny(action, PARAMETER_DELETE_HINTS)
                    || matchesAny(tooltip, PARAMETER_DELETE_HINTS)
                    || matchesAny(text, PARAMETER_DELETE_HINTS);
        }
        return hasAdd && hasFolder && hasDelete;
    }

    private static boolean matchesAny(final String value, final List<String> needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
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
        final List<Class<?>> chain = ReflectAccess.hierarchy(table.getClass());
        for (int depth = 0; depth < Math.min(4, chain.size()); depth++) {
            for (Field field : chain.get(depth).getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    ReflectAccess.open(field);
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
}
