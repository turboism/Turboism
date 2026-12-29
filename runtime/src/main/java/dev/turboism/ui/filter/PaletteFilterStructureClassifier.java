package dev.turboism.ui.filter;

import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;
import dev.turboism.ui.host.LogPaletteHostStructure;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ContainerEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowEvent;
import javax.swing.CellRendererPane;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;

/**
 * Package-private collaborator for {@link PaletteFilterHostOperations} that classifies AWT window,
 * container, and hierarchy events into packed palette demand bitmasks and discovers local unbound
 * palette candidates.
 */
final class PaletteFilterStructureClassifier {

    static final int ALL_KINDS_MASK = (1 << PaletteFilterHostOperations.PaletteKind.values().length) - 1;
    static final int DISCOVERY_SHIFT = PaletteFilterHostOperations.PaletteKind.values().length;
    static final int LOCAL_DISCOVERY_SHIFT = PaletteFilterHostOperations.PaletteKind.values().length * 2;

    private PaletteFilterStructureClassifier() {}

    /**
     * Classifies a structure event into packed bitmasks (lower bits = dirty kinds, middle bits =
     * full-window discovery-allowed kinds, upper bits = local-subtree discovery kinds). Returns
     * {@code 0} when the event should be ignored.
     */
    static int classifyStructureEvent(
            final PaletteFilterHostOperations host, final AWTEvent event, final boolean recordCandidates) {
        if (event instanceof WindowEvent window) {
            return classifyWindowEvent(host, window);
        }
        if (event instanceof ContainerEvent containerEvent) {
            return classifyContainerEvent(host, containerEvent, recordCandidates);
        }
        if (event instanceof HierarchyEvent hierarchyEvent) {
            return classifyHierarchyEvent(host, hierarchyEvent);
        }
        return 0;
    }

    private static int classifyWindowEvent(final PaletteFilterHostOperations host, final WindowEvent event) {
        final int id = event.getID();
        if (id == WindowEvent.WINDOW_OPENED) {
            final Window window = event.getWindow();
            if (window != null && !PaletteComponentFinder.isVisibleCubismWindow(window)) {
                return 0;
            }
            final int discoveryKinds = host.unboundRequestedKindsMask();
            return discoveryKinds == 0 ? 0 : packDemand(discoveryKinds, discoveryKinds);
        }
        if (id == WindowEvent.WINDOW_CLOSED) {
            final int boundKinds = host.boundKindsMask();
            return boundKinds == 0 ? 0 : packDemand(boundKinds, 0);
        }
        return 0;
    }

    private static int classifyContainerEvent(
            final PaletteFilterHostOperations host, final ContainerEvent event, final boolean recordCandidates) {
        final Container container = event.getContainer();
        if (container == null) {
            return 0;
        }
        final Component child = event.getChild();
        if (child != null && isTransientUiComponent(child)) {
            return 0;
        }
        if (container instanceof JLayeredPane layeredPane
                && child != null
                && layeredPane.getLayer(child) >= JLayeredPane.POPUP_LAYER) {
            return 0;
        }
        Window window = null;
        for (Component current = container; current != null; current = current.getParent()) {
            if (isTransientUiAncestor(current)) {
                return 0;
            }
            if (current instanceof Window ancestorWindow) {
                window = ancestorWindow;
                break;
            }
        }
        if (window != null) {
            if (!PaletteComponentFinder.isVisibleCubismWindow(window)) {
                return 0;
            }
        } else if (host.controllerResolver == null) {
            return 0;
        }

        int affectedBoundMask = 0;
        boolean insideBoundPalette = false;
        for (PaletteFilterHostOperations.PaletteKind kind : PaletteFilterHostOperations.PaletteKind.values()) {
            final PaletteFilterState state = host.states.get(kind);
            if (state.controller == null || state.root == null) {
                continue;
            }
            if (isInsideBoundPalette(container, state)) {
                insideBoundPalette = true;
                if (affectsPaletteStructure(child, state) || affectsParameterRowFiltering(child, state)) {
                    affectedBoundMask |= kindBit(kind);
                }
            } else if (affectsPaletteStructure(child, state) || affectsParameterRowFiltering(child, state)) {
                affectedBoundMask |= kindBit(kind);
            }
        }
        if (insideBoundPalette) {
            return affectedBoundMask == 0 ? 0 : packDemand(affectedBoundMask, affectedBoundMask);
        }
        if (event.getID() == ContainerEvent.COMPONENT_ADDED) {
            final int matchedLocalMask =
                    matchUnboundSubtree(host, child, host.unboundRequestedKindsMask(), recordCandidates);
            final int dirty = affectedBoundMask | matchedLocalMask;
            return dirty == 0 ? 0 : packDemand(dirty, affectedBoundMask, matchedLocalMask);
        }
        if (event.getID() == ContainerEvent.COMPONENT_REMOVED) {
            return affectedBoundMask == 0 ? 0 : packDemand(affectedBoundMask, 0);
        }
        return 0;
    }

