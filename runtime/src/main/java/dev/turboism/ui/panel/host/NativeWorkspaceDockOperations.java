package dev.turboism.ui.panel.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.ui.PaletteTabInfo;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Insets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;

/**
 * Verified-alias Cubism workspace and dock-tree operations shared by embedded-panel host workflows.
 */
public final class NativeWorkspaceDockOperations {

    private static final String CUSTOM_PALETTE_PREFIX = "turboism:";
    private static final int FLYOUT_HEADER_GAP = 4;

    /** Read-only traversal contract over the Cubism workspace split tree. */
    public interface DockTreeAccess {
        boolean isPaletteBox(Object component);

        boolean isSplitContainer(Object component);

        List<?> splitContents(Object splitContainer);

        int paletteTabCount(Object paletteBox);

        boolean containsComponent(Object component, Object target);

        void walkComponents(Object component, Consumer<Object> visitor);
    }

    /** Root container and body panel for a vertical-toolbar flyout shell. */
    public record FlyoutShell(JPanel root, JPanel body) {}

    /** Source dock reselection fallback for a borrowed palette. */
    public record BorrowSource(String cardKey, Runnable reselectSource) {}

    private final VerifiedMemberResolver resolver;
    private final DockTreeAccess traversal;
    private final BiFunction<Object, String, String> paletteTitleReader;