    private static int matchUnboundSubtree(
            final PaletteFilterHostOperations host,
            final Component child,
            final int unboundMask,
            final boolean recordCandidates) {
        if (child == null || unboundMask == 0) {
            return 0;
        }
        int matchedMask = 0;
        for (PaletteFilterHostOperations.PaletteKind kind : PaletteFilterHostOperations.PaletteKind.values()) {
            final int bit = kindBit(kind);
            if ((unboundMask & bit) == 0) {
                continue;
            }
            final Object candidate = findLocalPaletteCandidate(host, child, kind);
            if (candidate != null) {
                if (recordCandidates) {
                    host.localDiscoveryCandidates[kind.ordinal()] = candidate;
                }
                matchedMask |= bit;
            }
        }
        return matchedMask;
    }

    private static Object findLocalPaletteCandidate(
            final PaletteFilterHostOperations host,
            final Component child,
            final PaletteFilterHostOperations.PaletteKind kind) {
        return switch (kind) {
            case SCENE -> {
                final JTable table = PaletteComponentFinder.findRememberedSceneTable(child);
                yield table != null
                        ? table
                        : PaletteComponentFinder.findPaletteRoot(
                                child, PaletteFilterHostOperations.PaletteKind.SCENE, null);
            }
            case DEFORMER -> {
                final JTable table =
                        PaletteComponentFinder.findTreeTable(child, CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
                yield table != null
                        ? table
                        : PaletteComponentFinder.findPaletteRoot(
                                child, PaletteFilterHostOperations.PaletteKind.DEFORMER, null);
            }
            case LOG -> {
                final JTextPane pane = LogPaletteHostStructure.findLogTextPane(child);
                if (pane != null) {
                    yield pane;
                }
                if (host.controllerResolver != null) {
                    final JTextPane detachedPane = PaletteComponentFinder.findTextPane(child);
                    if (detachedPane != null) {
                        yield detachedPane;
                    }
                }
                yield PaletteComponentFinder.findPaletteRoot(child, PaletteFilterHostOperations.PaletteKind.LOG, null);
            }
            case PARAMETER -> {
                final Object root = PaletteComponentFinder.findPaletteRoot(
                        child, PaletteFilterHostOperations.PaletteKind.PARAMETER, null);
                if (root != null) {
                    yield root;
                }
                final PaletteAppearanceCoordinator source = host.parameterRows;
                if (source != null) {
                    for (PaletteAppearanceCoordinator.ParameterControlBinding binding :
                            source.parameterControlBindings()) {
                        if (isSameOrDescendant(binding.label(), child)) {
                            final JComponent paramRoot = PaletteComponentFinder.parameterRowsRoot(source);
                            if (paramRoot != null) {
                                yield paramRoot;
                            }
                        }
                    }
                }
                if (PaletteComponentFinder.findParameterToolbarInSubtree(child, 3) != null) {
                    final JComponent paramRoot = PaletteParameterRows.findParameterRowsRoot(host);
                    if (paramRoot != null) {
                        yield paramRoot;
                    }
                    if (host.controllerResolver != null) {
                        yield child;
                    }
                }
                yield null;
            }
        };
    }

    private static int classifyHierarchyEvent(final PaletteFilterHostOperations host, final HierarchyEvent event) {
        if (!(event.getSource() instanceof Component source) || isTransientUiComponent(source)) {
            return 0;
        }
        int affectedMask = 0;
        for (PaletteFilterHostOperations.PaletteKind kind : PaletteFilterHostOperations.PaletteKind.values()) {
            final PaletteFilterState state = host.states.get(kind);
            final JComponent root = state.root;
            if (root == null) {
                continue;
            }
            if (root == source || SwingUtilities.isDescendingFrom(root, source)) {
                affectedMask |= kindBit(kind);
            } else if (SwingUtilities.isDescendingFrom(source, root)
                    && (affectsPaletteStructure(source, state) || affectsParameterRowFiltering(source, state))) {
                affectedMask |= kindBit(kind);
            }
        }
        return affectedMask == 0 ? 0 : packDemand(affectedMask, 0);
    }

    static boolean isTransientUiComponent(final Component component) {
        return component instanceof JToolTip
                || component instanceof JPopupMenu
                || component instanceof CellRendererPane
                || component instanceof ComboPopup;
    }

    static boolean isTransientUiAncestor(final Component component) {
        return isTransientUiComponent(component) || component instanceof JComboBox<?> || component instanceof JTable;
    }

    static boolean isInsideBoundPalette(final Container container, final PaletteFilterState state) {
        return isSameOrDescendant(container, state.root)
                || isSameOrDescendant(container, state.toolbar)
                || (state.toolbarPlacement != null && isSameOrDescendant(container, state.toolbarPlacement.wrapper))
                || isSameOrDescendant(container, state.wrapper)
                || isSameOrDescendant(container, state.scrollShell)
                || isSameOrDescendant(container, state.toolbarPanel);
    }

    static boolean affectsPaletteStructure(final Component child, final PaletteFilterState state) {
        if (child == null) {
            return false;
        }
        if (matchesOrContains(child, state.root)
                || matchesOrContains(child, state.toolbar)
                || matchesOrContains(child, state.table)
                || matchesOrContains(child, state.sourceTextPane)
                || matchesOrContains(child, state.scrollShell)
                || matchesOrContains(child, state.wrapper)
                || matchesOrContains(child, state.toolbarPanel)
                || (state.filterBox != null && matchesOrContains(child, state.filterBox.panel))
                || (state.toolbarPlacement != null && matchesOrContains(child, state.toolbarPlacement.wrapper))) {
            return true;
        }
        for (JButton button : state.toolbarButtons.values()) {
            if (matchesOrContains(child, button)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a component mutation can stale the active parameter keyword filter.
     *
     * <p>The check stays inactive while no keyword is set so native palette visibility changes keep
     * their own behavior. Removed rows still count by identity after detachment.</p>
     */
    static boolean affectsParameterRowFiltering(final Component changed, final PaletteFilterState state) {
        if (changed == null
                || state.kind != PaletteFilterHostOperations.PaletteKind.PARAMETER
                || state.filterText.isEmpty()
                || state.root == null) {
            return false;
        }
        for (ParameterFilterRow row : state.rows) {
            if (row.component() == changed) {
                return true;
            }
        }
        if (!SwingUtilities.isDescendingFrom(changed, state.root)) {
            return false;
        }
        for (Component current = changed; current != null && current != state.root; current = current.getParent()) {
            if (isParameterRowComponent(current)) {
                return true;
            }
        }
        return false;
    }

    static boolean isParameterRowComponent(final Component component) {
        final String className = component.getClass().getName();
        return className.equals(CubismPaletteHostProfile.PARAMETER_ROW_CLASS)
                || className.equals(CubismPaletteHostProfile.PARAMETER_FOLDER_CLASS);
    }

    static boolean isSameOrDescendant(final Component candidate, final Component ancestor) {
        return ancestor != null && (candidate == ancestor || SwingUtilities.isDescendingFrom(candidate, ancestor));
    }

    static boolean matchesOrContains(final Component changed, final Component target) {
        return target != null && (changed == target || SwingUtilities.isDescendingFrom(target, changed));
    }

    static int kindBit(final PaletteFilterHostOperations.PaletteKind kind) {
        return 1 << kind.ordinal();
    }

    static int packDemand(final int dirty, final int discovery) {
        return packDemand(dirty, discovery, 0);
    }

    static int packDemand(final int dirty, final int windowDiscovery, final int localDiscovery) {
        return (dirty & ALL_KINDS_MASK)
                | ((windowDiscovery & ALL_KINDS_MASK) << DISCOVERY_SHIFT)
                | ((localDiscovery & ALL_KINDS_MASK) << LOCAL_DISCOVERY_SHIFT);
    }
}