    public NativeWorkspaceDockOperations(
            final VerifiedMemberResolver resolver,
            final DockTreeAccess traversal,
            final BiFunction<Object, String, String> paletteTitleReader) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.traversal = Objects.requireNonNull(traversal, "traversal");
        this.paletteTitleReader = Objects.requireNonNull(paletteTitleReader, "paletteTitleReader");
    }

    /** Resolves the active Cubism application, main frame, dock manager, and palette manager. */
    public NativeHostHandles.NativeDock resolveDock() {
        final Object app = resolver.invokeStatic(UiEmbeddedPanelAliases.APP_CONTROLLER_INSTANCE);
        final Object mainFrame = resolver.invoke(UiEmbeddedPanelAliases.APP_CONTROLLER_MAIN_FRAME, app);
        if (mainFrame == null) {
            throw new IllegalStateException("Cubism main frame is not ready");
        }
        final Object dockManager = resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_DOCK_MANAGER, mainFrame);
        if (dockManager == null) {
            throw new IllegalStateException("Cubism dock manager is not ready");
        }
        final Object paletteManager = resolver.invoke(UiEmbeddedPanelAliases.DOCK_PALETTE_MANAGER, dockManager);
        if (paletteManager == null) {
            throw new IllegalStateException("Cubism palette manager is not ready");
        }
        return new NativeHostHandles.NativeDock(app, mainFrame, dockManager, paletteManager);
    }

    /** Returns the current Cubism workspace or throws if unavailable. */
    public Object currentWorkspace(final NativeHostHandles.NativeDock dock) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable");
        }
        return workspace;
    }

    /** Refreshes the native Window menu and triggers an application repaint. */
    public void refresh(final NativeHostHandles.NativeDock dock) {
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_UPDATE_WINDOW_MENU, dock.dockManager());
        resolver.invoke(UiEmbeddedPanelAliases.APP_CONTROLLER_REPAINT, dock.app());
    }

    /** Wraps a single native palette in a 1-element typed array for host varargs/array APIs. */
    public Object paletteArray(final Object palette) {
        final Object array = java.lang.reflect.Array.newInstance(palette.getClass(), 1);
        java.lang.reflect.Array.set(array, 0, palette);
        return array;
    }

    /** Reports whether the given palette box already holds the exact palette identity. */
    public boolean paletteBoxContains(final Object box, final Object palette) {
        if (box == null || palette == null) {
            return false;
        }
        final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, box);
        if (!(rawPalettes instanceof List<?> palettes)) {
            return false;
        }
        for (Object candidate : palettes) {
            if (candidate == palette) {
                return true;
            }
        }
        return false;
    }

    /** Discovers all docked, closed-native, and registered custom palette tabs in the current workspace. */
    public List<PaletteTabInfo> listPaletteTabs(
            final NativeHostHandles.NativeDock dock,
            final Set<String> observedNativePaletteIds,
            final Collection<NativeHostHandles.NativePanel> registeredPanels) {
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return List.of();
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return List.of();
        }
        final Map<String, PaletteTabInfo> discovered = new LinkedHashMap<>();
        traversal.walkComponents(rootComponent, paletteBox -> {
            final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, paletteBox);
            if (!(rawPalettes instanceof List<?> palettes)) {
                return;
            }
            for (final Object palette : palettes) {
                if (palette == null) {
                    continue;
                }
                final Object rawId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
                if (rawId == null) {
                    continue;
                }
                final String id = String.valueOf(rawId).trim();
                if (id.isEmpty() || discovered.containsKey(id)) {
                    continue;
                }
                final boolean custom = id.startsWith(CUSTOM_PALETTE_PREFIX);
                if (!custom) {
                    observedNativePaletteIds.add(id);
                }
                addDiscoveredPalette(discovered, id, palette, custom);
            }
        });
        // Keep closed native and active custom palettes discoverable via the palette manager
        // so closing docked tabs never removes them from the vertical flyout strip.
        for (final String candidateId : CubismPaletteHostProfile.knownNativePaletteIds()) {
            probePaletteManagerForTab(dock, discovered, candidateId, false);
        }
        for (final String candidateId : observedNativePaletteIds) {
            probePaletteManagerForTab(dock, discovered, candidateId, false);
        }
        for (final NativeHostHandles.NativePanel panel : registeredPanels) {
            if (panel == null || panel.paletteId() == null) {
                continue;
            }
            final String id = String.valueOf(panel.paletteId()).trim();
            if (id.isEmpty() || discovered.containsKey(id)) {
                continue;
            }
            if (panel.palette() != null) {
                addDiscoveredPalette(discovered, id, panel.palette(), true);
            } else {
                probePaletteManagerForTab(dock, discovered, id, true);
            }
        }
        return List.copyOf(discovered.values());
    }

    private void probePaletteManagerForTab(
            final NativeHostHandles.NativeDock dock,
            final Map<String, PaletteTabInfo> discovered,
            final String paletteId,
            final boolean custom) {
        if (paletteId == null || paletteId.isEmpty() || discovered.containsKey(paletteId)) {
            return;
        }
        try {
            final Object nativeId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, paletteId);
            final Object palette =
                    resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), nativeId);
            if (palette != null) {
                addDiscoveredPalette(discovered, paletteId, palette, custom);
            }
        } catch (RuntimeException ignored) {
            // Skip unavailable palettes when probing closed entries.
        }
    }

    private void addDiscoveredPalette(
            final Map<String, PaletteTabInfo> discovered, final String id, final Object palette, final boolean custom) {
        final String title = paletteTitleReader.apply(palette, id);
        discovered.put(
                id, new PaletteTabInfo(id, title, custom, CubismPaletteHostProfile.classifyPaletteKind(id, custom)));
    }

    /** Resolves a native palette by string identifier, falling back to a workspace tree walk. */
    public Object resolvePaletteById(final NativeHostHandles.NativeDock dock, final String paletteId) {
        final Object nativeId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, paletteId);
        final Object direct =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), nativeId);
        if (direct != null) {
            return direct;
        }
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return null;
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return null;
        }
        final Object[] found = new Object[1];
        traversal.walkComponents(rootComponent, paletteBox -> {
            if (found[0] != null) {
                return;
            }
            final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, paletteBox);
            if (!(rawPalettes instanceof List<?> palettes)) {
                return;
            }
            for (final Object candidate : palettes) {
                if (candidate == null) {
                    continue;
                }
                final Object id = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, candidate);
                if (id != null && paletteId.equals(String.valueOf(id))) {
                    found[0] = candidate;
                    return;
                }
            }
        });
        return found[0];
    }

    /**
     * Prefers the palette's original dock box (where it lived before floating),
     * falling back to the sibling anchor box, then the first palette box.
     */
    public Object resolveDockTargetBox(final Object workspace, final Object siblingAnchor, final Object originalBox) {
        if (originalBox != null && isDockBoxInWorkspaceTree(workspace, originalBox)) {
            return originalBox;
        }
        if (siblingAnchor != null) {
            final Object siblingBox =
                    resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, siblingAnchor);
            if (siblingBox != null) {
                return siblingBox;
            }
        }
        return resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_FIRST_PALETTE_BOX, workspace);
    }

    /** Returns whether the exact box identity is still attached to the current workspace tree. */
    public boolean isDockBoxInWorkspaceTree(final Object workspace, final Object box) {
        if (workspace == null || box == null) {
            return false;
        }
        try {
            final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
            if (rootContainer == null) {
                return false;
            }
            return traversal.containsComponent(
                    resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer), box);
        } catch (RuntimeException failure) {
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "floating-panels", "Original dock box tree validation failed safely", failure);
            return false;
        }
    }

    /**
     * Returns the workspace palette box holding the fewest docked tabs, or null when
     * the workspace has no palette box at all.
     */
    public Object findSparsestPaletteBox(final Object workspace) {
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return null;
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return null;
        }
        return sparsestBoxInTree(rootComponent);
    }

    private Object sparsestBoxInTree(final Object component) {
        if (component == null || traversal.isPaletteBox(component)) {
            return component;
        }
        if (!traversal.isSplitContainer(component)) {
            // Non-split components (e.g. CPMContentsBox) are never palette-box
            // containers and cannot be expanded.
            return null;
        }
        Object sparsest = null;
        int sparsestTabs = Integer.MAX_VALUE;
        for (Object child : traversal.splitContents(component)) {
            final Object candidate = sparsestBoxInTree(child);
            if (candidate == null) {
                continue;
            }
            final int tabs = traversal.paletteTabCount(candidate);
            if (tabs < sparsestTabs) {
                sparsest = candidate;
                sparsestTabs = tabs;
            }
        }
        return sparsest;
    }

    /**
     * Shows the palette by docking it into the workspace palette box with the fewest docked tabs,
     * falling back to the native new-column path when the workspace has no palette box at all.
     */
    public void showPaletteInWorkspace(
            final NativeHostHandles.NativeDock dock, final Object palette, final Object paletteId) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable");
        }
        final Object targetBox = findSparsestPaletteBox(workspace);
        if (targetBox != null) {
            // The palette is now attached to the workspace tree; the following native
            // updateWindowMenuItem visibility derivation checks the menu item.
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, palette);
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, paletteId);
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ACTIVATE, workspace, palette);
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, dock.dockManager(), palette, true);
    }

    /** Removes a docked palette from its current workspace palette box and runs cleanup. */
    public void removePaletteFromWorkspace(final NativeHostHandles.NativeDock dock, final Object palette) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable during cleanup");
        }
        final Object paletteBox = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, palette);
        if (paletteBox == null) {
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, paletteBox, palette);
        final Object paletteArray = paletteArray(palette);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                dock.paletteManager(),
                workspace,
                paletteBox,
                paletteArray);
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP, dock.paletteManager());
    }

    /** Resolves the current workspace's root component or throws if unavailable. */
    public Object requireWorkspaceRootComponent(final NativeHostHandles.NativeDock dock) {
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            throw new IllegalStateException("Cubism workspace root container is unavailable");
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            throw new IllegalStateException("Cubism workspace root component is unavailable");
        }
        return rootComponent;
    }

    /** Builds the dock reselection fallback for a borrowed native palette. */
    public BorrowSource buildBorrowSource(
            final NativeHostHandles.NativeDock dock, final Object palette, final String fallbackId) {
        final Object workspace = currentWorkspace(dock);
        final Object sourceBox = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, palette);
        final Object paletteId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
        final Runnable reselectSource = (sourceBox != null && paletteId != null)
                ? () -> resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, sourceBox, paletteId)
                : null;
        final String cardKey = paletteId != null ? String.valueOf(paletteId) : fallbackId;
        return new BorrowSource(cardKey, reselectSource);
    }

    /** Creates or reuses the native palette handle for the given identifier and title. */
    public NativeHostHandles.NativePanel resolveOrCreatePalette(
            final NativeHostHandles.NativeDock dock, final String nativeId, final String title) {
        final Object paletteId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, nativeId);
        final Object existingPalette =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), paletteId);
        final Object palette = existingPalette == null
                ? resolver.construct(UiEmbeddedPanelAliases.PALETTE_CREATE, paletteId, title)
                : existingPalette;
        return new NativeHostHandles.NativePanel(dock, palette, paletteId);
    }

    /** Reports whether the palette is already registered in the host palette manager. */
    public boolean isPaletteRegistered(final NativeHostHandles.NativeDock dock, final Object paletteId) {
        return resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), paletteId) != null;
    }

    /** Attaches the Swing content root, registers the palette, and shows it in the workspace. */
    public void attachAndShowPalette(
            final NativeHostHandles.NativePanel panel,
            final JPanel stableContentRoot,
            final boolean alreadyRegistered,
            final Runnable installWindowMenuAndRegister) {
        final Object content = resolver.construct(UiEmbeddedPanelAliases.SWING_CONTAINER_CREATE, stableContentRoot);
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_SET_PANEL, panel.palette(), content, 340, 300);
        installWindowMenuAndRegister.run();
        if (!alreadyRegistered) {
            resolver.invoke(
                    UiEmbeddedPanelAliases.PALETTE_MANAGER_ADD, panel.dock().paletteManager(), panel.palette());
        }
        showPaletteInWorkspace(panel.dock(), panel.palette(), panel.paletteId());
    }

    /** Cleans up a native palette from floating state, workspace, palette manager, and Window menu. */
    public void cleanupPalette(
            final NativeHostHandles.NativePanel panel,
            final Runnable dockFloating,
            final Runnable removeWindowMenu,
            final boolean menuFirst) {
        if (menuFirst) {
            closePanel(
                    dockFloating,
                    removeWindowMenu,
                    () -> removePaletteFromWorkspace(panel.dock(), panel.palette()),
                    () -> resolver.invoke(
                            UiEmbeddedPanelAliases.PALETTE_MANAGER_CLOSE,
                            panel.dock().paletteManager(),
                            panel.paletteId()),
                    () -> refresh(panel.dock()));
        } else {
            closePanel(
                    dockFloating,
                    () -> removePaletteFromWorkspace(panel.dock(), panel.palette()),
                    () -> resolver.invoke(
                            UiEmbeddedPanelAliases.PALETTE_MANAGER_CLOSE,
                            panel.dock().paletteManager(),
                            panel.paletteId()),
                    removeWindowMenu,
                    () -> refresh(panel.dock()));
        }
    }

    /** Executes all close steps in order, merging failures with fatal errors prioritized. */
    public static void closePanel(final Runnable... operations) {
        Objects.requireNonNull(operations, "operations");
        Throwable accumulated = null;
        for (Runnable operation : operations) {
            try {
                Objects.requireNonNull(operation, "operation").run();
            } catch (Throwable failure) {
                // @containment-exempt: all close operations attempted before rethrow with fatal prioritized
                accumulated = FatalErrors.mergeForCleanup(accumulated, failure);
            }
        }
        if (accumulated != null) {
            throw FatalErrors.propagate(accumulated);
        }
    }

    /** Builds the shared flyout header, collapse button, and content body. */
    public static FlyoutShell createFlyoutShell(
            final String title,
            final JComponent content,
            final String collapseGlyph,
            final String headerPropertyKey,
            final BooleanSupplier toggleDockForAnchor,
            final Runnable closeFlyout) {
        final JButton collapseButton = new JButton(collapseGlyph);
        collapseButton.setFocusable(false);
        collapseButton.setBorderPainted(false);
        collapseButton.setContentAreaFilled(false);
        collapseButton.setOpaque(false);
        collapseButton.setMargin(new Insets(0, 4, 0, 4));
        collapseButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        collapseButton.addActionListener(ignored -> {
            if (!toggleDockForAnchor.getAsBoolean()) {
                closeFlyout.run();
            }
        });

        final JPanel header = new JPanel(new BorderLayout(FLYOUT_HEADER_GAP, FLYOUT_HEADER_GAP));
        header.putClientProperty(headerPropertyKey, Boolean.TRUE);
        header.setOpaque(false);
        header.add(new JLabel(title), BorderLayout.WEST);
        header.add(collapseButton, BorderLayout.EAST);
        header.add(new JSeparator(), BorderLayout.SOUTH);
        header.setBorder(BorderFactory.createEmptyBorder(0, 0, FLYOUT_HEADER_GAP, 0));

        final JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.add(content, BorderLayout.CENTER);
        content.setVisible(true);

        final JPanel shell = new JPanel(new BorderLayout());
        shell.setOpaque(false);
        shell.add(header, BorderLayout.NORTH);
        shell.add(body, BorderLayout.CENTER);
        return new FlyoutShell(shell, body);
    }
}
